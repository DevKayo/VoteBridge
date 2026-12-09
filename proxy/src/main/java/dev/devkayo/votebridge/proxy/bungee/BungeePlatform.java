package dev.devkayo.votebridge.proxy.bungee;

import java.util.concurrent.TimeUnit;
import java.util.logging.Level;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.api.scheduler.ScheduledTask;
import dev.devkayo.votebridge.common.Platform;

final class BungeePlatform implements Platform {

    private final Plugin plugin;

    BungeePlatform(Plugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void runConsoleCommand(String command) {
        boolean executed = ProxyServer.getInstance().getPluginManager()
                .dispatchCommand(ProxyServer.getInstance().getConsole(), command);
        if (!executed) {
            warn("Reward command did not run, the proxy does not know it: " + command
                    + ". With execute: PROXY only proxy commands work here.");
        }
    }

    @Override
    public void sendMessage(String player, String message) {
        ProxiedPlayer online = ProxyServer.getInstance().getPlayer(player);
        if (online != null && !message.isEmpty()) {
            online.sendMessage(components(message));
        }
    }

    @Override
    public void broadcast(String message) {
        if (message.isEmpty()) {
            return;
        }
        ProxyServer.getInstance().broadcast(components(message));
    }

    @Override
    public void playSound(String player, String sound) {
        // A proxy has no world to play sounds in.
    }

    @Override
    public boolean isOnline(String player) {
        return ProxyServer.getInstance().getPlayer(player) != null;
    }

    @Override
    public boolean hasPermission(String player, String permission) {
        ProxiedPlayer online = ProxyServer.getInstance().getPlayer(player);
        return online != null && online.hasPermission(permission);
    }

    @Override
    public void sync(Runnable task) {
        // BungeeCord has no main thread, so the caller's thread is as good as any.
        task.run();
    }

    @Override
    public void async(Runnable task) {
        ProxyServer.getInstance().getScheduler().runAsync(plugin, task);
    }

    @Override
    public Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        ScheduledTask handle = ProxyServer.getInstance().getScheduler()
                .schedule(plugin, task, delaySeconds, periodSeconds, TimeUnit.SECONDS);
        return handle::cancel;
    }

    @Override
    public void info(String message) {
        plugin.getLogger().info(message);
    }

    @Override
    public void warn(String message, Throwable error) {
        plugin.getLogger().log(Level.WARNING, message, error);
    }

    @Override
    public void warn(String message) {
        plugin.getLogger().warning(message);
    }

    private static BaseComponent[] components(String legacy) {
        return TextComponent.fromLegacyText(legacy);
    }
}
