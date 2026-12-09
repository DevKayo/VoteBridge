package dev.devkayo.votebridge.server;

import io.papermc.paper.threadedregions.scheduler.ScheduledTask;
import java.util.concurrent.TimeUnit;
import dev.devkayo.votebridge.common.Platform;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

// Only loaded on Folia; nothing else in the plugin may reference the region schedulers.
final class FoliaScheduling implements Scheduling {

    private final JavaPlugin plugin;

    FoliaScheduling(JavaPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public void global(Runnable task) {
        Bukkit.getGlobalRegionScheduler().execute(plugin, task);
    }

    @Override
    public void forPlayer(Player player, Runnable task, long delayTicks) {
        player.getScheduler().execute(plugin, task, null, Math.max(1L, delayTicks));
    }

    @Override
    public void async(Runnable task) {
        Bukkit.getAsyncScheduler().runNow(plugin, scheduled -> task.run());
    }

    @Override
    public Platform.Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds) {
        ScheduledTask handle = Bukkit.getAsyncScheduler().runAtFixedRate(
                plugin, scheduled -> task.run(), Math.max(1L, delaySeconds), periodSeconds, TimeUnit.SECONDS);
        return handle::cancel;
    }
}
