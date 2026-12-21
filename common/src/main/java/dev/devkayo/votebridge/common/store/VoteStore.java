package dev.devkayo.votebridge.common.store;

import java.io.IOException;
import java.io.Reader;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Section;
import dev.devkayo.votebridge.common.config.Yaml;

/**
 * Vote counts, the offline queue and the bookkeeping that prevents double
 * rewards. Thread safe; only {@link #flush()} touches the disk.
 */
public final class VoteStore {

    /**
     * Longer than a repeated vote can come in: the site API serves the last 24
     * hours, and VoteInput trusts the cast time of a Votifier vote for 48.
     */
    private static final Duration HISTORY = Duration.ofHours(50);

    /** How long after a Votifier delivery the same vote may still show up in a poll. */
    public static final Duration SAME_VOTE = Duration.ofMinutes(30);

    /** Long enough for any vote menu cooldown, which is capped at 30 days. */
    private static final Duration SITE_HISTORY = Duration.ofDays(31);

    /** Service names come from vote sites, so a player cannot collect an unbounded number. */
    private static final int MAX_SITES = 16;

    /**
     * How long a backend remembers the ids of a player's forwarded votes after
     * the last one. A proxy resends a vote whose ack got lost on the player's
     * next join, which can be weeks later.
     */
    private static final Duration FORWARDED_HISTORY = Duration.ofDays(60);

    /**
     * A resend comes on the player's next join, before any newer vote, so only
     * the votes of the rest of that visit lie in between.
     */
    private static final int MAX_FORWARDED = 64;

    private static final String VOTIFIER_PREFIX = "votifier|";

    /** Allowed clock drift between site and server. */
    private static final Duration CLOCK_SLACK = Duration.ofMinutes(2);

    /** Around the turn of the month proxy and backend may disagree on which month it is. */
    private static final Duration MONTH_TURN = CLOCK_SLACK;

    private static final int BACKUPS_KEPT = 7;

