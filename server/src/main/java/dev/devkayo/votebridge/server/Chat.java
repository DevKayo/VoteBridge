package dev.devkayo.votebridge.server;

import org.bukkit.command.CommandSender;

final class Chat {

    private Chat() {
    }

    static void send(CommandSender sender, String message) {
        if (!message.isEmpty()) {
            sender.sendMessage(message);
        }
    }
}
