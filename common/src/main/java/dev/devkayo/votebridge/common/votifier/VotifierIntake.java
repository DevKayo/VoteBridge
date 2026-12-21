package dev.devkayo.votebridge.common.votifier;

import java.io.IOException;
import java.net.BindException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.Messages;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.config.VotifierSettings;

/** Chooses the Votifier mode and owns the RSA pair, the v2 token and the listener. */
public final class VotifierIntake {

    private static final String KEY_FOLDER = "rsa";
    private static final String CONFIG_FILE = "config.yml";
    private static final String NO_PORT = "no, this mode does not bind a port";

    private static final int PRIVILEGED_PORT = 1024;

    private final Platform platform;
    private final Path dataFolder;

    private volatile VotifierMode configured = VotifierMode.AUTO;
    private volatile VotifierMode active = VotifierMode.OFF;
    private volatile boolean tokenSet;
    private volatile boolean v1 = true;
    private volatile String listening = NO_PORT;
    private volatile String summary = "off.";
    private VotifierKeys keys;
    private VotifierServer server;
    /** What the running listener was started with; null while none runs. */
    private Listening running;
    /** Outlives restarts, so a reload does not let an old v1 block in again. */
    private final ReplayGuard replays = VotifierServer.replayGuard();

    private record Listening(String host, int port, String token, boolean debug, String publicKey) {
    }

    public VotifierIntake(Platform platform, Path dataFolder) {
        this.platform = platform;
        this.dataFolder = dataFolder;
    }

    /** @param nuVotifierUsable true when this platform can receive NuVotifier's vote event */
    public static VotifierMode resolve(VotifierMode mode, boolean nuVotifierUsable) {
        if (mode != VotifierMode.AUTO) {
            return mode;
        }
        return nuVotifierUsable ? VotifierMode.NUVOTIFIER : VotifierMode.SELF;
    }

    public VotifierMode activeMode() {
        return active;
    }

    public String summaryLine() {
        return summary;
    }

    /** Binds the port in {@code SELF} mode. A failed bind only logs a warning. */
    public void start(VotifierSettings settings, boolean nuVotifierUsable, boolean debug,
            Supplier<VoteSink> sink) {
        configured = settings.mode();
        active = resolve(settings.mode(), nuVotifierUsable);
        switch (active) {
            case OFF -> summary = "off, so only the site API delivers votes.";
            case NUVOTIFIER -> nuVotifier(nuVotifierUsable);
            default -> listen(settings, nuVotifierUsable, debug, sink, settings.v1() ? loadKeys() : null);
        }
    }

    /**
     * Applies changed settings. A listener whose address, token, keys and debug
     * switch stay the same keeps running, so a reload does not drop votes that
     * arrive in the meantime or log a new bind.
     */
    public void restart(VotifierSettings settings, boolean nuVotifierUsable, boolean debug,
            Supplier<VoteSink> sink) {
        VotifierMode next = resolve(settings.mode(), nuVotifierUsable);
        if (next == VotifierMode.SELF && server != null && running != null && settings.tokenSet()) {
            VotifierKeys fresh = settings.v1() ? loadKeys() : null;
            if (running.equals(listening(settings, debug, fresh))) {
                configured = settings.mode();
                return;
            }
            stop();
            configured = settings.mode();
            active = next;
            listen(settings, nuVotifierUsable, debug, sink, fresh);
            return;
        }
        stop();
        start(settings, nuVotifierUsable, debug, sink);
    }

    VotifierServer server() {
        return server;
    }

    public void stop() {
        listening = NO_PORT;
        running = null;
        if (server != null) {
            server.close();
            server = null;
        }
    }

    private static Listening listening(VotifierSettings settings, boolean debug, VotifierKeys keys) {
        return new Listening(settings.host(), settings.port(), settings.token(), debug,
                keys == null ? "" : Base64.getEncoder().encodeToString(keys.publicKey().getEncoded()));
    }

