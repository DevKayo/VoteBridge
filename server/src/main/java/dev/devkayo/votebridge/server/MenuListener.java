package dev.devkayo.votebridge.server;

import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;

/**
 * Keeps the menu read only. Every click while it is open is cancelled, also in
 * the player's own inventory, so shift-clicks, number keys, the offhand key and
 * double-clicks cannot move items in or out.
 */
final class MenuListener implements Listener {

    private final VoteMenus menus;

    MenuListener(VoteMenus menus) {
        this.menus = menus;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof AdminMenu admin) {
            event.setCancelled(true);
            int slot = event.getRawSlot();
            if (slot >= 0 && slot < event.getInventory().getSize() && event.getWhoClicked() instanceof Player) {
                admin.click(slot, event.getClick(), System.currentTimeMillis());
            }
            return;
        }
        if (!(event.getInventory().getHolder() instanceof VoteMenu menu)) {
            return;
        }
        event.setCancelled(true);
        int slot = event.getRawSlot();
        if (slot < 0 || slot >= event.getInventory().getSize() || event.getClick() == ClickType.DOUBLE_CLICK
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        menus.click(player, menu, slot);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder() instanceof VoteMenu || event.getInventory().getHolder() instanceof AdminMenu) {
            event.setCancelled(true);
        }
    }
}
