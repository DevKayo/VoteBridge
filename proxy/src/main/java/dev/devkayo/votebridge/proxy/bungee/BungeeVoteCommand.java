package dev.devkayo.votebridge.proxy.bungee;

import java.util.List;
import java.util.Map;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Command;
import dev.devkayo.votebridge.proxy.ProxyRuntime;

/** {@code /vote} and {@code /vote claim} on BungeeCord. */
final class BungeeVoteCommand extends Command {

    private final ProxyRuntime runtime;

    // No permission check: without a permission plugin BungeeCord grants none, and /vote would
    // be refused to every player.
    BungeeVoteCommand(ProxyRuntime runtime) {
        super("vote");
        this.runtime = runtime;
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (args.length > 0 && "claim".equalsIgnoreCase(args[0])) {
            claim(sender);
            return;
        }
        List<String> links = runtime.voteLinks();
        if (links.isEmpty()) {
            BungeeChat.send(sender, runtime.message("links-empty"));
            return;
        }
        BungeeChat.send(sender, runtime.message("links-header"));
        for (String link : links) {
            BungeeChat.send(sender, runtime.message("links-entry", Map.of("link", link)));
        }
    }

    private void claim(CommandSender sender) {
        if (!(sender instanceof ProxiedPlayer player)) {
            BungeeChat.send(sender, runtime.message("console-only"));
            return;
        }
        int count = runtime.sink().claim(player.getName());
        BungeeChat.send(sender, count > 0 ? runtime.claimedMessage(count) : runtime.message("nothing-queued"));
    }
}
