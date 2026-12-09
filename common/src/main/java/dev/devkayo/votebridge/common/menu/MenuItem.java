package dev.devkayo.votebridge.common.menu;

import java.util.List;

/** An item placed in one or more slots. */
public record MenuItem(List<Integer> slots, ItemLook look) {

    public MenuItem {
        slots = List.copyOf(slots);
    }
}
