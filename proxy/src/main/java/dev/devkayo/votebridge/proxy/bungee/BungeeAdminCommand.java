package dev.devkayo.votebridge.proxy.bungee;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import net.md_5.bungee.api.CommandSender;
import net.md_5.bungee.api.connection.ProxiedPlayer;
import net.md_5.bungee.api.plugin.Command;
import dev.devkayo.votebridge.proxy.ProxyRuntime;

/** {@code /vb reload}, {@code test}, {@code votifier} and {@code proxysecret}. */
final class BungeeAdminCommand extends Command {

    // Matches no configured site, so a test vote gets the default reward.
    private static final String TEST_SITE = "test";

    // Loose so that prefixed Floodgate names such as .Steve pass.
    private static final Pattern USERNAME = Pattern.compile("\\S{1,32}");

    private static final String ADMIN = "votebridge.admin";

    private final ProxyRuntime runtime;

    // No permission in super(): BungeeCord would reply with its own text instead of
    // messages.no-permission.
    BungeeAdminCommand(ProxyRuntime runtime) {
        super("votebridge", null, "vb");
        this.runtime = runtime;
    }

    @Override
    public void execute(CommandSender sender, String[] args) {
        if (!sender.hasPermission(ADMIN)) {
            send(sender, "no-permission");
            return;
        }
        if (args.length == 0) {
            runtime.helpLines().forEach(line -> BungeeChat.send(sender, line));
            return;
        }
        switch (args[0].toLowerCase(Locale.ROOT)) {
            case "help" -> runtime.helpLines().forEach(line -> BungeeChat.send(sender, line));
            case "status" -> runtime.statusLines().forEach(line -> BungeeChat.send(sender, line));
            case "reload" -> reload(sender);
            case "votifier" -> votifier(sender);
            case "proxysecret" -> proxySecret(sender);
            case "test" -> test(sender, args);
            default -> send(sender, "usage");
        }
    }

    private void reload(CommandSender sender) {
        send(sender, runtime.reload() ? "reloaded" : "reload-failed");
    }

    private void votifier(CommandSender sender) {
        send(sender, "votifier-header");
        runtime.votifierStatus().forEach((labelKey, value) -> send(sender, "votifier-entry",
                Map.of("label", runtime.message(labelKey), "value", value)));
    }

    // Console only, so the secret never ends up in chat logs.
    private void proxySecret(CommandSender sender) {
        if (sender instanceof ProxiedPlayer) {
            send(sender, "console-only");
            return;
        }
        String secret = runtime.config().proxySecret();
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
        runtime.sink().accept(args[1], site, false, Instant.now());
        send(sender, "test-sent", Map.of("player", args[1], "site", site));
    }

    private void send(CommandSender sender, String key) {
        send(sender, key, Map.of());
    }

    private void send(CommandSender sender, String key, Map<String, String> values) {
        BungeeChat.send(sender, runtime.message(key, values));
    }
}
