package dev.devkayo.votebridge.server;

import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.VoteService;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** {@code /vote} shows the links, {@code /vote claim} hands out waiting rewards. */
final class VoteCommand implements CommandExecutor, TabCompleter {

    private static final String USE = "votebridge.use";

    private final VoteService service;

    VoteCommand(VoteService service) {
        this.service = service;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission(USE)) {
            Chat.send(sender, service.message("no-permission"));
            return true;
        }
        if (args.length > 0 && "claim".equalsIgnoreCase(args[0])) {
            claim(sender);
            return true;
        }
        links(sender);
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
            Chat.send(sender, service.message("links-entry", Map.of("link", link)));
        }
    }

    private void claim(CommandSender sender) {
        if (!(sender instanceof Player player)) {
            Chat.send(sender, service.message("console-only"));
            return;
        }
        int count = service.claim(player.getName());
        Chat.send(sender, count > 0
                ? service.message("claimed", Map.of("count", String.valueOf(count)))
                : service.message("nothing-queued"));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        return args.length == 1 ? List.of("claim") : List.of();
    }
}
