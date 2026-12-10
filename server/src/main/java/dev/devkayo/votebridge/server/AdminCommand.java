package dev.devkayo.votebridge.server;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import dev.devkayo.votebridge.common.VoteService;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.entity.Player;
import org.jetbrains.annotations.NotNull;

/** {@code /vb} opens the admin window; {@code reload}, {@code test}, {@code votifier} and {@code proxysecret} stay as commands. */
final class AdminCommand implements CommandExecutor, TabCompleter {

    private static final String ADMIN = "votebridge.admin";
    private static final List<String> ACTIONS = List.of("admin", "reload", "test", "votifier", "proxysecret");

    // Matches no configured site, so a test vote gets the default reward.
    private static final String TEST_SITE = "test";

    // Loose so that prefixed Floodgate names such as .Steve pass.
    private static final Pattern USERNAME = Pattern.compile("\\S{1,32}");

    private final VoteBridgePlugin plugin;

    AdminCommand(VoteBridgePlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            send(sender, "no-permission");
            return true;
        }
        if (args.length == 0 || args[0].equalsIgnoreCase("admin") || args[0].equalsIgnoreCase("menu")) {
            if (sender instanceof Player player) {
                plugin.adminGui().open(player);
            } else {
                send(sender, "usage");
            }
            return true;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "reload" -> reload(sender);
            case "test" -> test(sender, args);
            case "votifier" -> votifier(sender);
            case "proxysecret" -> proxySecret(sender);
            default -> send(sender, "usage");
        }
        return true;
    }

    private void reload(CommandSender sender) {
        boolean config = plugin.reload();
        boolean menu = plugin.reloadMenu();
        if (!config) {
            send(sender, "reload-failed");
        } else {
            send(sender, menu ? "reloaded" : "menu-reload-failed");
        }
    }

    private void votifier(CommandSender sender) {
        send(sender, "votifier-header");
        plugin.votifierStatus().forEach((labelKey, value) -> send(sender, "votifier-entry",
                Map.of("label", plugin.service().message(labelKey), "value", value)));
    }

    // Console only, so the secret never ends up in chat logs.
    private void proxySecret(CommandSender sender) {
        if (sender instanceof Player) {
            send(sender, "console-only");
            return;
        }
        String secret = plugin.service().config().proxySecret();
        if (secret.isEmpty()) {
            send(sender, "proxysecret-missing");
            return;
        }
        send(sender, "proxysecret-header");
        send(sender, "proxysecret", Map.of("secret", secret));
        send(sender, "proxysecret-hint");
    }

    private void test(CommandSender sender, String[] args) {
        if (args.length < 2) {
            send(sender, "usage");
            return;
        }
        if (!USERNAME.matcher(args[1]).matches()) {
            send(sender, "player-not-found", Map.of("player", args[1]));
            return;
        }
        String site = args.length > 2 ? args[2] : TEST_SITE;
        plugin.service().accept(args[1], site, false, Instant.now());
        send(sender, "test-sent", Map.of("player", args[1], "site", site));
    }

    private void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    private void send(CommandSender sender, String key, Map<String, String> values) {
        VoteService service = plugin.service();
        Chat.send(sender, service.message(key, values));
    }

    @Override
    public List<String> onTabComplete(@NotNull CommandSender sender, @NotNull Command command,
            @NotNull String label, @NotNull String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            return List.of();
        }
        if (args.length == 1) {
            return ACTIONS;
        }
        if (args.length == 2 && "test".equalsIgnoreCase(args[0])) {
            List<String> names = new ArrayList<>();
            for (Player online : Bukkit.getOnlinePlayers()) {
                names.add(online.getName());
            }
            return names;
        }
        return List.of();
    }
}
