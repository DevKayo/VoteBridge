package dev.devkayo.votebridge.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.Map;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.Startup;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.ConfigException;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.SiteSettings;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.proxy.ProxySecret;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.proxy.ProxyVoteReceiver;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.site.SiteClient;
import dev.devkayo.votebridge.common.site.SiteIntro;
import dev.devkayo.votebridge.common.site.VotePoller;
import dev.devkayo.votebridge.common.store.VoteStore;
import dev.devkayo.votebridge.common.votifier.VotifierIntake;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Vote rewards on Bukkit, Spigot and Paper. */
public final class VoteBridgePlugin extends JavaPlugin {

    private static final String CONFIG_FILE = "config.yml";
    private static final long FLUSH_SECONDS = 30L;
    /** How soon a vote, a queue change or a mark against double rewards reaches the disk. */
    private static final long SAVE_SECONDS = 1L;

    private BukkitPlatform platform;
    private VoteStore store;
    private VoteService service;
    private VoteMenus menus;
    private AdminGui adminGui;
    private MenuListener menuListener;
    private VotifierIntake votifier;
    private boolean nuVotifierUsable;
    private Platform.Cancellable poller;
    private Platform.Cancellable flusher;
    private Platform.Cancellable saver;
    private volatile boolean saveFailed;
    private Platform.Cancellable reminders;

    @Override
    public void onEnable() {
        platform = new BukkitPlatform(this, Scheduling.detect(this));
        PluginConfig config = readConfig();
        if (config == null) {
            getLogger().severe("config.yml could not be read, so no votes are taken in until it is fixed."
                    + " Fix the line named above and run /vb reload.");
            config = PluginConfig.fallback();
        }

        store = new VoteStore(dataPath().resolve("votes.yml"), Clock.systemUTC());
        try {
            store.load();
        } catch (IOException error) {
            platform.warn(error.getMessage());
        }

        service = new VoteService(platform, store, new RewardEngine(new PlatformDispatcher(platform)), config);

        nuVotifierUsable = getServer().getPluginManager().getPlugin("Votifier") != null;
        votifier = new VotifierIntake(platform, dataPath());
        votifier.start(config.votifier(), nuVotifierUsable, config.debug(), () -> service);

        menus = new VoteMenus(this, platform);
        menus.load();
        adminGui = new AdminGui(this, platform.scheduling());

        menuListener = new MenuListener(menus, adminGui);

        registerListeners();
        registerCommands();
        registerPlaceholders();

        flusher = platform.repeatAsync(this::flush, FLUSH_SECONDS, FLUSH_SECONDS);
        saver = platform.repeatAsync(this::flushUrgent, SAVE_SECONDS, SAVE_SECONDS);
        startPoller();
        startSiteIntro();
        logSummary();
    }

    @Override
    public void onDisable() {
        if (votifier == null) {
            return;
        }
        service.holdRewards();
        votifier.stop();
        cancel(poller);
        cancel(flusher);
        cancel(saver);
        cancel(reminders);
        poller = null;
        flusher = null;
        saver = null;
        reminders = null;
        flush();
        // Folia has no /reload, and there a window may only be closed from the player's own region.
        if (menuListener != null && !Scheduling.isFolia()) {
            menuListener.closeAll();
        }
    }

    VoteService service() {
        return service;
    }

    AdminGui adminGui() {
        return adminGui;
    }

    Path configPath() {
        return configFile();
    }

    Map<String, String> votifierStatus() {
        return votifier.statusFields();
    }

    VotifierMode votifierMode() {
        return votifier.activeMode();
    }

    boolean nuVotifierActive() {
        return votifier.activeMode() == VotifierMode.NUVOTIFIER;
    }

    /** Returns false if menu.yml could not be read; the reason is logged. */
    boolean reloadMenu() {
        return menus.load();
    }

    /** Returns false if the config could not be read; the reason is logged. */
    boolean reload() {
        PluginConfig config = readConfig();
        if (config == null) {
            return false;
        }
        boolean repaired = service.config().isFallback();
        service.config(config);
        votifier.restart(config.votifier(), nuVotifierUsable, config.debug(), () -> service);
        cancel(poller);
        poller = null;
        startPoller();
        startSiteIntro();
        logSummary();
        if (repaired) {
            payQueued();
        }
        return true;
    }

