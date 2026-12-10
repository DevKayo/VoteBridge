package dev.devkayo.votebridge.proxy.velocity;

import com.velocitypowered.api.command.CommandMeta;
import com.velocitypowered.api.command.CommandSource;
import com.velocitypowered.api.command.SimpleCommand;
import com.velocitypowered.api.permission.Tristate;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import dev.devkayo.votebridge.proxy.ProxyRuntime;

/** {@code /vb} on Velocity, and {@code /vote} while the proxy hands out the rewards itself. */
final class VelocityCommands {

    private static final String VOTE = "vote";
    private static final String USE = "votebridge.use";
    private static final String ADMIN = "votebridge.admin";

    // Matches no configured site, so a test vote gets the default reward.
    private static final String TEST_SITE = "test";

    // Loose so that prefixed Floodgate names such as .Steve pass.
    private static final Pattern USERNAME = Pattern.compile("\\S{1,32}");

    private static final List<String> ACTIONS = List.of("help", "status", "reload", "test", "votifier", "proxysecret");

    private final Object plugin;
    private final ProxyServer server;
    private final ProxyRuntime runtime;
    private CommandMeta voteMeta;

    VelocityCommands(Object plugin, ProxyServer server, ProxyRuntime runtime) {
        this.plugin = plugin;
        this.server = server;
        this.runtime = runtime;
    }

    void register() {
        server.getCommandManager().register(
                server.getCommandManager().metaBuilder("votebridge").aliases("vb").plugin(plugin).build(), new AdminCommand());
        updateVoteCommand();
        runtime.onModeChange(this::updateVoteCommand);
    }

    // A registered proxy command never reaches the backend, so /vote is only taken here while the
    // proxy runs the rewards itself; otherwise the backend's vote menu would never open.
    private synchronized void updateVoteCommand() {
        if (runtime.ownsVoteCommand() && voteMeta == null) {
            voteMeta = server.getCommandManager().metaBuilder(VOTE).plugin(plugin).build();
            server.getCommandManager().register(voteMeta, new VoteCommand());
        } else if (!runtime.ownsVoteCommand() && voteMeta != null) {
            server.getCommandManager().unregister(voteMeta);
            voteMeta = null;
        }
    }

    private void send(CommandSource source, String key, Map<String, String> values) {
        sendText(source, runtime.message(key, values));
    }

    private static void sendText(CommandSource source, String legacy) {
        if (!legacy.isEmpty()) {
            source.sendMessage(VelocityPlatform.LEGACY.deserialize(legacy));
        }
    }

    private void send(CommandSource source, String key) {
        send(source, key, Map.of());
    }

    private final class VoteCommand implements SimpleCommand {

        @Override
        public void execute(Invocation invocation) {
            CommandSource source = invocation.source();
            // Only an explicit deny counts: without a permission plugin every value is
            // undefined, and hasPermission would refuse every player.
            if (source.getPermissionValue(USE) == Tristate.FALSE) {
                send(source, "no-permission");
                return;
            }
            String[] args = invocation.arguments();
            if (args.length > 0 && "claim".equalsIgnoreCase(args[0])) {
                claim(source);
                return;
            }
            List<String> links = runtime.voteLinks();
            if (links.isEmpty()) {
                send(source, "links-empty");
                return;
            }
            send(source, "links-header");
            for (String link : links) {
                send(source, "links-entry", Map.of("link", link));
            }
        }

        private void claim(CommandSource source) {
            if (!(source instanceof Player player)) {
                send(source, "players-only");
                return;
            }
            int count = runtime.sink().claim(player.getUsername());
            if (count > 0) {
                sendText(source, runtime.claimedMessage(count));
            } else {
                send(source, "nothing-queued");
            }
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            return invocation.arguments().length <= 1 ? List.of("claim") : List.of();
        }
    }

    private final class AdminCommand implements SimpleCommand {

        @Override
        public void execute(Invocation invocation) {
            CommandSource source = invocation.source();
            if (!source.hasPermission(ADMIN)) {
                send(source, "no-permission");
                return;
            }
            String[] args = invocation.arguments();
            if (args.length == 0) {
                runtime.helpLines().forEach(line -> sendText(source, line));
                return;
            }
            switch (args[0].toLowerCase(Locale.ROOT)) {
                case "help" -> runtime.helpLines().forEach(line -> sendText(source, line));
                case "status" -> runtime.statusLines().forEach(line -> sendText(source, line));
                case "reload" -> reload(source);
                case "votifier" -> votifier(source);
                case "proxysecret" -> proxySecret(source);
                case "test" -> test(source, args);
                default -> send(source, "usage");
            }
        }

        private void reload(CommandSource source) {
            send(source, runtime.reload() ? "reloaded" : "reload-failed");
        }

        private void votifier(CommandSource source) {
            send(source, "votifier-header");
            runtime.votifierStatus().forEach((labelKey, value) -> send(source, "votifier-entry",
                    Map.of("label", runtime.message(labelKey), "value", value)));
        }

        // Console only, so the secret never ends up in chat logs.
        private void proxySecret(CommandSource source) {
            if (source instanceof Player) {
                send(source, "console-only");
                return;
            }
            String secret = runtime.config().proxySecret();
            if (secret.isEmpty()) {
                send(source, "proxysecret-missing");
                return;
            }
            send(source, "proxysecret-header");
            send(source, "proxysecret", Map.of("secret", secret));
            send(source, "proxysecret-hint");
        }

        private void test(CommandSource source, String[] args) {
            if (args.length < 2) {
                send(source, "usage");
                return;
            }
            if (!USERNAME.matcher(args[1]).matches()) {
                send(source, "player-not-found", Map.of("player", args[1]));
                return;
            }
            String site = args.length > 2 ? args[2] : TEST_SITE;
            runtime.sink().accept(args[1], site, false, Instant.now());
            send(source, "test-sent", Map.of("player", args[1], "site", site));
        }

        @Override
        public List<String> suggest(Invocation invocation) {
            return invocation.arguments().length <= 1 ? ACTIONS : List.of();
        }
    }
}
