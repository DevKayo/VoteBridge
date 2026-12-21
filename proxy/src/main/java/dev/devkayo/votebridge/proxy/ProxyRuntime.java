package dev.devkayo.votebridge.proxy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.Startup;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.VoteSink;
import dev.devkayo.votebridge.common.config.ConfigException;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.ExecuteMode;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.SiteSettings;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.proxy.ForwardSender;
import dev.devkayo.votebridge.common.proxy.ForwardingSink;
import dev.devkayo.votebridge.common.proxy.ProxySecret;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.site.SiteClient;
import dev.devkayo.votebridge.common.site.SiteIntro;
import dev.devkayo.votebridge.common.site.VotePoller;
import dev.devkayo.votebridge.common.store.VoteStore;
import dev.devkayo.votebridge.common.votifier.VotifierIntake;

/**
 * Config, storage, vote intake and polling for both proxy platforms. Velocity
 * and BungeeCord only supply a {@link Platform} and a {@link ForwardSender}.
 */
public final class ProxyRuntime {

    private static final String CONFIG_FILE = "config.yml";
    private static final long FLUSH_SECONDS = 30L;
    /** How soon a vote, a queue change or a mark against double rewards reaches the disk. */
    private static final long SAVE_SECONDS = 1L;
    private static final long SWEEP_SECONDS = 5L;
    /** The menu shows at most ten top voters. */
    private static final int SYNC_TOP = 10;

    private final Platform platform;
    private final Path folder;
    private final String version;
    private final ForwardSender sender;
    private final boolean nuVotifierUsable;

    private volatile VotifierIntake votifier;
    private volatile VoteStore store;
    private VoteService rewardService;
    /** Kept across reloads, so acks for votes sent before a reload still find their vote. */
    private volatile ForwardingSink forwarder;
    private volatile VoteSink sink;
    private volatile PluginConfig config = PluginConfig.defaults();
    private Platform.Cancellable poller;
    private Platform.Cancellable flusher;
    private Platform.Cancellable saver;
    private Platform.Cancellable sweeper;
    private volatile boolean saveFailed;
    private Runnable modeListener = () -> {
    };

    public ProxyRuntime(Platform platform, Path folder, String version, ForwardSender sender,
            boolean nuVotifierUsable) {
        this.platform = platform;
        this.folder = folder;
        this.version = version;
        this.sender = sender;
        this.nuVotifierUsable = nuVotifierUsable;
    }

    public void start() {
        PluginConfig loaded = read();
        if (loaded != null) {
            config = loaded;
        } else {
            config = PluginConfig.fallback();
            platform.warn("config.yml could not be read, so no votes are taken in until it is fixed."
                    + " Fix the line named above and run /vb reload.");
        }

        store = new VoteStore(folder.resolve("votes.yml"), Clock.systemUTC());
        try {
            store.load();
        } catch (IOException error) {
            platform.warn(error.getMessage());
        }

        sink = buildSink();
        votifier = new VotifierIntake(platform, folder);
        votifier.start(config.votifier(), nuVotifierUsable, config.debug(), this::sink);
        flusher = platform.repeatAsync(this::flush, FLUSH_SECONDS, FLUSH_SECONDS);
        saver = platform.repeatAsync(this::flushUrgent, SAVE_SECONDS, SAVE_SECONDS);
        sweeper = platform.repeatAsync(this::sweep, SWEEP_SECONDS, SWEEP_SECONDS);
        startPoller();
        startSiteIntro();
        logSummary();
    }

    public void stop() {
        if (votifier == null) {
            return;
        }
        votifier.stop();
        cancel(poller);
        cancel(flusher);
        cancel(saver);
        cancel(sweeper);
        poller = null;
        flusher = null;
        saver = null;
        sweeper = null;
        if (sink instanceof ForwardingSink forwarding) {
            forwarding.returnPending();
        }
        flush();
    }

