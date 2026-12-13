package dev.devkayo.votebridge.proxy.velocity;

import com.google.inject.Inject;
import com.velocitypowered.api.event.PostOrder;
import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.PluginMessageEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.event.proxy.ProxyInitializeEvent;
import com.velocitypowered.api.event.proxy.ProxyShutdownEvent;
import com.velocitypowered.api.plugin.Plugin;
import com.velocitypowered.api.plugin.annotation.DataDirectory;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.messages.MinecraftChannelIdentifier;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.proxy.ForwardSender;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.proxy.ProxyRuntime;
import org.slf4j.Logger;

/** Entry point on Velocity. */
@Plugin(
        id = "votebridge",
        name = "VoteBridge",
        version = BuildVersion.VERSION,
        description = "Rewards players for voting on any server list.",
        url = "https://minecraftvote.net",
        authors = {"DevKayo"})
public final class VelocityPlugin {

    public static final String VERSION = BuildVersion.VERSION;

    private static final MinecraftChannelIdentifier CHANNEL =
            MinecraftChannelIdentifier.from(ProxyVoteMessage.CHANNEL);

    private final ProxyServer server;
    private final Logger logger;
    private final VelocityPlatform platform;
    private final ProxyRuntime runtime;

    @Inject
    public VelocityPlugin(ProxyServer server, Logger logger, @DataDirectory Path folder) {
        this.server = server;
        this.logger = logger;
        this.platform = new VelocityPlatform(this, server, logger);
        this.runtime = new ProxyRuntime(platform, folder, VERSION, new Forwarder(), false);
    }

    @Subscribe
    public void onInitialize(ProxyInitializeEvent event) {
        server.getChannelRegistrar().register(CHANNEL);
        runtime.start();
        new VelocityCommands(this, server, runtime).register();
        if (server.getPluginManager().isLoaded("nuvotifier")) {
            logger.warn("NuVotifier is installed on this proxy. On Velocity this plugin takes votes"
                    + " in itself and does not read NuVotifier's; remove NuVotifier, or give one of"
                    + " the two plugins a port of its own.");
        }
    }

    @Subscribe
    public void onShutdown(ProxyShutdownEvent event) {
        runtime.stop();
    }

    // The vote numbers and queued votes are sent here because the backend connection only exists
    // from this event on.
    @Subscribe
    public void onServerConnected(ServerPostConnectEvent event) {
        String name = event.getPlayer().getUsername();
        String message = runtime.joinedBackend(name);
        if (!message.isEmpty()) {
            platform.sendMessage(name, message);
        }
    }

    // Everything on this channel is marked handled in both directions so clients cannot inject
    // votes, and acks are only read when they come from a backend.
    @Subscribe(order = PostOrder.FIRST)
    public void onPluginMessage(PluginMessageEvent event) {
        if (!CHANNEL.getId().equals(event.getIdentifier().getId())) {
            return;
        }
        event.setResult(PluginMessageEvent.ForwardResult.handled());
        if (event.getSource() instanceof ServerConnection) {
            runtime.acknowledge(event.getData());
        }
    }

    private final class Forwarder implements ForwardSender {

        @Override
        public boolean send(String player, String channel, byte[] payload) {
            MinecraftChannelIdentifier identifier = MinecraftChannelIdentifier.from(channel);
            return server.getPlayer(player)
                    .flatMap(Player::getCurrentServer)
                    .map(connection -> connection.sendPluginMessage(identifier, payload))
                    .orElse(false);
        }

        @Override
        public boolean connected(String player) {
            return server.getPlayer(player).flatMap(Player::getCurrentServer).isPresent();
        }
    }
}
