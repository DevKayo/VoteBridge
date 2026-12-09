package dev.devkayo.votebridge.proxy.bungee;

import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.chat.TextComponent;

final class BungeeChat {

    private BungeeChat() {
    }

    static void send(CommandSender sender, String legacy) {
        if (!legacy.isEmpty()) {
            sender.sendMessage(TextComponent.fromLegacyText(legacy));
        }
    }
}
