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
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.PluginConfig;

/**
 * Backend side of vote forwarding. Invalid and replayed messages are dropped
 * silently, since any client can send on the channel.
 */
public final class ProxyVoteReceiver {

    private static final int REPLAY_MEMORY = 256;
    private static final long MISMATCH_MILLIS = 600_000L;

    private final Platform platform;
    private final Supplier<PluginConfig> config;
    private final Supplier<VoteSink> sink;
    private final Path configFile;
    private final OncePer mismatch = new OncePer(MISMATCH_MILLIS);
    private final OncePer stale = new OncePer(MISMATCH_MILLIS);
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
        ProxyVoteMessage.Checked checked = ProxyVoteMessage.check(data, settings.proxySecret(), now);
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
        // Repeats are acked too, so the proxy stops resending.
        reply.accept(message.acknowledgement(settings.proxySecret()));
        if (!remember(message)) {
            return;
        }
        if (!greeted) {
            greeted = true;
            platform.info("The first vote forwarded by a proxy arrived and was accepted ("
                    + message.player() + " on " + message.site() + "), so this server and the proxy"
                    + " share the same proxy.secret.");
        }
        Debug.vote(platform, settings.debug(), "the proxy", message.player(), message.site());
        sink.get().accept(message.player(), message.site(), false,
                Instant.ofEpochMilli(message.castAt()));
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