    /**
     * Values for {@code /vb votifier}, keyed by the message that holds the
     * label. Must not include the token or the private key.
     */
    public Map<String, String> statusFields() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("votifier-label-mode",
                active + (configured == active ? "" : " (config: " + configured + ")"));
        fields.put("votifier-label-listening", listening);
        fields.put("votifier-label-key",
                !v1 ? "Votifier 1 switched off (votifier.v1)"
                        : keys == null ? "none loaded" : keys.publicKeyFile().toString());
        fields.put("votifier-label-token", tokenSet ? "set in config.yml" : "not set");
        return fields;
    }

    /** {@link #statusFields()} with their default labels. */
    public List<String> status() {
        List<String> lines = new ArrayList<>();
        statusFields().forEach((key, value) ->
                lines.add(Messages.defaults().raw(key) + ": " + value));
        return lines;
    }

    private void nuVotifier(boolean usable) {
        if (usable) {
            summary = "NuVotifier, which owns the port; this plugin only takes its votes.";
            return;
        }
        summary = "not listening, because votifier.mode is NUVOTIFIER but no usable NuVotifier is"
                + " installed.";
        platform.warn("Votifier intake is set to NUVOTIFIER, but no usable NuVotifier was found, so"
                + " no votes will arrive over Votifier. Set votifier.mode to SELF to use the built"
                + " in listener, then run /vb reload.");
    }

    private void listen(VotifierSettings settings, boolean nuVotifierUsable, boolean debug,
            Supplier<VoteSink> sink, VotifierKeys loaded) {
        keys = loaded;
        v1 = settings.v1();
        VotifierSettings withToken = settings.withToken(token(settings));
        tokenSet = withToken.tokenSet();

        VotifierServer listener = VotifierServer.of(platform, withToken, keys, sink, debug, replays);
        try {
            listener.start();
        } catch (IOException failure) {
            bindFailed(settings, nuVotifierUsable, failure);
            return;
        }
        server = listener;
        running = listening(withToken, debug, keys);
        listening = listener.boundAddress();
        summary = "the built in listener on " + listener.boundAddress() + (settings.v1()
                ? ", public key for older vote sites in " + (keys == null ? "none" : keys.publicKeyFile()) + "."
                : ", Votifier 1 switched off (votifier.v1).");
    }

    private void bindFailed(VotifierSettings settings, boolean nuVotifierUsable, IOException failure) {
        String where = "port " + settings.port() + " on " + settings.host();
        String cause = cause(settings, failure);
        listening = "no, " + where + " could not be bound: " + cause;
        summary = "not listening, " + where + " could not be bound. See the warning above.";
        platform.warn("Votifier could not bind " + where + ": " + cause + " Votes from vote sites"
                + " will not arrive over Votifier, but the plugin keeps working: the site API still"
                + " recovers votes, and rewards, /vote and the offline queue are unaffected. Ways"
                + " out: remove the other vote plugin, "
                + (nuVotifierUsable ? "or set votifier.mode to NUVOTIFIER to take its votes instead, " : "")
                + "or set votifier.port to a free port and change the port"
                + " in the server settings of your vote site too. Then run /vb reload, no"
                + " restart needed.");
    }

    // Not based on the exception message, which the OS may localise.
    private static String cause(VotifierSettings settings, IOException failure) {
        InetSocketAddress address = new InetSocketAddress(settings.host(), settings.port());
        if (address.isUnresolved()) {
            return "votifier.host is not a name this machine can resolve; use 0.0.0.0 to listen on"
                    + " every address.";
        }
        if (!(failure instanceof BindException)) {
            return "the socket could not be opened (" + failure.getClass().getSimpleName() + ": "
                    + failure.getMessage() + ").";
        }
        if (!ownAddress(address.getAddress())) {
            return "votifier.host is not an address this machine has; use 0.0.0.0 to listen on"
                    + " every address.";
        }
        if (settings.port() < PRIVILEGED_PORT) {
            return "either something already listens there, or the system refused a port below "
                    + PRIVILEGED_PORT + ", which on Linux only root may bind.";
        }
        return "something already listens there, almost always NuVotifier or another vote plugin.";
    }

    private static boolean ownAddress(InetAddress address) {
        try {
            return address.isAnyLocalAddress() || address.isLoopbackAddress()
                    || NetworkInterface.getByInetAddress(address) != null;
        } catch (SocketException unknown) {
            return true;
        }
    }

    private VotifierKeys loadKeys() {
        try {
            return VotifierKeys.loadOrCreate(dataFolder.resolve(KEY_FOLDER));
        } catch (IOException | GeneralSecurityException | RuntimeException error) {
            platform.warn("The RSA pair in " + dataFolder.resolve(KEY_FOLDER) + " could not be read."
                    + " Older vote sites that use Votifier 1 cannot deliver until it is fixed or"
                    + " both files are deleted", error);
            return null;
        }
    }

    // If the write fails the token stays empty rather than one that is lost on restart.
    private String token(VotifierSettings settings) {
        if (settings.tokenSet()) {
            return settings.token();
        }
        Path file = dataFolder.resolve(CONFIG_FILE);
        try {
            String token = VotifierToken.ensure(file, "");
            platform.info("A votifier token was generated and written to " + file
                    + ". Copy the value of votifier.token from there into the server settings of"
                    + " your vote site.");
            return token;
        } catch (IOException error) {
            platform.warn("No votifier token is set and " + file + " could not be written, so votes"
                    + " signed with Votifier 2 are rejected. Put any random string into"
                    + " votifier.token", error);
            return "";
        }
    }
}
