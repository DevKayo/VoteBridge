package dev.devkayo.votebridge.common.menu;

import java.util.List;

/** The player's own numbers. The line blocks stand in for their placeholder line in the lore. */
public record StatsItem(int slot, ItemLook look, List<String> milestoneLines, List<String> milestoneDoneLines,
        List<String> partyLines, List<String> queuedLines) {

    public StatsItem {
        milestoneLines = List.copyOf(milestoneLines);
        milestoneDoneLines = List.copyOf(milestoneDoneLines);
        partyLines = List.copyOf(partyLines);
        queuedLines = List.copyOf(queuedLines);
    }
}
