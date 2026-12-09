package dev.devkayo.votebridge.common.menu;

import java.util.List;

/**
 * How one menu item looks. Material names are checked by the server jar, which
 * knows the materials of the running version.
 *
 * @param modelData custom model data for resource packs, 0 for none
 * @param viewerHead a player head showing the skin of the player who opened the menu
 */
public record ItemLook(String material, String name, List<String> lore, boolean glow, int modelData,
        boolean viewerHead) {

    public ItemLook {
        name = name == null ? "" : name;
        lore = List.copyOf(lore);
    }

    ItemLook withText(String newName, List<String> newLore) {
        return new ItemLook(material, newName, newLore, glow, modelData, viewerHead);
    }
}
