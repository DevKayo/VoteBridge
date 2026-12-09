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
    private static final long SWEEP_SECONDS = 5L;

    private final Platform platform;
    private final Path folder;
    private final String version;
    private final ForwardSender sender;
    private final boolean nuVotifierUsable;

    private VotifierIntake votifier;
    private VoteStore store;
    private VoteService rewardService;
    private VoteSink sink;
    private volatile PluginConfig config = PluginConfig.defaults();
    private Platform.Cancellable poller;
    private Platform.Cancellable flusher;
    private Platform.Cancellable sweeper;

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
        cancel(sweeper);
        poller = null;
        flusher = null;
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
        if (sink instanceof ForwardingSink forwarding) {
            forwarding.returnPending();
        }
        sink = buildSink();
        votifier.restart(config.votifier(), nuVotifierUsable, config.debug(), this::sink);
        cancel(poller);
        poller = null;
        startPoller();
        startSiteIntro();
        logSummary();
        return true;
    }

    public PluginConfig config() {
        return config;
    }

    public VoteSink sink() {
        return sink;
    }

    public void acknowledge(byte[] data) {
        if (sink instanceof ForwardingSink forwarding) {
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

    public boolean nuVotifierActive() {
        return votifier.activeMode() == VotifierMode.NUVOTIFIER;
    }

    public int queued(String player) {
        return store == null ? 0 : store.queueSize(player);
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
                return new ForwardingSink(platform, store, () -> config, sender);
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
            platform.warn("config.yml is not valid YAML", error);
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
            platform.warn("votes.yml could not be written", error);
        }
    }

    private static void cancel(Platform.Cancellable task) {
        if (task != null) {
            task.cancel();
        }
    }
}