    private static final DateTimeFormatter MONTH =
            DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC);

    private final Path file;
    private final Clock clock;
    private final Map<String, Player> players = new HashMap<>();
    private final Map<String, Long> handledVotes = new HashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    /** Set for changes a crash must not lose: votes, the queue, the marks against double rewards. */
    private final AtomicBoolean urgent = new AtomicBoolean();
    private final Object writeLock = new Object();
    /** Set when the file could neither be read nor moved aside, so it must not be overwritten. */
    private volatile boolean frozen;
    private int partyVotes;
    /** Highest network vote sequence seen, -1 when this store is not part of a network. */
    private long networkVotes = -1;
    /** Top voters as the proxy last sent them; null outside a network. Not saved. */
    private List<TopVoter> networkTop;

    public VoteStore(Path file, Clock clock) {
        this.file = file;
        this.clock = clock.withZone(ZoneOffset.UTC);
    }

    /**
     * Reads the file. An unreadable file is moved aside so the next flush does
     * not overwrite it; the store then starts empty and this throws.
     */
    public synchronized void load() throws IOException {
        try {
            read();
        } catch (IOException | RuntimeException error) {
            players.clear();
            handledVotes.clear();
            partyVotes = 0;
            Path aside = file.resolveSibling(file.getFileName() + ".broken-" + clock.instant().getEpochSecond());
            try {
                Files.move(file, aside);
            } catch (IOException moveFailed) {
                frozen = true;
                throw new IOException(file.getFileName() + " could not be read (" + error.getMessage()
                        + ") and could not be moved aside either. It is left untouched and nothing"
                        + " is saved until it is fixed or removed and the server restarted.", error);
            }
            throw new IOException(file.getFileName() + " could not be read (" + error.getMessage()
                    + "). It was moved to " + aside.getFileName() + " and counting starts fresh.", error);
        }
    }

    private void read() throws IOException {
        players.clear();
        handledVotes.clear();
        partyVotes = 0;
        networkVotes = -1;
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Section root = Yaml.read(reader, Yaml.MAX_STORE_CODE_POINTS);
            if (!root.keys().contains("players")) {
                throw new IOException("it is empty or cut off");
            }
            partyVotes = root.integer("party-votes", 0);
            networkVotes = root.longValue("network-votes", -1L);
            Section playerSection = root.section("players");
            for (String name : playerSection.keys()) {
                Section entry = playerSection.section(name);
                Player player = new Player();
                player.name = entry.string("name", name);
                player.total = entry.integer("total", 0);
                player.month = entry.integer("month", 0);
                player.monthKey = entry.string("month-key", currentMonth());
                player.queue.addAll(entry.strings("queue"));
                readStamps(entry.strings("votifier-at"), player.votifierAt);
                readStamps(entry.strings("polled-at"), player.polledAt);
                readForwarded(entry.string("forwarded", ""), player.forwarded);
                player.forwardedAt = entry.longValue("forwarded-at", 0L);
                player.lastVote = entry.longValue("last-vote", 0L);
                player.streak = entry.integer("streak", 0);
                player.streakDay = entry.longValue("streak-day", 0L);
                Section sites = entry.section("site-votes");
                for (String site : sites.keys()) {
                    long at = sites.longValue(site, 0L);
                    if (at > 0) {
                        player.siteVotes.put(site.toLowerCase(Locale.ROOT), at);
                    }
                }
                players.put(key(name), player);
            }
            Section handled = root.section("handled-votes");
            for (String id : handled.keys()) {
                handledVotes.put(id, handled.longValue(id, 0L));
            }
        }
        prune();
    }

    /** Writes the file soon after a change that must survive a crash; cheap when there is none. */
    public void flushUrgent() throws IOException {
        if (urgent.getAndSet(false)) {
            flush();
        }
    }

    /** Writes the file if something changed since the last write. */
    public void flush() throws IOException {
        synchronized (writeLock) {
            if (frozen || !dirty.getAndSet(false)) {
                return;
            }
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try {
                // Writing the text takes long with many players, so it happens outside the store lock.
                String yaml = Yaml.write(snapshot());
                Files.createDirectories(file.getParent());
                backUp();
                replaceFile(temporary, yaml);
            } catch (IOException error) {
                dirty.set(true);
                throw error;
            } catch (RuntimeException error) {
                dirty.set(true);
                throw new IOException("votes could not be serialised: " + error.getMessage(), error);
            }
        }
    }

    /**
     * Like {@link #flush()}, but throws when the file must not be written, so the
     * caller knows whether what it is about to confirm would survive a crash.
     */
    public void persist() throws IOException {
        if (frozen) {
            throw new IOException(file.getFileName() + " is not being saved, see the warning from the start");
        }
        flush();
    }

    // Without force() a power loss can keep the rename but lose the content, leaving an empty file.
    private void replaceFile(Path temporary, String yaml) throws IOException {
        try (FileChannel out = FileChannel.open(temporary, StandardOpenOption.CREATE,
                StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
            ByteBuffer bytes = ByteBuffer.wrap(yaml.getBytes(StandardCharsets.UTF_8));
            while (bytes.hasRemaining()) {
                out.write(bytes);
            }
            out.force(true);
        }
        try {
            Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // The first save of a day keeps the file as it was. A failed copy must not stop the save.
    private void backUp() {
        Path folder = file.resolveSibling("backups");
        String prefix = file.getFileName() + ".";
        Path copy = folder.resolve(prefix + LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC));
        if (Files.exists(copy) || !Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(folder);
            Files.copy(file, copy);
            List<Path> copies;
            try (Stream<Path> files = Files.list(folder)) {
                copies = files.filter(path -> path.getFileName().toString().matches(
                        Pattern.quote(prefix) + "\\d{4}-\\d{2}-\\d{2}")).sorted().toList();
            }
            for (Path old : copies.subList(0, Math.max(0, copies.size() - BACKUPS_KEPT))) {
                Files.deleteIfExists(old);
            }
        } catch (IOException ignored) {
            // tried again with the next save
        }
    }

    private synchronized Map<String, Object> snapshot() {
        prune();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("party-votes", partyVotes);
        if (networkVotes >= 0) {
            root.put("network-votes", networkVotes);
        }
        Map<String, Object> playerMap = new LinkedHashMap<>();
        players.forEach((name, player) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            if (!player.name.isEmpty() && !player.name.equals(name)) {
                entry.put("name", player.name);
            }
            entry.put("total", player.total);
            entry.put("month", player.month);
            entry.put("month-key", player.monthKey);
            List<String> queue = new ArrayList<>(player.queue);
            queue.addAll(player.inFlight);
            entry.put("queue", queue);
            List<String> stamps = new ArrayList<>();
            player.votifierAt.forEach(stamp -> stamps.add(Long.toString(stamp)));
            entry.put("votifier-at", stamps);
            List<String> polled = new ArrayList<>();
            player.polledAt.forEach(stamp -> polled.add(Long.toString(stamp)));
            entry.put("polled-at", polled);
            if (!player.forwarded.isEmpty()) {
                StringBuilder ids = new StringBuilder();
                player.forwarded.forEach(id -> ids.append(ids.isEmpty() ? "" : " ").append(id));
                entry.put("forwarded", ids.toString());
                entry.put("forwarded-at", player.forwardedAt);
            }
            if (player.lastVote > 0) {
                entry.put("last-vote", player.lastVote);
            }
            if (player.streak > 0) {
                entry.put("streak", player.streak);
                entry.put("streak-day", player.streakDay);
            }
            if (!player.siteVotes.isEmpty()) {
                entry.put("site-votes", new LinkedHashMap<>(player.siteVotes));
            }
            playerMap.put(name, entry);
        });
        root.put("players", playerMap);
        root.put("handled-votes", new LinkedHashMap<>(handledVotes));
        return root;
    }

    public synchronized VoteCounts addVote(String name, MilestonePeriod period) {
        Player player = player(name);
        player.name = name;
        rollMonth(player);
        int before = period == MilestonePeriod.TOTAL ? player.total : player.month;
        player.total++;
        player.month++;
        boolean grew = extendStreak(player);
        int after = period == MilestonePeriod.TOTAL ? player.total : player.month;
        changed();
        return new VoteCounts(before, after, player.total, player.month, player.streak, grew);
    }

    // A streak counts UTC days in a row with at least one vote.
    private boolean extendStreak(Player player) {
        long today = today();
        if (player.streakDay == today) {
            return false;
        }
        player.streak = player.streakDay == today - 1 ? player.streak + 1 : 1;
        player.streakDay = today;
        return true;
    }

    private int currentStreak(Player player) {
        return player.streakDay >= today() - 1 ? player.streak : 0;
    }

    private long today() {
        return day(clock.millis());
    }

    private static long day(long millis) {
        return Math.floorDiv(millis, Duration.ofDays(1).toMillis());
    }

    public synchronized PlayerVotes votes(String name) {
        Player player = players.get(key(name));
        if (player == null) {
            return PlayerVotes.NONE;
        }
        rollMonth(player);
        return new PlayerVotes(player.total, player.month, player.queue.size(), currentStreak(player));
    }

    /**
     * Remembers when a vote was cast, per site, so the vote menu can tell when the
     * player may vote there again. Recorded when the vote arrives, not when its
     * reward is paid, so a queued vote does not restart the cooldown on join.
     */
    public synchronized void recordVote(String name, String site, Instant castAt) {
        Player player = player(name);
        player.name = name;
        long at = Math.min(castAt.toEpochMilli(), clock.millis());
        player.lastVote = Math.max(player.lastVote, at);
        player.siteVotes.merge(site.toLowerCase(Locale.ROOT), at, Math::max);
        while (player.siteVotes.size() > MAX_SITES) {
            player.siteVotes.entrySet().stream().min(Map.Entry.comparingByValue())
                    .ifPresent(oldest -> player.siteVotes.remove(oldest.getKey()));
        }
        changed();
    }

    public synchronized LastVotes lastVotes(String name) {
        Player player = players.get(key(name));
        if (player == null || player.lastVote == 0) {
            return LastVotes.NEVER;
        }
        Map<String, Instant> sites = new HashMap<>();
        player.siteVotes.forEach((site, at) -> sites.put(site, Instant.ofEpochMilli(at)));
        return new LastVotes(Instant.ofEpochMilli(player.lastVote), sites);
    }

    /** The players with the most votes this calendar month, most first. */
    public synchronized List<TopVoter> topThisMonth(int limit) {
        if (networkTop != null) {
            return networkTop.size() > limit ? List.copyOf(networkTop.subList(0, Math.max(0, limit))) : networkTop;
        }
        String month = currentMonth();
        List<TopVoter> top = new ArrayList<>();
        players.forEach((key, player) -> {
            if (player.month > 0 && month.equals(player.monthKey)) {
                top.add(new TopVoter(player.name.isEmpty() ? key : player.name, player.month));
            }
        });
        top.sort(Comparator.comparingInt(TopVoter::votes).reversed()
                .thenComparing(voter -> voter.name().toLowerCase(Locale.ROOT)));
        return top.size() > limit ? List.copyOf(top.subList(0, Math.max(0, limit))) : top;
    }

    /** Returns false when the player's queue is full. */
    public synchronized boolean enqueue(String name, String site, int cap) {
        return enqueue(name, QueuedVote.of(site), cap);
    }

    /** Returns false when the player's queue is full. */
    public synchronized boolean enqueue(String name, QueuedVote vote, int cap) {
        Player player = player(name);
        if (player.queue.size() >= cap) {
            return false;
        }
        player.queue.add(vote.encode());
        changed();
        return true;
    }

    /** Removes one queued vote from that site, if there is one. */
    public synchronized void removeQueued(String name, String site) {
        Player player = players.get(key(name));
        if (player == null) {
            return;
        }
        for (int index = 0; index < player.queue.size(); index++) {
            if (QueuedVote.decode(player.queue.get(index)).site().equals(site)) {
                player.queue.remove(index);
                changed();
                return;
            }
        }
    }

    /** Removes this exact queued vote, numbers included, if it is still queued. */
    public synchronized void removeQueued(String name, QueuedVote vote) {
        Player player = players.get(key(name));
        if (player != null && player.queue.remove(vote.encode())) {
            changed();
        }
    }

    /**
     * Keeps a vote that is on its way to a backend in the file until
     * {@link #settled}, so a crash of the proxy in between does not lose it.
     */
    public synchronized void sent(String name, QueuedVote vote) {
        player(name).inFlight.add(vote.encode());
        changed();
    }

    /** The backend confirmed the vote, or it is back in the queue. */
    public synchronized void settled(String name, QueuedVote vote) {
        Player player = players.get(key(name));
        if (player != null && player.inFlight.remove(vote.encode())) {
            changed();
        }
    }

    /** The sites of the queued votes, which are removed from the queue. */
    public synchronized List<String> drainQueue(String name) {
        return drainQueuedVotes(name).stream().map(QueuedVote::site).toList();
    }

    public synchronized List<QueuedVote> drainQueuedVotes(String name) {
        Player player = players.get(key(name));
        if (player == null || player.queue.isEmpty()) {
            return List.of();
        }
        List<QueuedVote> taken = player.queue.stream().map(QueuedVote::decode).toList();
        player.queue.clear();
        changed();
        return taken;
    }

    /** Votes of all players that wait in the queue. */
    public synchronized int queuedTotal() {
        return players.values().stream().mapToInt(player -> player.queue.size()).sum();
    }

    public synchronized int queueSize(String name) {
        Player player = players.get(key(name));
        return player == null ? 0 : player.queue.size();
    }

    /** Counts one vote towards the party and returns how many are still missing. */
    public synchronized int addPartyVote(int needed) {
        partyVotes++;
        changed();
        if (partyVotes >= needed) {
            partyVotes = 0;
            return 0;
        }
        return needed - partyVotes;
    }

    public synchronized int partyVotes() {
        return partyVotes;
    }

    /**
     * Gives the next vote of {@code name} its numbers on the proxy: one more
     * vote in total and this month, and the next place in the network sequence.
     */
    public synchronized NetworkCount countNetworkVote(String name) {
        VoteCounts counts = addVote(name, MilestonePeriod.TOTAL);
        networkVotes = Math.max(0L, networkVotes) + 1;
        return new NetworkCount(counts.total(), counts.month(), counts.streak(), counts.streakGrew(), networkVotes);
    }

    /**
     * Takes over the numbers the proxy gave a vote, instead of counting it here.
     * A count above the proxy's wins, so totals from before the server joined
     * the network are not lost: the proxy learns them from the ack.
     */
    public synchronized VoteCounts applyNetworkCount(String name, NetworkCount count, MilestonePeriod period) {
        Player player = player(name);
        player.name = name;
        rollMonth(player);
        player.total = Math.max(count.total(), player.total + 1);
        player.month = atMonthTurn() ? player.month + 1 : Math.max(count.month(), player.month + 1);
        if (count.streak() > 0) {
            player.streak = count.streak();
            player.streakDay = today();
        }
        int after = period == MilestonePeriod.TOTAL ? player.total : player.month;
        networkVotes = Math.max(networkVotes, count.sequence());
        changed();
        // The local count may lag behind votes other backends paid out, so only this one vote
        // counts as crossed; otherwise their milestones would pay a second time here.
        return new VoteCounts(after - 1, after, player.total, player.month, player.streak, count.streakGrew());
    }

    /** Raises the counts of {@code name} to at least these values; used on the proxy for backend acks. */
    public synchronized void raiseCounts(String name, int total, int month) {
        Player player = player(name);
        rollMonth(player);
        int thisMonth = atMonthTurn() ? player.month : month;
        if (total > player.total || thisMonth > player.month) {
            player.total = Math.max(player.total, total);
            player.month = Math.max(player.month, thisMonth);
            changed();
        }
    }

    public NetworkSync networkSync(String name, int topSize) {
        return networkSync(name, topSize, 0);
    }

    /**
     * What the proxy knows about one player, for the backend's menu and placeholders.
     * Votes that have their numbers but no ack yet are left out: they are sent again
     * after this, and the backend would count them a second time. {@code inFlight} are
     * those not in the queue.
     */
    public synchronized NetworkSync networkSync(String name, int topSize, int inFlight) {
        Player player = players.get(key(name));
        PlayerVotes votes = votes(name);
        Map<String, Long> sites = player == null ? Map.of() : new LinkedHashMap<>(player.siteVotes);
        long last = player == null ? 0L : player.lastVote;
        long streakDay = player == null ? 0L : player.streakDay;
        int unconfirmed = inFlight + (player == null ? 0 : (int) player.queue.stream()
                .filter(raw -> QueuedVote.decode(raw).count() != null).count());
        return new NetworkSync(name, Math.max(0, votes.total() - unconfirmed),
                Math.max(0, votes.month() - unconfirmed), votes.streak(), streakDay, last, sites,
                Math.max(0L, networkVotes), topThisMonth(topSize));
    }

    /**
     * Takes over what the proxy sent; counts only grow, as in {@link #applyNetworkCount}.
     * Players the proxy knows nothing about are not added, so a backend's file does not
     * collect a row for every visitor.
     */
    public synchronized void applySync(NetworkSync sync) {
        networkTop = List.copyOf(sync.top());
        if (sync.sequence() > networkVotes) {
            networkVotes = sync.sequence();
            dirty.set(true);
        }
        boolean nothingKnown = sync.total() == 0 && sync.month() == 0 && sync.lastVote() == 0
                && sync.streak() == 0 && sync.sites().isEmpty();
        if (nothingKnown) {
            return;
        }
        Player player = player(sync.player());
        player.name = sync.player();
        rollMonth(player);
        int total = Math.max(player.total, sync.total());
        int month = atMonthTurn() ? player.month : Math.max(player.month, sync.month());
        long lastVote = Math.max(player.lastVote, sync.lastVote());
        Map<String, Long> sites = new LinkedHashMap<>(player.siteVotes);
        sync.sites().forEach((site, at) -> sites.merge(site.toLowerCase(Locale.ROOT), at, Math::max));
        boolean changed = total != player.total || month != player.month || lastVote != player.lastVote
                || sync.streak() != player.streak || sync.streakDay() != player.streakDay
                || !sites.equals(player.siteVotes);
        if (!changed) {
            return;
        }
        player.total = total;
        player.month = month;
        player.lastVote = lastVote;
        player.streak = sync.streak();
        player.streakDay = sync.streakDay();
        player.siteVotes.clear();
        player.siteVotes.putAll(sites);
        dirty.set(true);
    }

    /** The network vote sequence, or -1 outside a network. */
    public synchronized long networkVotes() {
        return networkVotes;
    }

    /** Records that a Votifier vote from the configured site was rewarded just now. */
    public synchronized void markVotifierVote(String name) {
        markVotifierVote(name, clock.instant());
    }

    /**
     * Records that a Votifier vote from the configured site, cast at {@code castAt},
     * was rewarded. The cast time and not the arrival counts, so a delivery the
     * site retried an hour later still matches the polled vote.
     */
    public synchronized void markVotifierVote(String name, Instant castAt) {
        player(name).votifierAt.add(castAt.toEpochMilli());
        changed();
    }

    /**
     * True the first time a Votifier vote with this cast time arrives for the
     * player from that site. A site that retries a delivery it thinks failed
     * sends the same cast time again. Only for times the site sent: a vote
     * without one gets the arrival time, which never repeats.
     */
    public synchronized boolean firstVotifierDelivery(String name, String site, Instant castAt) {
        return markHandled(VOTIFIER_PREFIX + key(name) + '|' + site.toLowerCase(Locale.ROOT) + '|'
                + castAt.toEpochMilli());
    }

    /**
     * True the first time a backend sees the vote with this id from a proxy, and
     * remembers it, also across restarts. A repeat is a resend after a lost ack.
     */
    public synchronized boolean markForwarded(String name, long id) {
        Player player = player(name);
        if (player.forwarded.contains(id)) {
            return false;
        }
        player.forwarded.add(id);
        player.forwardedAt = clock.millis();
        while (player.forwarded.size() > MAX_FORWARDED) {
            Iterator<Long> oldest = player.forwarded.iterator();
            oldest.next();
            oldest.remove();
        }
        changed();
        return true;
    }

    /** Undoes {@link #markForwarded} for a vote that could not be handled, so its resend counts. */
    public synchronized void forgetForwarded(String name, long id) {
        Player player = players.get(key(name));
        if (player != null && player.forwarded.remove(id)) {
            changed();
        }
    }

    /**
     * True when a Votifier vote for that player was rewarded within
     * {@code tolerance} after {@code castAt}. The site stores a vote before
     * sending it, so the mark normally lies after {@code castAt}. The site lets
     * a player vote again from 00:00 UTC, so a mark on the next day is another
     * vote.
     */
    public synchronized boolean votifierHandled(String name, Instant castAt, Duration tolerance) {
        Player player = players.get(key(name));
        if (player == null) {
            return false;
        }
        long cast = castAt.toEpochMilli();
        long ahead = tolerance.toMillis();
        return player.votifierAt.stream()
                .anyMatch(stamp -> day(stamp) == day(cast)
                        && (Math.abs(stamp - cast) <= CLOCK_SLACK.toMillis()
                        || stamp > cast && stamp - cast <= ahead));
    }

    /**
     * A vote from the configured site can arrive twice: over Votifier and through
     * the site API. Returns true for the first of the two and records it, false
     * when the other path already handled the same vote.
     */
    public synchronized boolean firstSiteDelivery(String name, boolean fromVotifier, Instant castAt) {
        if (fromVotifier) {
            if (polledHandled(name, castAt)) {
                return false;
            }
            markVotifierVote(name, castAt);
            return true;
        }
        if (votifierHandled(name, castAt, SAME_VOTE)) {
            return false;
        }
        markPolledVote(name, castAt);
        return true;
    }

    public synchronized void markPolledVote(String name, Instant castAt) {
        player(name).polledAt.add(castAt.toEpochMilli());
        changed();
    }

    /**
     * True when a vote cast at {@code castAt} was already rewarded through the
     * site API. The site sends the cast time in the Votifier timestamp, so a
     * late Votifier delivery of the same vote matches it.
     */
    public synchronized boolean polledHandled(String name, Instant castAt) {
        Player player = players.get(key(name));
        if (player == null) {
            return false;
        }
        long cast = castAt.toEpochMilli();
        return player.polledAt.stream().anyMatch(stamp -> day(stamp) == day(cast)
                && Math.abs(stamp - cast) <= CLOCK_SLACK.toMillis());
    }

    /** True the first time a vote id is seen. */
    public synchronized boolean markHandled(String voteId) {
        if (handledVotes.containsKey(voteId)) {
            return false;
        }
        handledVotes.put(voteId, clock.millis());
        changed();
        return true;
    }

    public synchronized void forgetHandled(String voteId) {
        if (handledVotes.remove(voteId) != null) {
            changed();
        }
    }

    private Player player(String name) {
        return players.computeIfAbsent(key(name), ignored -> {
            Player player = new Player();
            player.name = name;
            player.monthKey = currentMonth();
            return player;
        });
    }

    private void rollMonth(Player player) {
        String now = currentMonth();
        if (!now.equals(player.monthKey)) {
            player.monthKey = now;
            player.month = 0;
            dirty.set(true);
        }
    }

    // A month count from the other side may still belong to last month, and it would stay for all of
    // the new one because counts only grow. The next vote or join after the turn brings it again.
    private boolean atMonthTurn() {
        Instant now = clock.instant();
        return !MONTH.format(now.minus(MONTH_TURN)).equals(MONTH.format(now.plus(MONTH_TURN)));
    }

    private void prune() {
        long cutoff = clock.millis() - HISTORY.toMillis();
        long siteCutoff = clock.millis() - SITE_HISTORY.toMillis();
        long forwardedCutoff = clock.millis() - FORWARDED_HISTORY.toMillis();
        handledVotes.values().removeIf(stamp -> stamp < cutoff);
        players.values().forEach(player -> {
            player.votifierAt.removeIf(stamp -> stamp < cutoff);
            player.polledAt.removeIf(stamp -> stamp < cutoff);
            player.siteVotes.values().removeIf(stamp -> stamp < siteCutoff);
            if (player.forwardedAt < forwardedCutoff) {
                player.forwarded.clear();
            }
        });
    }

    private void changed() {
        dirty.set(true);
        urgent.set(true);
    }

    private String currentMonth() {
        return MONTH.format(clock.instant());
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static final class Player {
        /** As the player wrote it; the map key is lower case. */
        String name = "";
        int total;
        int month;
        String monthKey = "";
        final List<String> queue = new ArrayList<>();
        /** Sent to a backend and not confirmed yet; saved with the queue. */
        final List<String> inFlight = new ArrayList<>();
        final List<Long> votifierAt = new ArrayList<>();
        /** Cast times of votes rewarded through the site API. */
        final List<Long> polledAt = new ArrayList<>();
        /** Never pruned, so the menu can say how long ago the last vote was. */
        long lastVote;
        int streak;
        /** UTC day (days since 1970) of the last vote that counted for the streak. */
        long streakDay;
        final Map<String, Long> siteVotes = new LinkedHashMap<>();
        /** Ids of the votes a proxy forwarded, oldest first. */
        final Set<Long> forwarded = new LinkedHashSet<>();
        /** When the last of them arrived. */
        long forwardedAt;
    }

    private static void readForwarded(String raw, Set<Long> into) {
        for (String id : raw.trim().split(" +")) {
            try {
                into.add(Long.parseLong(id));
            } catch (NumberFormatException ignored) {
                // skip corrupted entries
            }
        }
    }

    private static void readStamps(List<String> raw, List<Long> into) {
        for (String stamp : raw) {
            try {
                into.add(Long.parseLong(stamp));
            } catch (NumberFormatException ignored) {
                // skip corrupted timestamps
            }
        }
    }
}
