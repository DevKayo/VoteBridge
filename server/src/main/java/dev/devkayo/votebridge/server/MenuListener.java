package dev.devkayo.votebridge.server;

import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.InventoryHolder;

/**
 * Keeps the menu read only. Every click while it is open is cancelled, also in
 * the player's own inventory, so shift-clicks, number keys, the offhand key and
 * double-clicks cannot move items in or out.
 */
final class MenuListener implements Listener {

    private final VoteMenus menus;
    private final AdminGui admin;
    private final Set<InventoryHolder> open = ConcurrentHashMap.newKeySet();

    MenuListener(VoteMenus menus, AdminGui admin) {
        this.menus = menus;
        this.admin = admin;
    }

    /**
     * Closes every open window. Without this listener, which goes away with the
     * plugin on {@code /reload}, the items in them could be taken out.
     */
    void closeAll() {
        for (InventoryHolder holder : List.copyOf(open)) {
            List.copyOf(holder.getInventory().getViewers()).forEach(HumanEntity::closeInventory);
        }
        open.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (ours(event.getInventory().getHolder())) {
            open.add(event.getInventory().getHolder());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (ours(event.getInventory().getHolder())) {
            open.remove(event.getInventory().getHolder());
        }
    }

    private static boolean ours(InventoryHolder holder) {
        return holder instanceof VoteMenu || holder instanceof AdminMenu;
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder() instanceof AdminMenu window) {
            event.setCancelled(true);
            int slot = event.getRawSlot();
            if (slot >= 0 && slot < event.getInventory().getSize() && event.getWhoClicked() instanceof Player player) {
                admin.click(player, window, slot, event.getClick());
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
        if (ours(event.getInventory().getHolder())) {
            event.setCancelled(true);
        }
    }
}
