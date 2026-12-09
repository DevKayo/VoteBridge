package dev.devkayo.votebridge.proxy.velocity;

import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import java.time.Duration;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import dev.devkayo.votebridge.common.Platform;
import org.slf4j.Logger;

final class VelocityPlatform implements Platform {

    private final Object plugin;
    private final ProxyServer server;
    private final Logger logger;

    VelocityPlatform(Object plugin, ProxyServer server, Logger logger) {
        this.plugin = plugin;
        this.server = server;
        this.logger = logger;
    }

    // Velocity reports an unknown command only through the returned future, so failures are
    // logged here or they would go unnoticed.
    @Override
    public void runConsoleCommand(String command) {
        server.getCommandManager().executeImmediatelyAsync(server.getConsoleCommandSource(), command)
                .whenComplete((executed, error) -> {
                    if (error != null) {
                        logger.warn("A reward command failed and was skipped: " + command + ". Run it in the console"
                                + " to see why.", error);
                    } else if (!Boolean.TRUE.equals(executed)) {
                        logger.warn("Reward command did not run, the proxy does not know it: " + command
                                + ". With execute: PROXY only proxy commands work here.");
                    }
                });
    }

    @Override
    public void sendMessage(String player, String message) {
        if (message.isEmpty()) {
            return;
        }
        server.getPlayer(player).ifPresent(online -> online.sendMessage(component(message)));
    }

    @Override
    public void broadcast(String message) {
        if (message.isEmpty()) {
            return;
        }
        Component text = component(message);
        server.getConsoleCommandSource().sendMessage(text);
        for (Player online : server.getAllPlayers()) {
            online.sendMessage(text);
        }
    }

    @Override
    public void playSound(String player, String sound) {
        // A proxy has no world to play sounds in.
    }

    @Override
    public boolean isOnline(String player) {
        return server.getPlayer(player).isPresent();
    }

    @Override
    public boolean hasPermission(String player, String permission) {
        return server.getPlayer(player).map(online -> online.hasPermission(permission)).orElse(false);
    }

    @Override
    public void sync(Runnable task) {
        // Velocity has no main thread, so the caller's thread is as good as any.
        task.run();
    }

    @Override
    public void async(Runnable task) {
        server.getScheduler().buildTask(plugin, task).schedule();
    }

    @Override
    public Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        var handle = server.getScheduler().buildTask(plugin, task)
                .delay(Duration.ofSeconds(delaySeconds))
                .repeat(periodSeconds, TimeUnit.SECONDS)
                .schedule();
        return handle::cancel;
    }

    @Override
    public void info(String message) {
        logger.info(message);
    }

    @Override
    public void warn(String message, Throwable error) {
        logger.warn(message, error);
    }

    @Override
    public void warn(String message) {
        logger.warn(message);
    }

    /** Reads both {@code §a} codes and the {@code §x§R§R§G§G§B§B} hex form. */
    static final LegacyComponentSerializer LEGACY = LegacyComponentSerializer.builder()
            .character(LegacyComponentSerializer.SECTION_CHAR)
            .hexColors()
            .useUnusualXRepeatedCharacterHexFormat()
            .build();

    private static Component component(String legacy) {
        return LEGACY.deserialize(legacy);
    }
}
