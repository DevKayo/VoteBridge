package dev.devkayo.votebridge.server;

import dev.devkayo.votebridge.common.Platform;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitTask;

final class BukkitScheduling implements Scheduling {

    private static final long TICKS_PER_SECOND = 20L;

    private final JavaPlugin plugin;

    BukkitScheduling(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void global(Runnable task) {
        if (Bukkit.isPrimaryThread()) {
            task.run();
        } else {
            Bukkit.getScheduler().runTask(plugin, task);
        }
    }

    @Override
    public void forPlayer(Player player, Runnable task, long delayTicks) {
        Runnable guarded = () -> {
            if (player.isOnline()) {
                task.run();
            }
        };
        if (delayTicks <= 0) {
            global(guarded);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, guarded, delayTicks);
        }
    }

    @Override
    public void async(Runnable task) {
        Bukkit.getScheduler().runTaskAsynchronously(plugin, task);
    }

    @Override
    public Platform.Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        BukkitTask handle = Bukkit.getScheduler().runTaskTimerAsynchronously(
                plugin, task, delaySeconds * TICKS_PER_SECOND, periodSeconds * TICKS_PER_SECOND);
        return handle::cancel;
    }
}
