package dev.devkayo.votebridge.server;

import java.util.Map;
import dev.devkayo.votebridge.common.VoteService;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;

/** Hands out what was queued while the player was away. */
final class JoinListener implements Listener {

    private static final long DELAY_TICKS = 40L;

    private final Scheduling scheduling;
    private final VoteService service;

    JoinListener(Scheduling scheduling, VoteService service) {
        this.scheduling = scheduling;
        this.service = service;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        String player = event.getPlayer().getName();
        if (service.store().queueSize(player) == 0) {
            return;
        }
        // forPlayer drops the task if the player has left; claiming then would pay nobody.
        scheduling.forPlayer(event.getPlayer(), () -> {
            int count = service.claim(player);
            if (count > 0) {
                String message = service.message("claimed", Map.of("count", String.valueOf(count)));
                if (!message.isEmpty()) {
                    event.getPlayer().sendMessage(message);
                }
            }
        }, DELAY_TICKS);
    }
}
