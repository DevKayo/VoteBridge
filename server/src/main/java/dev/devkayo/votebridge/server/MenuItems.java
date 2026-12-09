package dev.devkayo.votebridge.server;

import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.menu.ItemLook;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.SkullMeta;

/** Builds item stacks with the legacy text API, so one jar runs on Spigot and Paper alike. */
final class MenuItems {

    // Item names and lore are italic unless the text resets its style first.
    private static final String NOT_ITALIC = "§r";

    private MenuItems() {
    }

    /** True for materials that exist on this server and can be held, so they show in an inventory. */
    static boolean isItem(String name) {
        Material material = Material.matchMaterial(name);
        return material != null && material.isItem() && !material.isAir();
    }

    /** @param viewer whose head a {@code viewer-head} item shows, or null */
    static ItemStack build(ItemLook look, Player viewer) {
        Material material = Material.matchMaterial(look.material());
        ItemStack item = new ItemStack(material == null ? Material.PAPER : material);
        ItemMeta meta = item.getItemMeta();
        if (meta == null) {
            return item;
        }
        meta.setDisplayName(NOT_ITALIC + look.name());
        List<String> lore = new ArrayList<>(look.lore().size());
        for (String line : look.lore()) {
            lore.add(NOT_ITALIC + line);
        }
        meta.setLore(lore);
        if (look.modelData() > 0) {
            meta.setCustomModelData(look.modelData());
        }
        if (look.glow()) {
            Enchantment glow = Registry.ENCHANTMENT.get(NamespacedKey.minecraft("unbreaking"));
            if (glow != null) {
                meta.addEnchant(glow, 1, true);
            }
        }
        if (look.viewerHead() && viewer != null && meta instanceof SkullMeta skull) {
            skull.setOwningPlayer(viewer);
        }
        meta.addItemFlags(ItemFlag.values());
        item.setItemMeta(meta);
        return item;
    }
}
