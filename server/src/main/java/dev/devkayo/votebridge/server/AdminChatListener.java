package dev.devkayo.votebridge.server;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerQuitEvent;

/** Catches the next chat line of an admin who clicked a button that asks for text. */
final class AdminChatListener implements Listener {

    private final AdminGui gui;
    private final Scheduling scheduling;

    AdminChatListener(AdminGui gui, Scheduling scheduling) {
        this.gui = gui;
        this.scheduling = scheduling;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onChat(AsyncPlayerChatEvent event) {
        Player player = event.getPlayer();
        if (!gui.waitingForInput(player)) {
            return;
        }
        event.setCancelled(true);
        String message = event.getMessage();
        scheduling.forPlayer(player, () -> gui.answer(player, message), 0L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        gui.forget(event.getPlayer());
    }
}
