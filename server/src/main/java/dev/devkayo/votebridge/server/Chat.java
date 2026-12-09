package dev.devkayo.votebridge.server;

import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;

final class Chat {

    private Chat() {
    }

    static void send(CommandSender sender, String message) {
        if (!message.isEmpty()) {
            sender.sendMessage(message);
        }
    }

    /**
     * Sends a line that opens {@code url} when clicked. Uses the BungeeCord chat
     * API, which Spigot, Paper and Folia all ship. Bedrock players cannot click,
     * so the address should be part of the visible text.
     */
    static void sendLink(CommandSender sender, String message, String url, String hover) {
        if (message.isEmpty()) {
            return;
        }
        if (!(sender instanceof Player player) || url.isEmpty()) {
            sender.sendMessage(message);
            return;
        }
        BaseComponent[] parts = TextComponent.fromLegacyText(message);
        ClickEvent click = new ClickEvent(ClickEvent.Action.OPEN_URL, url);
        HoverEvent tooltip = hover.isEmpty()
                ? null
                : new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text(TextComponent.fromLegacyText(hover)));
        for (BaseComponent part : parts) {
            part.setClickEvent(click);
            part.setHoverEvent(tooltip);
        }
        player.spigot().sendMessage(parts);
    }
}
