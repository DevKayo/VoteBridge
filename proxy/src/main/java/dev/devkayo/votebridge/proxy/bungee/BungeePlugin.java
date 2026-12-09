package dev.devkayo.votebridge.proxy.bungee;

import java.util.concurrent.TimeUnit;
import net.md_5.bungee.api.ProxyServer;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.connection.Server;
import net.md_5.bungee.api.event.PluginMessageEvent;
import net.md_5.bungee.api.event.ServerConnectedEvent;
import net.md_5.bungee.api.plugin.Listener;
import net.md_5.bungee.api.plugin.Plugin;
import net.md_5.bungee.event.EventHandler;
import net.md_5.bungee.event.EventPriority;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.proxy.ProxyRuntime;

/** Entry point on BungeeCord and Waterfall. */
public final class BungeePlugin extends Plugin implements Listener {

    private static final long QUEUE_DELAY_MILLIS = 1500L;

    private BungeePlatform platform;
    private ProxyRuntime runtime;

    @Override
    public void onEnable() {
        platform = new BungeePlatform(this);
        boolean nuVotifier = getProxy().getPluginManager().getPlugin("NuVotifier") != null;
        runtime = new ProxyRuntime(platform, getDataFolder().toPath(), getDescription().getVersion(),
                this::forward, nuVotifier);
        runtime.start();

        ProxyServer.getInstance().registerChannel(ProxyVoteMessage.CHANNEL);
        getProxy().getPluginManager().registerListener(this, this);
        getProxy().getPluginManager().registerCommand(this, new BungeeVoteCommand(runtime));
        getProxy().getPluginManager().registerCommand(this, new BungeeAdminCommand(runtime));

        if (nuVotifier) {
            getProxy().getPluginManager().registerListener(this, new BungeeVotifierListener(runtime));
        }
    }

    @Override
    public void onDisable() {
        runtime.stop();
    }

    // Queued votes are sent here because the backend connection only exists from this event on.
    @EventHandler
    public void onServerConnected(ServerConnectedEvent event) {
        String name = event.getPlayer().getName();
        if (runtime.queued(name) == 0) {
            return;
        }
        getProxy().getScheduler().schedule(this, () -> {
            String message = runtime.claimedMessage(runtime.sink().claim(name));
            if (!message.isEmpty()) {
                platform.sendMessage(name, message);
            }
        }, QUEUE_DELAY_MILLIS, TimeUnit.MILLISECONDS);
    }

    // Everything on this channel is marked handled in both directions so clients cannot inject
    // votes, and acks are only read when they come from a backend.
    @EventHandler(priority = EventPriority.LOWEST)
    public void onPluginMessage(PluginMessageEvent event) {
        if (!ProxyVoteMessage.CHANNEL.equals(event.getTag())) {
            return;
        }
        event.setCancelled(true);
        if (event.getSender() instanceof Server) {
            runtime.acknowledge(event.getData());
        }
    }

    private boolean forward(String player, String channel, byte[] payload) {
        ProxiedPlayer online = getProxy().getPlayer(player);
        if (online == null) {
            return false;
        }
        Server backend = online.getServer();
        if (backend == null) {
            return false;
        }
        backend.sendData(channel, payload);
        return true;
    }
}
