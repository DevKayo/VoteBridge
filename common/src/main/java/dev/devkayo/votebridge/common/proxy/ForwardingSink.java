package dev.devkayo.votebridge.common.proxy;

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
import dev.devkayo.votebridge.common.store.VoteStore;

/**
 * Proxy sink for {@code execute: SERVER}: forwards votes to the player's backend
 * server and requeues them when the backend does not acknowledge in time.
 */
public final class ForwardingSink implements VoteSink {

    /** Backends handle plugin messages on the main thread, so a lag spike delays the ack. */
    public static final long ACK_TIMEOUT_MILLIS = 15_000L;

    /** A late ack within this window still removes the requeued vote again. */
    private static final long LATE_ACK_MILLIS = 300_000L;
    private static final int LATE_ACK_MEMORY = 1_000;
    private static final long HINT_MILLIS = 600_000L;

    private record Pending(String player, String site, long sentAt) {
    }

    private final Platform platform;
    private final VoteStore store;
    private final Supplier<PluginConfig> config;
    private final ForwardSender sender;
    private final LongSupplier clock;
    private final Map<Long, Pending> pending = new ConcurrentHashMap<>();
    private final Map<Long, Pending> requeued = new LinkedHashMap<>();
    private final OncePer hint = new OncePer(HINT_MILLIS);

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
    public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
        if (!VoteInput.validPlayer(player)) {
            VoteInput.reportRejected(platform, player, site);
            return;
        }
        String source = VoteInput.site(site);
        PluginConfig settings = config.get();
        if (fromVotifier && source.equalsIgnoreCase(settings.site().host())) {
            store.markVotifierVote(player);
        } else if (!fromVotifier && source.equalsIgnoreCase(settings.site().host())
                && store.votifierHandled(player, castAt, VoteStore.SAME_VOTE)) {
            return;
        }
        String vote = "Vote for " + player + " from " + source;
        if (deliver(player, source, castAt)) {
            platform.info(vote + ": sent to the backend server " + player + " is on.");
            return;
        }
        if (!settings.offline().queue()) {
            platform.info(vote + ": " + player + " is not on a backend server and offline.queue is off,"
                    + " so it is dropped.");
            return;
        }
        if (store.enqueue(player, source, settings.offline().maxPerPlayer())) {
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
        List<String> queued = store.drainQueue(player);
        int sent = 0;
        for (String site : queued) {
            if (deliver(player, site, Instant.now())) {
                sent++;
            } else {
                store.enqueue(player, site, config.get().offline().maxPerPlayer());
            }
        }
        return sent;
    }

    public void acknowledge(byte[] data) {
        Long nonce = ProxyVoteMessage.acknowledged(data, config.get().proxySecret());
        if (nonce == null || pending.remove(nonce) != null) {
            return;
        }
        Pending late;
        synchronized (requeued) {
            late = requeued.remove(nonce);
        }
        if (late != null) {
            store.removeQueued(late.player(), late.site());
        }
    }

    /** Puts every vote whose ack is overdue back into the queue. */
    public void sweep() {
        long now = clock.getAsLong();
        for (Map.Entry<Long, Pending> entry : pending.entrySet()) {
            Pending vote = entry.getValue();
            if (now - vote.sentAt() >= ACK_TIMEOUT_MILLIS && pending.remove(entry.getKey(), vote)) {
                platform.info("Vote for " + vote.player() + " from " + vote.site() + ": the backend did not"
                        + " confirm it, so it waits on the proxy for the next join.");
                if (hint.due(now)) {
                    platform.warn("A backend did not confirm a forwarded vote. Every backend players can be"
                            + " on needs the server jar and the proxy's proxy.secret: run /vb proxysecret"
                            + " on the proxy console and compare.");
                }
                requeue(vote);
                remember(entry.getKey(), vote, now);
            }
        }
    }

    /** Requeues every vote still waiting for an ack; called on shutdown and reload. */
    public void returnPending() {
        for (Map.Entry<Long, Pending> entry : pending.entrySet()) {
            if (pending.remove(entry.getKey(), entry.getValue())) {
                requeue(entry.getValue());
            }
        }
    }

    private boolean deliver(String player, String site, Instant castAt) {
        String secret = config.get().proxySecret();
        if (secret.isEmpty()) {
            return false;
        }
        long now = clock.getAsLong();
        ProxyVoteMessage message = new ProxyVoteMessage(player, site, castAt.toEpochMilli(), now);
        pending.put(message.nonce(), new Pending(player, site, now));
        if (sender.send(player, ProxyVoteMessage.CHANNEL, message.encode(secret))) {
            return true;
        }
        pending.remove(message.nonce());
        return false;
    }

    private void requeue(Pending vote) {
        PluginConfig settings = config.get();
        if (!settings.offline().queue()
                || !store.enqueue(vote.player(), vote.site(), settings.offline().maxPerPlayer())) {
            platform.info("Vote for " + vote.player() + " from " + vote.site() + " could not be queued again"
                    + " and is lost.");
        }
    }

    private void remember(long nonce, Pending vote, long now) {
        synchronized (requeued) {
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
}
