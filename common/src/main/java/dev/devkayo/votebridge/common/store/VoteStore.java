package dev.devkayo.votebridge.common.store;

import java.io.IOException;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Section;
import dev.devkayo.votebridge.common.config.Yaml;

/**
 * Vote counts, the offline queue and the bookkeeping that prevents double
 * rewards. Thread safe; only {@link #flush()} touches the disk.
 */
public final class VoteStore {

    /** The site API only serves the last 24 hours. */
    private static final Duration HISTORY = Duration.ofHours(26);

    /** How long after a Votifier delivery the same vote may still show up in a poll. */
    public static final Duration SAME_VOTE = Duration.ofMinutes(30);

    /** Allowed clock drift between site and server. */
    private static final Duration CLOCK_SLACK = Duration.ofMinutes(2);

    private static final DateTimeFormatter MONTH =
            DateTimeFormatter.ofPattern("yyyy-MM").withZone(ZoneOffset.UTC);

    private final Path file;
    private final Clock clock;
    private final Map<String, Player> players = new HashMap<>();
    private final Map<String, Long> handledVotes = new HashMap<>();
    private final AtomicBoolean dirty = new AtomicBoolean();
    private final Object writeLock = new Object();
    /** Set when the file could neither be read nor moved aside, so it must not be overwritten. */
    private volatile boolean frozen;
    private int partyVotes;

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
        if (!Files.exists(file)) {
            return;
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            Section root = Yaml.read(reader, Yaml.MAX_STORE_CODE_POINTS);
            partyVotes = root.integer("party-votes", 0);
            Section playerSection = root.section("players");
            for (String name : playerSection.keys()) {
                Section entry = playerSection.section(name);
                Player player = new Player();
                player.total = entry.integer("total", 0);
                player.month = entry.integer("month", 0);
                player.monthKey = entry.string("month-key", currentMonth());
                player.queue.addAll(entry.strings("queue"));
                readStamps(entry.strings("votifier-at"), player.votifierAt);
                readStamps(entry.strings("polled-at"), player.polledAt);
                players.put(key(name), player);
            }
            Section handled = root.section("handled-votes");
            for (String id : handled.keys()) {
                handledVotes.put(id, handled.longValue(id, 0L));
            }
        }
        prune();
    }

    /** Writes the file if something changed since the last write. */
    public void flush() throws IOException {
        synchronized (writeLock) {
            if (frozen || !dirty.getAndSet(false)) {
                return;
            }
            Path temporary = file.resolveSibling(file.getFileName() + ".tmp");
            try {
                String yaml = snapshot();
                Files.createDirectories(file.getParent());
                Files.writeString(temporary, yaml, StandardCharsets.UTF_8);
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException error) {
                dirty.set(true);
                throw error;
            } catch (RuntimeException error) {
                dirty.set(true);
                throw new IOException("votes could not be serialised: " + error.getMessage(), error);
            }
        }
    }

    private synchronized String snapshot() {
        prune();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("party-votes", partyVotes);
        Map<String, Object> playerMap = new LinkedHashMap<>();
        players.forEach((name, player) -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("total", player.total);
            entry.put("month", player.month);
            entry.put("month-key", player.monthKey);
            entry.put("queue", new ArrayList<>(player.queue));
            List<String> stamps = new ArrayList<>();
            player.votifierAt.forEach(stamp -> stamps.add(Long.toString(stamp)));
            entry.put("votifier-at", stamps);
            List<String> polled = new ArrayList<>();
            player.polledAt.forEach(stamp -> polled.add(Long.toString(stamp)));
            entry.put("polled-at", polled);
            playerMap.put(name, entry);
        });
        root.put("players", playerMap);
        root.put("handled-votes", new LinkedHashMap<>(handledVotes));
        return Yaml.write(root);
    }

    public synchronized VoteCounts addVote(String name, MilestonePeriod period) {
        Player player = player(name);
        rollMonth(player);
        int before = period == MilestonePeriod.TOTAL ? player.total : player.month;
        player.total++;
        player.month++;
        int after = period == MilestonePeriod.TOTAL ? player.total : player.month;
        dirty.set(true);
        return new VoteCounts(before, after, player.total, player.month);
    }

    public synchronized PlayerVotes votes(String name) {
        Player player = players.get(key(name));
        if (player == null) {
            return PlayerVotes.NONE;
        }
        rollMonth(player);
        return new PlayerVotes(player.total, player.month, player.queue.size());
    }

    /** Returns false when the player's queue is full. */
    public synchronized boolean enqueue(String name, String site, int cap) {
        Player player = player(name);
        if (player.queue.size() >= cap) {
            return false;
        }
        player.queue.add(site);
        dirty.set(true);
        return true;
    }

    /** Removes one queued vote from that site, if there is one. */
    public synchronized void removeQueued(String name, String site) {
        Player player = players.get(key(name));
        if (player != null && player.queue.remove(site)) {
            dirty.set(true);
        }
    }

    public synchronized List<String> drainQueue(String name) {
        Player player = players.get(key(name));
        if (player == null || player.queue.isEmpty()) {
            return List.of();
        }
        List<String> taken = List.copyOf(player.queue);
        player.queue.clear();
        dirty.set(true);
        return taken;
    }

    public synchronized int queueSize(String name) {
        Player player = players.get(key(name));
        return player == null ? 0 : player.queue.size();
    }

    /** Counts one vote towards the party and returns how many are still missing. */
    public synchronized int addPartyVote(int needed) {
        partyVotes++;
        dirty.set(true);
        if (partyVotes >= needed) {
            partyVotes = 0;
            return 0;
        }
        return needed - partyVotes;
    }

    public synchronized int partyVotes() {
        return partyVotes;
    }

    /** Records that a Votifier vote from the configured site was rewarded just now. */
    public synchronized void markVotifierVote(String name) {
        player(name).votifierAt.add(clock.millis());
        dirty.set(true);
    }

    /**
     * True when a Votifier vote for that player was rewarded within
     * {@code tolerance} after {@code castAt}. The site stores a vote before
     * sending it, so the mark normally lies after {@code castAt}.
     */
    public synchronized boolean votifierHandled(String name, Instant castAt, Duration tolerance) {
        Player player = players.get(key(name));
        if (player == null) {
            return false;
        }
        long cast = castAt.toEpochMilli();
        long ahead = tolerance.toMillis();
        return player.votifierAt.stream()
                .anyMatch(stamp -> stamp - cast <= ahead && cast - stamp <= CLOCK_SLACK.toMillis());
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
            markVotifierVote(name);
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
        dirty.set(true);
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
        return player.polledAt.stream().anyMatch(stamp -> Math.abs(stamp - cast) <= CLOCK_SLACK.toMillis());
    }

    /** True the first time a vote id is seen. */
    public synchronized boolean markHandled(String voteId) {
        if (handledVotes.containsKey(voteId)) {
            return false;
        }
        handledVotes.put(voteId, clock.millis());
        dirty.set(true);
        return true;
    }

    public synchronized void forgetHandled(String voteId) {
        if (handledVotes.remove(voteId) != null) {
            dirty.set(true);
        }
    }

    private Player player(String name) {
        return players.computeIfAbsent(key(name), ignored -> {
            Player player = new Player();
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

    private void prune() {
        long cutoff = clock.millis() - HISTORY.toMillis();
        handledVotes.values().removeIf(stamp -> stamp < cutoff);
        players.values().forEach(player -> {
            player.votifierAt.removeIf(stamp -> stamp < cutoff);
            player.polledAt.removeIf(stamp -> stamp < cutoff);
        });
    }

    private String currentMonth() {
        return MONTH.format(clock.instant());
    }

    private static String key(String name) {
        return name.toLowerCase(Locale.ROOT);
    }

    private static final class Player {
        int total;
        int month;
        String monthKey = "";
        final List<String> queue = new ArrayList<>();
        final List<Long> votifierAt = new ArrayList<>();
        /** Cast times of votes rewarded through the site API. */
        final List<Long> polledAt = new ArrayList<>();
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
