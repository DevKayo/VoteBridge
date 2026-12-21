package dev.devkayo.votebridge.common.proxy;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;
import java.util.function.Supplier;
import dev.devkayo.votebridge.common.OncePer;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteInput;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.QueuedVote;
import dev.devkayo.votebridge.common.store.VoteStore;

/**
 * Proxy sink for {@code execute: SERVER}: forwards votes to the player's backend
 * server and requeues them when the backend does not acknowledge in time.
 *
 * <p>The proxy is the one place that counts votes on a network. A vote gets its
 * numbers (total, month, place in the vote party sequence) the first time it
 * is handed to a backend, like a single server counts a queued vote when its
 * reward is paid. A vote that is sent again after a missing ack keeps them, and
 * its id, which goes out as the nonce: the backend remembers the ids it handled,
 * so an ack lost on the way back does not pay the vote twice.
 */
public final class ForwardingSink implements VoteSink {

    /**
     * Longer than a backend accepts a message ({@link ProxyVoteMessage#MAX_AGE_MILLIS})
     * plus some clock drift. If the vote went back into the queue earlier, a backend
     * that recovers from a freeze could pay it after another one already did.
     */
    public static final long ACK_TIMEOUT_MILLIS = ProxyVoteMessage.MAX_AGE_MILLIS + 30_000L;

    /** A late ack within this window still removes the requeued vote again. */
    private static final long LATE_ACK_MILLIS = 300_000L;
    private static final int LATE_ACK_MEMORY = 1_000;
    private static final long HINT_MILLIS = 600_000L;
    private static final SecureRandom IDS = new SecureRandom();

    private record Pending(String player, QueuedVote vote, long sentAt) {
    }

    private final Platform platform;
    private final VoteStore store;
    private final Supplier<PluginConfig> config;
    private final ForwardSender sender;
    private final LongSupplier clock;

    /** Guards moving a vote between {@code pending}, {@code requeued} and the queue. */
    private final Object lock = new Object();
    private final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Long, Pending> requeued = new LinkedHashMap<>();
    private final OncePer hint = new OncePer(HINT_MILLIS);
    private final OncePer outdated = new OncePer(HINT_MILLIS);

    public ForwardingSink(Platform platform, VoteStore store, Supplier<PluginConfig> config, ForwardSender sender) {
        this(platform, store, config, sender, System::currentTimeMillis);
    }

    public ForwardingSink(Platform platform, VoteStore store, Supplier<PluginConfig> config, ForwardSender sender,
            LongSupplier clock) {
        this.platform = platform;
        this.store = store;
        this.config = config;
        this.sender = sender;
        this.clock = clock;
    }

    @Override
    public void acceptVotifier(String player, String site, Instant sent) {
        if (sent != null && VoteInput.validPlayer(player)
                && !store.firstVotifierDelivery(player, VoteInput.site(site), sent)) {
            platform.info("Vote for " + player + " from " + VoteInput.site(site) + ": the site sent the same"
                    + " vote again over Votifier, skipped.");
            return;
        }
        accept(player, site, true, sent == null ? Instant.ofEpochMilli(clock.getAsLong()) : sent);
    }

