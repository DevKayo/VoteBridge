package dev.devkayo.votebridge.server;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.menu.MenuAction;
import dev.devkayo.votebridge.common.menu.MenuSlot;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jetbrains.annotations.NotNull;

/**
 * One opened vote menu. It keeps the actions it was built with, so a
 * {@code /vb reload} while it is open cannot make a slot do something else.
 */
final class VoteMenu implements InventoryHolder {

    private static final long CLICK_GAP_MILLIS = 250L;

    private final Inventory inventory;
    private final Map<Integer, MenuAction> actions = new HashMap<>();
    private final String clickSound;
    private long lastClick;

    VoteMenu(String title, int size, List<MenuSlot> slots, String clickSound, Player viewer) {
        this.inventory = Bukkit.createInventory(this, size, title);
        this.clickSound = clickSound;
        for (MenuSlot slot : slots) {
            inventory.setItem(slot.slot(), MenuItems.build(slot.look(), viewer));
            actions.put(slot.slot(), slot.action());
        }
    }

    @Override
    public @NotNull Inventory getInventory() {
        return inventory;
    }

    String clickSound() {
        return clickSound;
    }

    /** The action of a slot, or nothing for empty slots and clicks that come too fast. */
    MenuAction click(int slot, long now) {
        MenuAction action = actions.getOrDefault(slot, MenuAction.NONE);
        if (action instanceof MenuAction.Nothing || now - lastClick < CLICK_GAP_MILLIS) {
            return MenuAction.NONE;
        }
        lastClick = now;
        return action;
    }
}