    // Votes of players who are online were queued too while config.yml could not be read.
    private void payQueued() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (store.queueSize(player.getName()) > 0) {
                platform.scheduling().forPlayer(player, () -> VoteCommand.claim(service, player), 0L);
            }
        }
    }

    private PluginConfig readConfig() {
        try (InputStream defaults = getResource(CONFIG_FILE)) {
            PluginConfig config = ConfigLoader.loadOrCreate(configFile(), defaults);
            return ProxySecret.fill(platform, configFile(), config);
        } catch (ConfigException invalid) {
            platform.warn("config.yml: " + invalid.getMessage());
            return null;
        } catch (IOException | RuntimeException error) {
            platform.warn("config.yml is not valid YAML, so it was not loaded. The error below names the line;"
                    + " fix it and run /vb reload.", error);
            return null;
        }
    }

    private void registerListeners() {
        getServer().getPluginManager().registerEvents(new JoinListener(platform.scheduling(), service), this);
        getServer().getPluginManager().registerEvents(menuListener, this);
        getServer().getPluginManager().registerEvents(new AdminChatListener(adminGui, platform.scheduling()), this);
        VoteReminder reminder = new VoteReminder(platform.scheduling(), service);
        getServer().getPluginManager().registerEvents(reminder, this);
        reminders = reminder.start();
        if (nuVotifierUsable) {
            getServer().getPluginManager().registerEvents(new VotifierListener(this, service), this);
        }
        ProxyVoteReceiver receiver = new ProxyVoteReceiver(
                platform, service::config, () -> service, configFile());
        Bukkit.getMessenger().registerOutgoingPluginChannel(this, ProxyVoteMessage.CHANNEL);
        Bukkit.getMessenger().registerIncomingPluginChannel(this, ProxyVoteMessage.CHANNEL,
                new ProxyVoteListener(receiver, (player, ack) -> afterSave(() -> {
                    // The proxy takes an ack from any connection to this server. Without one it
                    // sends the vote again, possibly to the server the voter moved on to.
                    Player via = player != null && player.isOnline() ? player
                            : Bukkit.getOnlinePlayers().stream().findFirst().orElse(null);
                    if (via != null) {
                        via.sendPluginMessage(this, ProxyVoteMessage.CHANNEL, ack);
                    }
                })));
    }

    // The proxy forgets a vote once it is confirmed, so it has to be on the disk here first. A failed
    // save is confirmed all the same: the vote is in memory and a resend would not help.
    private void afterSave(Runnable confirm) {
        platform.async(() -> {
            try {
                store.flush();
            } catch (IOException reported) {
                // the regular save logs it and tries again
            }
            if (isEnabled()) {
                platform.sync(confirm);
            }
        });
    }

    private void registerCommands() {
        register("vote", new VoteCommand(service, menus));
        register("votebridge", new AdminCommand(this));
    }

    private <T extends CommandExecutor & TabCompleter> void register(String name, T handler) {
        PluginCommand command = getCommand(name);
        if (command == null) {
            return;
        }
        command.setExecutor(handler);
        command.setTabCompleter(handler);
    }

    private void registerPlaceholders() {
        if (getServer().getPluginManager().getPlugin("PlaceholderAPI") == null) {
            return;
        }
        try {
            new VotePlaceholders(service, version()).register();
        } catch (RuntimeException | LinkageError error) {
            getLogger().warning("PlaceholderAPI is installed, but the %votebridge_...% placeholders could not"
                    + " be registered. Votes and rewards are not affected. Reason: "
                    + error.getMessage());
        }
    }

    private void startPoller() {
        PluginConfig config = service.config();
        if (!config.site().usable()) {
            return;
        }
        int seconds = config.site().pollSeconds();
        SiteClient client = new SiteClient(config.site(), version());
        VotePoller task = new VotePoller(
                platform, store, service, client, config.site().host(), config.debug());
        poller = platform.repeatAsync(task, seconds, seconds);
    }

    private void startSiteIntro() {
        SiteSettings site = service.config().site();
        if (!site.usable()) {
            return;
        }
        platform.async(new SiteIntro(platform, new SiteClient(site, version())::info, site, configFile(),
                link -> service.config(service.config().withVoteLink(link))));
    }

    private void logSummary() {
        PluginConfig config = service.config();
        String role = Startup.serverRole(ProxyVoteMessage.CHANNEL, config.proxySecret());
        for (String line : Startup.lines(version(), config, votifier.summaryLine(), role)) {
            platform.info(line);
        }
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

    private String version() {
        return getDescription().getVersion();
    }

    private Path configFile() {
        return dataPath().resolve(CONFIG_FILE);
    }

    private Path dataPath() {
        return getDataFolder().toPath();
    }

    private static void cancel(Platform.Cancellable task) {
        if (task != null) {
            task.cancel();
        }
    }
}
