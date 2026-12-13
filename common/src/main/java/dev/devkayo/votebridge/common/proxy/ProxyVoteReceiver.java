package dev.devkayo.votebridge.common.proxy;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Supplier;
import dev.devkayo.votebridge.common.Debug;
import dev.devkayo.votebridge.common.OncePer;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteInput;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.PlayerVotes;

/**
 * Backend side of vote forwarding. Invalid and replayed messages are dropped
 * silently, since any client can send on the channel.
 */
public final class ProxyVoteReceiver {

    private static final int REPLAY_MEMORY = 512;
    private static final long MISMATCH_MILLIS = 600_000L;

    private final Platform platform;
    private final Supplier<PluginConfig> config;
    private final Supplier<VoteSink> sink;
    private final Path configFile;
    private final OncePer mismatch = new OncePer(MISMATCH_MILLIS);
    private final OncePer stale = new OncePer(MISMATCH_MILLIS);
    private final OncePer outdated = new OncePer(MISMATCH_MILLIS);
    private final Set<String> seen = new LinkedHashSet<>();

    private volatile boolean greeted;

    public ProxyVoteReceiver(Platform platform, Supplier<PluginConfig> config,
            Supplier<VoteSink> sink, Path configFile) {
        this.platform = platform;
        this.config = config;
        this.sink = sink;
        this.configFile = configFile;
    }

    /** @param reply sends bytes back to the proxy over the connection the message came in on */
    public void receive(byte[] data, long now, Consumer<byte[]> reply) {
        PluginConfig settings = config.get();
        if (!ProxySecret.usable(settings.proxySecret())) {
            return;
        }
        if (ProxyVoteMessage.isSync(data)) {
            NetworkSync sync = ProxySyncMessage.decode(data, settings.proxySecret(), now);
            if (sync != null && VoteInput.validPlayer(sync.player())) {
                sink.get().applySync(sync);
            }
            return;
        }
        ProxyVoteMessage.Checked checked = ProxyVoteMessage.check(data, settings.proxySecret(), now);
        if (checked.rejected() == ProxyVoteMessage.Rejected.OLD_VERSION) {
            if (outdated.due(now)) {
                platform.warn("The proxy sent a vote in the format of VoteBridge 1.1 or older, so it was not"
                        + " accepted. The proxy keeps it and sends it again later. Update the proxy jar to"
                        + " the same version as this server; both sides have to run the same version.");
            }
            return;
        }
        if (checked.rejected() == ProxyVoteMessage.Rejected.SIGNATURE) {
            if (mismatch.due(now)) {
                platform.warn(ProxySecret.mismatchWarning(configFile));
            }
            return;
        }
        if (checked.rejected() == ProxyVoteMessage.Rejected.EXPIRED) {
            if (stale.due(now)) {
                platform.warn("A vote forwarded by the proxy was more than a minute old when it arrived,"
                        + " so it was not accepted. The proxy keeps it and sends it again on the next"
                        + " join. If this repeats, the clocks of the proxy and this server differ:"
                        + " set both to sync their time.");
            }
            return;
        }
        ProxyVoteMessage message = checked.message();
        if (message == null) {
            return;
        }
        // Repeats are acked too, so the proxy stops resending. A resend after a lost ack has the
        // same nonce but usually arrives much later; the sink recognises that one by its id.
        if (!remember(message)) {
            PlayerVotes counts = sink.get().votes(message.player());
            reply.accept(message.acknowledgement(settings.proxySecret(), counts.total(), counts.month()));
            return;
        }
        if (!greeted) {
            greeted = true;
            platform.info("The first vote forwarded by a proxy arrived and was accepted ("
                    + message.player() + " on " + message.site() + "), so this server and the proxy"
                    + " share the same proxy.secret.");
        }
        Debug.vote(platform, settings.debug(), "the proxy", message.player(), message.site());
        PlayerVotes after;
        try {
            after = sink.get().acceptForwarded(message.player(), message.site(),
                    Instant.ofEpochMilli(message.castAt()), message.count(), message.nonce());
        } catch (RuntimeException error) {
            // Without an ack the proxy keeps the vote and sends it again on the next join.
            forget(message);
            platform.warn("Could not handle the vote for " + message.player() + " that the proxy forwarded."
                    + " It was not confirmed, so the proxy sends it again on the next join.", error);
            return;
        }
        reply.accept(message.acknowledgement(settings.proxySecret(), after.total(), after.month()));
    }

    private synchronized void forget(ProxyVoteMessage message) {
        seen.remove(message.player() + '\u0000' + message.nonce());
    }

    private synchronized boolean remember(ProxyVoteMessage message) {
        String id = message.player() + '\u0000' + message.nonce();
        if (!seen.add(id)) {
            return false;
        }
        if (seen.size() > REPLAY_MEMORY) {
            Iterator<String> oldest = seen.iterator();
            oldest.next();
            oldest.remove();
        }
        return true;
    }
}
