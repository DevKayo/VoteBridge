package dev.devkayo.votebridge.server;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jetbrains.annotations.NotNull;

/** One opened admin window: items plus what a click on each slot does. */
final class AdminMenu implements InventoryHolder {

    private static final long CLICK_GAP_MILLIS = 250L;

    private final Inventory inventory;
    private final Map<Integer, Consumer<ClickType>> actions = new HashMap<>();
    private long lastClick;

    AdminMenu(String title, int rows) {
        this.inventory = Bukkit.createInventory(this, rows * 9, title);
    }

    void set(int slot, ItemStack item, Consumer<ClickType> action) {
        inventory.setItem(slot, item);
        if (action != null) {
            actions.put(slot, action);
        }
    }

    void set(int slot, ItemStack item) {
        set(slot, item, null);
    }

    void open(Player player) {
        player.openInventory(inventory);
    }

    /** Runs the action of a slot, ignoring clicks that come faster than a human can. */
    void click(int slot, ClickType type, long now) {
        Consumer<ClickType> action = actions.get(slot);
        if (action == null || now - lastClick < CLICK_GAP_MILLIS) {
            return;
        }
        lastClick = now;
        action.accept(type);
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }
}
