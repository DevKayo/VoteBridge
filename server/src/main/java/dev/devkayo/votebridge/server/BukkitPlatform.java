package dev.devkayo.votebridge.server;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Level;
import dev.devkayo.votebridge.common.Platform;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Keyed;
import org.bukkit.Registry;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

final class BukkitPlatform implements Platform {

    private static final float VOLUME = 1.0f;
    private static final float PITCH = 1.0f;
    private static final int TITLE_FADE_IN = 10;
    private static final int TITLE_STAY = 60;
    private static final int TITLE_FADE_OUT = 20;

    private final JavaPlugin plugin;
    private final Scheduling scheduling;
    private final Map<String, String> soundKeys = new ConcurrentHashMap<>();

    BukkitPlatform(JavaPlugin plugin, Scheduling scheduling) {
        this.plugin = plugin;
        this.scheduling = scheduling;
    }

    Scheduling scheduling() {
        return scheduling;
    }

    @Override
    public void runConsoleCommand(String command) {
        scheduling.global(() -> Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command));
    }

    @Override
    public void sendMessage(String player, String message) {
        Player online = Bukkit.getPlayerExact(player);
        if (online != null && !message.isEmpty()) {
            online.sendMessage(message);
        }
    }

    @Override
    public void broadcast(String message) {
        if (message.isEmpty()) {
            return;
        }
        Bukkit.getConsoleSender().sendMessage(message);
        for (Player online : Bukkit.getOnlinePlayers()) {
            online.sendMessage(message);
        }
    }

    @Override
    public void playSound(String player, String sound) {
        Player online = Bukkit.getPlayerExact(player);
        if (online == null) {
            return;
        }
        String key = soundKey(sound);
        scheduling.forPlayer(online, () -> online.playSound(online.getLocation(), key, VOLUME, PITCH), 0L);
    }

    // Accepts ENTITY_PLAYER_LEVELUP and entity.player.levelup. Enum-style names are looked up in the
    // registry because key segments contain underscores too (entity.experience_orb.pickup).
    private String soundKey(String configured) {
        return soundKeys.computeIfAbsent(configured.trim().toUpperCase(Locale.ROOT), name -> {
            if (name.indexOf('.') >= 0 || name.indexOf(':') >= 0) {
                return name.toLowerCase(Locale.ROOT);
            }
            for (Keyed known : Registry.SOUNDS) {
                if (known.getKey().getKey().replace('.', '_').equalsIgnoreCase(name)) {
                    return known.getKey().toString();
                }
            }
            return name.toLowerCase(Locale.ROOT).replace('_', '.');
        });
    }

    @Override
    public boolean isOnline(String player) {
        return Bukkit.getPlayerExact(player) != null;
    }

    @Override
    public boolean hasPermission(String player, String permission) {
        Player online = Bukkit.getPlayerExact(player);
        return online != null && online.hasPermission(permission);
    }

    @Override
    public void sendTitle(String player, String title, String subtitle) {
        Player online = Bukkit.getPlayerExact(player);
        if (online != null) {
            scheduling.forPlayer(online, () -> online.sendTitle(title, subtitle, TITLE_FADE_IN, TITLE_STAY,
                    TITLE_FADE_OUT), 0L);
        }
    }

    @Override
    public void sendActionBar(String player, String text) {
        Player online = Bukkit.getPlayerExact(player);
        if (online != null) {
            scheduling.forPlayer(online, () -> online.spigot().sendMessage(ChatMessageType.ACTION_BAR,
                    TextComponent.fromLegacyText(text)), 0L);
        }
    }

    @Override
    public void sync(Runnable task) {
        scheduling.global(task);
    }

    @Override
    public void async(Runnable task) {
        scheduling.async(task);
    }

    @Override
    public Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        return scheduling.repeatAsync(task, delaySeconds, periodSeconds);
    }

    @Override
    public void info(String message) {
        plugin.getLogger().info(message);
    }

    @Override
    public void warn(String message, Throwable error) {
        plugin.getLogger().log(Level.WARNING, message, error);
    }

    @Override
    public void warn(String message) {
        plugin.getLogger().warning(message);
    }
}