    @Override
    public void acceptTest(String player, String site) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return;
        }
        forward(player, VoteInput.site(site), Instant.ofEpochMilli(clock.getAsLong()), config.get());
    }

    @Override
    public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return;
        }
        String source = VoteInput.site(site);
        PluginConfig settings = config.get();
        if (source.equalsIgnoreCase(settings.site().host()) && !store.firstSiteDelivery(player, fromVotifier, castAt)) {
            platform.info("Vote for " + player + " from " + source + ": already rewarded the other way, skipped.");
            return;
        }
        forward(player, source, castAt, settings);
    }

    private void forward(String player, String source, Instant castAt, PluginConfig settings) {
        store.recordVote(player, source, castAt);
        String vote = "Vote for " + player + " from " + source;
        QueuedVote queued = new QueuedVote(source, castAt.toEpochMilli(), null);
        if (deliver(player, queued)) {
            platform.info(vote + ": sent to the backend server " + player + " is on.");
            return;
        }
        if (!settings.offline().queue()) {
            platform.info(vote + ": " + player + " is not on a backend server and offline.queue is off,"
                    + " so it is dropped.");
            return;
        }
        if (store.enqueue(player, queued, settings.offline().maxPerPlayer())) {
            platform.info(vote + ": " + player + " is not on a backend server, the vote waits on the proxy.");
            String message = settings.messages().render("queued", Map.of("player", player, "site", source));
            if (!message.isEmpty() && platform.isOnline(player)) {
                platform.sendMessage(player, message);
            }
        } else {
            platform.info("Queue of " + player + " is full, vote for " + source + " dropped.");
        }
    }

    /** Returns how many votes were sent, not how many arrived. */
    @Override
    public int claim(String player) {
        List<QueuedVote> queued = store.drainQueuedVotes(player);
        int sent = 0;
        for (QueuedVote vote : queued) {
            if (deliver(player, vote)) {
                sent++;
            } else {
                store.enqueue(player, vote, config.get().offline().maxPerPlayer());
            }
        }
        return sent;
    }

    /** Sends the proxy's numbers of a player to the backend the player just joined. */
    public void sync(String player, int topSize) {
        String secret = config.get().proxySecret();
        if (!secret.isEmpty()) {
            NetworkSync numbers;
            synchronized (lock) {
                int inFlight = (int) pending.values().stream()
                        .filter(vote -> vote.player().equalsIgnoreCase(player)).count();
                numbers = store.networkSync(player, topSize, inFlight);
            }
            send(player, ProxySyncMessage.encode(numbers, clock.getAsLong(), secret));
        }
    }

    public void acknowledge(byte[] data) {
        ProxyVoteMessage.Ack ack = ProxyVoteMessage.acknowledged(data, config.get().proxySecret());
        if (ack == null) {
            return;
        }
        if (ack.oldVersion() && outdated.due(clock.getAsLong())) {
            platform.warn("A backend server runs VoteBridge 1.1 or older and confirmed a vote in the old"
                    + " format. Votes keep arriving, but network-wide counts only work when every backend"
                    + " and the proxy run the same version. Update the server jar on every backend.");
        }
        Pending answered;
        synchronized (lock) {
            answered = pending.remove(ack.nonce());
            Pending late = requeued.remove(ack.nonce());
            if (late != null) {
                // The ack may belong to an earlier send of a vote that waits in the queue again.
                store.removeQueued(late.player(), late.vote());
                answered = answered == null ? late : answered;
            }
            if (answered != null) {
                store.settled(answered.player(), answered.vote());
            }
        }
        // A backend that counted more votes before it joined the network passes its count on here.
        if (answered != null && ack.total() > 0) {
            store.raiseCounts(answered.player(), ack.total(), ack.month());
        }
    }

    /** Votes sent to a backend that has not confirmed them yet. */
    public int unconfirmed() {
        return pending.size();
    }

    /** Puts every vote whose ack is overdue back into the queue. */
    public void sweep() {
        long now = clock.getAsLong();
        for (Map.Entry<Long, Pending> entry : pending.entrySet()) {
            Pending vote = entry.getValue();
            if (now - vote.sentAt() < ACK_TIMEOUT_MILLIS) {
                continue;
            }
            synchronized (lock) {
                if (!pending.remove(entry.getKey(), vote)) {
                    continue;
                }
                remember(entry.getKey(), vote, now);
                requeue(vote);
            }
            platform.info("Vote for " + vote.player() + " from " + vote.vote().site() + ": the backend"
                    + " did not confirm it, so it waits on the proxy for the next join.");
            if (hint.due(now)) {
                platform.warn("A backend did not confirm a forwarded vote, so it waits on the proxy."
                        + " Either that backend runs an older VoteBridge than this proxy (update the"
                        + " server jar there; proxy and backends must run the same version), or it"
                        + " has a different proxy.secret (run /vb proxysecret on this console and"
                        + " compare), or its clock is more than a minute off (its console says so), or it"
                        + " has no VoteBridge server jar at all.");
            }
        }
    }

    /** Requeues every vote still waiting for an ack; called on shutdown. */
    public void returnPending() {
        for (Map.Entry<Long, Pending> entry : pending.entrySet()) {
            synchronized (lock) {
                if (pending.remove(entry.getKey(), entry.getValue())) {
                    remember(entry.getKey(), entry.getValue(), clock.getAsLong());
                    requeue(entry.getValue());
                }
            }
        }
    }

    // Numbers are only given out once the player is on a backend, so a vote waiting for an
    // offline player does not hold up the vote party.
    private boolean deliver(String player, QueuedVote vote) {
        String secret = config.get().proxySecret();
        if (secret.isEmpty() || !sender.connected(player)) {
            return false;
        }
        QueuedVote numbered = vote.count() == null ? vote.withCount(store.countNetworkVote(player)) : vote;
        // Votes queued by an older version have no id yet; they get one on their first send from here.
        if (numbered.id() == 0L) {
            numbered = numbered.withId(newId());
        }
        long now = clock.getAsLong();
        long castAt = numbered.castAt() > 0 ? numbered.castAt() : now;
        ProxyVoteMessage message = new ProxyVoteMessage(player, numbered.site(), castAt, now, numbered.id(),
                currentMonth(player, numbered.count()));
        Pending sent = new Pending(player, numbered, now);
        store.sent(player, numbered);
        pending.put(message.nonce(), sent);
        if (!send(player, message.encode(secret))) {
            // Already counted, so it goes back into the queue with its numbers.
            synchronized (lock) {
                if (pending.remove(message.nonce(), sent)) {
                    requeue(sent);
                }
            }
        }
        return true;
    }

    // Velocity throws when the connection to the backend closed a moment ago.
    private boolean send(String player, byte[] payload) {
        try {
            return sender.send(player, ProxyVoteMessage.CHANNEL, payload);
        } catch (RuntimeException disconnected) {
            return false;
        }
    }

    // A vote that waited over the turn of the month still carries last month's count, which
    // would become the player's count for the new month.
    private NetworkCount currentMonth(String player, NetworkCount count) {
        int month = Math.min(count.month(), store.votes(player).month());
        return new NetworkCount(count.total(), month, count.streak(), count.streakGrew(), count.sequence());
    }

    private static long newId() {
        long id;
        do {
            id = IDS.nextLong();
        } while (id == 0L);
        return id;
    }

    private void requeue(Pending pending) {
        PluginConfig settings = config.get();
        store.settled(pending.player(), pending.vote());
        if (!settings.offline().queue()
                || !store.enqueue(pending.player(), pending.vote(), settings.offline().maxPerPlayer())) {
            platform.info("Vote for " + pending.player() + " from " + pending.vote().site() + " could not be"
                    + " queued again and is lost.");
        }
    }

    private void remember(long nonce, Pending vote, long now) {
        requeued.remove(nonce);
        requeued.put(nonce, vote);
        Iterator<Map.Entry<Long, Pending>> oldest = requeued.entrySet().iterator();
        while (oldest.hasNext()) {
            Pending entry = oldest.next().getValue();
            if (requeued.size() <= LATE_ACK_MEMORY && now - entry.sentAt() < LATE_ACK_MILLIS) {
                break;
            }
            oldest.remove();
        }
    }
}
