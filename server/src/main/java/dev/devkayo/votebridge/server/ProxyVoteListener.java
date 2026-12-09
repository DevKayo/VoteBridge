package dev.devkayo.votebridge.server;

import java.util.function.BiConsumer;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.proxy.ProxyVoteReceiver;
import org.bukkit.entity.Player;
import org.bukkit.plugin.messaging.PluginMessageListener;

/**
 * Receives votes forwarded by the proxy. The ack goes back through the player's
 * connection, the only path from a backend to the proxy.
 */
final class ProxyVoteListener implements PluginMessageListener {

    private final ProxyVoteReceiver receiver;
    private final BiConsumer<Player, byte[]> reply;

    ProxyVoteListener(ProxyVoteReceiver receiver, BiConsumer<Player, byte[]> reply) {
        this.receiver = receiver;
        this.reply = reply;
    }

    @Override
    public void onPluginMessageReceived(String channel, Player player, byte[] data) {
        if (ProxyVoteMessage.CHANNEL.equals(channel)) {
            receiver.receive(data, System.currentTimeMillis(), ack -> reply.accept(player, ack));
        }
    }
}
