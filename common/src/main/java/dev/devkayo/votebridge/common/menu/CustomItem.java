package dev.devkayo.votebridge.common.menu;

import java.util.List;

/** Decoration, or a button that runs commands. */
public record CustomItem(MenuItem item, boolean console, List<String> commands, boolean close) {

    public CustomItem {
        commands = List.copyOf(commands);
    }
}