    /** Returns false if the config could not be read; the reason is logged. */
    public boolean reload() {
        PluginConfig loaded = read();
        if (loaded == null) {
            return false;
        }
        config = loaded;
        VoteSink previous = sink;
        sink = buildSink();
        if (previous instanceof ForwardingSink forwarding && previous != sink) {
            forwarding.returnPending();
        }
        votifier.restart(config.votifier(), nuVotifierUsable, config.debug(), this::sink);
        cancel(poller);
        poller = null;
        startPoller();
        startSiteIntro();
        logSummary();
        modeListener.run();
        return true;
    }

    /** Runs after every reload, when the answer of {@link #ownsVoteCommand()} may have changed. */
    public void onModeChange(Runnable listener) {
        this.modeListener = listener;
    }

    /**
     * Whether {@code /vote} belongs on the proxy. While votes are forwarded the
     * backends hand out the rewards and show the vote menu, so the proxy leaves
     * the command alone and it reaches the backend the player is on.
     */
    public boolean ownsVoteCommand() {
        return !(sink instanceof ForwardingSink);
    }

    public PluginConfig config() {
        return config;
    }

    public VoteSink sink() {
        return sink;
    }

    public void acknowledge(byte[] data) {
        ForwardingSink forwarding = forwarder;
        if (forwarding != null) {
            forwarding.acknowledge(data);
        }
    }

    /**
     * Empty while forwarding: the proxy only knows the votes were sent, and the
     * backend thanks the player for each one it actually rewards.
     */
    public String claimedMessage(int count) {
        if (count <= 0 || sink instanceof ForwardingSink) {
            return "";
        }
        return message("claimed", Map.of("count", String.valueOf(count)));
    }

    private void sweep() {
        if (sink instanceof ForwardingSink forwarding) {
            forwarding.sweep();
        }
    }

    public Map<String, String> votifierStatus() {
        return votifier.statusFields();
    }

    /** With an unreadable config its votes are queued: NuVotifier has already confirmed them to the site. */
    public boolean nuVotifierActive() {
        return votifier.activeMode() == VotifierMode.NUVOTIFIER || nuVotifierUsable && config.isFallback();
    }

    public int queued(String player) {
        return store == null ? 0 : store.queueSize(player);
    }

    /**
     * Called once the player's connection to a backend exists: sends the
     * proxy's vote numbers there, then the votes that waited on the proxy.
     * Returns the message for the player, empty if there is none.
     */
    public String joinedBackend(String player) {
        if (!(sink instanceof ForwardingSink forwarding)) {
            return queued(player) == 0 ? "" : claimedMessage(sink.claim(player));
        }
        forwarding.sync(player, SYNC_TOP);
        if (queued(player) > 0) {
            forwarding.claim(player);
        }
        return "";
    }

    /** The lines of {@code /vb} and {@code /vb help}. */
    public List<String> helpLines() {
        List<String> lines = new java.util.ArrayList<>();
        lines.add(message("help-header"));
        String[][] commands = {
            {"/vb status", "How votes arrive and what is set up"},
            {"/vb reload", "Reload config.yml"},
            {"/vb test <player> [site]", "Send a test vote"},
            {"/vb votifier", "The details for your vote sites"},
            {"/vb proxysecret", "The secret for your backends (console only)"},
        };
        for (String[] command : commands) {
            lines.add(message("help-entry", Map.of("command", command[0], "description", command[1])));
        }
        return lines;
    }

    /** The lines of {@code /vb status}: everything an owner needs to see that the setup is complete. */
    public List<String> statusLines() {
        List<String> lines = new java.util.ArrayList<>();
        lines.add(message("status-header"));
        Map<String, String> votifier = votifierStatus();
        String listening = votifier.getOrDefault("votifier-label-listening", "");
        boolean bound = !listening.isEmpty() && !listening.startsWith("no");
        status(lines, "Votifier mode", votifier.getOrDefault("votifier-label-mode", "?"));
        status(lines, "Votes arrive on", bound ? "&#ABFF64" + listening : "&#FF0072not listening &7(see /vb votifier)");
        status(lines, "Rewards", ownsVoteCommand() ? "handed out by this proxy" : "handed out by the backend servers");
        status(lines, "Proxy secret", config.proxySecret().isEmpty() ? "&#FF0072missing" : "&#ABFF64set");
        String waiting = store.queuedTotal() + " for the player's next join";
        if (sink instanceof ForwardingSink forwarding) {
            waiting += ", " + forwarding.unconfirmed() + " sent and not confirmed yet";
        }
        status(lines, "Votes waiting", waiting);
        status(lines, "Vote links", voteLinks().isEmpty() ? "&#FF0072none yet" : String.valueOf(voteLinks().size()));
        status(lines, "MinecraftVote.net", config.site().usable() ? "&#ABFF64connected" : "&7not connected (optional)");
        return lines;
    }

