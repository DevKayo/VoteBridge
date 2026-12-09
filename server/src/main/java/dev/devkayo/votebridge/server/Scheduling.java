package dev.devkayo.votebridge.server;

import dev.devkayo.votebridge.common.Platform;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Where tasks run: the main thread on Spigot and Paper, the owning region on Folia. */
interface Scheduling {

    /** Console commands and other server-wide work. */
    void global(Runnable task);

    /** Work on a player, after {@code delayTicks} (0 = as soon as possible). Dropped if the player leaves. */
    void forPlayer(Player player, Runnable task, long delayTicks);

    void async(Runnable task);

    Platform.Cancellable repeatAsync(Runnable task, long delaySeconds, long periodSeconds);

    static Scheduling detect(JavaPlugin plugin) {
        return isFolia() ? new FoliaScheduling(plugin) : new BukkitScheduling(plugin);
    }

    static boolean isFolia() {
        try {
            Class.forName("io.papermc.paper.threadedregions.RegionizedServer");
            return true;
        } catch (ClassNotFoundException notFolia) {
            return false;
        }
    }
}
