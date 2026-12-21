package dev.devkayo.votebridge.server;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.menu.MenuRenderer;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/**
 * {@code /vote} opens the menu for players (chat links for the console or with
 * the menu off), {@code /vote links} always prints the links and
 * {@code /vote claim} hands out waiting rewards.
 */
final class VoteCommand implements CommandExecutor, TabCompleter {

    private static final String USE = "votebridge.use";

    private final VoteService service;
    private final VoteMenus menus;

    VoteCommand(VoteService service, VoteMenus menus) {
        this.service = service;
        this.menus = menus;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission(USE)) {
            Chat.send(sender, service.message("no-permission"));
            return true;
        }
        String action = args.length > 0 ? args[0].toLowerCase(Locale.ROOT) : "";
        if (action.equals("claim")) {
            if (sender instanceof Player player) {
                claim(service, player);
            } else {
                Chat.send(sender, service.message("players-only"));
            }
        } else if (!action.equals("links") && sender instanceof Player player && menus.enabled()) {
            menus.open(player);
        } else {
            links(sender);
        }
        return true;
    }

    private void links(CommandSender sender) {
        List<String> links = service.voteLinks();
        if (links.isEmpty()) {
            Chat.send(sender, service.message("links-empty"));
            return;
        }
        Chat.send(sender, service.message("links-header"));
        for (String link : links) {
            Chat.sendLink(sender, service.message("links-entry", Map.of("link", link)),
                    MenuRenderer.normalizeLink(link), service.message("links-hover", Map.of("link", link)));
        }
    }

    static void claim(VoteService service, Player player) {
        int count = service.claim(player.getName());
        if (count > 0) {
            Chat.send(player, service.message("claimed", Map.of("count", String.valueOf(count))));
        } else {
            // Rewards stay queued while config.yml cannot be read.
            boolean waiting = service.store().queueSize(player.getName()) > 0;
            Chat.send(player, service.message(waiting ? "claim-later" : "nothing-queued"));
        }
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        return args.length == 1 ? List.of("claim", "links") : List.of();
    }
}