    private void status(List<String> lines, String label, String value) {
        lines.add(message("status-entry", Map.of("label", label, "value", value)));
    }

    public String message(String key, Map<String, String> values) {
        return config.messages().render(key, values);
    }

    public String message(String key) {
        return message(key, Map.of());
    }

    public List<String> voteLinks() {
        return config.shownVoteLinks();
    }

    // Without a usable secret, forwarded votes could be forged by any client, so
    // execute: SERVER falls back to rewarding on the proxy.
    private VoteSink buildSink() {
        if (config.execute() == ExecuteMode.SERVER) {
            String warning = ProxySecret.forwardingWarning(config.proxySecret(), configFile());
            if (warning == null) {
                if (forwarder == null) {
                    forwarder = new ForwardingSink(platform, store, () -> config, sender);
                }
                return forwarder;
            }
            platform.warn(warning);
        }
        if (rewardService == null) {
            rewardService = new VoteService(platform, store, new RewardEngine(new PlatformDispatcher(platform)), config);
        } else {
            rewardService.config(config);
        }
        return rewardService;
    }

    private void startPoller() {
        if (!config.site().usable()) {
            return;
        }
        int seconds = config.site().pollSeconds();
        SiteClient client = new SiteClient(config.site(), version);
        VotePoller task = new VotePoller(
                platform, store, sink, client, config.site().host(), config.debug());
        poller = platform.repeatAsync(task, seconds, seconds);
    }

    private void startSiteIntro() {
        SiteSettings site = config.site();
        if (!site.usable()) {
            return;
        }
        platform.async(new SiteIntro(platform, new SiteClient(site, version)::info, site, configFile(),
                link -> config = config.withVoteLink(link)));
    }

    private void logSummary() {
        String role = Startup.proxyRole(
                config.execute(), ProxyVoteMessage.CHANNEL, config.proxySecret());
        for (String line : Startup.lines(version, config, votifier.summaryLine(), role)) {
            platform.info(line);
        }
    }

    private PluginConfig read() {
        try (InputStream defaults = ProxyRuntime.class.getResourceAsStream("/" + CONFIG_FILE)) {
            PluginConfig loaded = ConfigLoader.loadOrCreate(configFile(), defaults);
            return ProxySecret.fill(platform, configFile(), loaded);
        } catch (ConfigException invalid) {
            platform.warn("config.yml: " + invalid.getMessage());
            return null;
        } catch (IOException | RuntimeException error) {
            platform.warn("config.yml is not valid YAML, so it was not loaded. The error below names the line;"
                    + " fix it and run /vb reload.", error);
            return null;
        }
    }

    private Path configFile() {
        return folder.resolve(CONFIG_FILE);
    }

    private void flush() {
        try {
            store.flush();
        } catch (IOException error) {
            platform.warn("votes.yml could not be saved. Votes stay in memory and saving is tried again in "
                    + FLUSH_SECONDS + " seconds.", error);
        }
    }

    // Runs every second, so a failure is reported once until a save works again.
    private void flushUrgent() {
        try {
            store.flushUrgent();
            saveFailed = false;
        } catch (IOException error) {
            if (!saveFailed) {
                saveFailed = true;
                platform.warn("votes.yml could not be saved. Votes stay in memory and saving is tried again"
                        + " with the next change and every " + FLUSH_SECONDS + " seconds.", error);
            }
        }
    }

    private static void cancel(Platform.Cancellable task) {
        if (task != null) {
            task.cancel();
        }
    }
}
