package dev.devkayo.votebridge.common.menu;

import java.util.List;

/** The players with the most votes this month. Ranks past the end of {@code rankColors} use its last entry. */
public record TopItem(int slot, ItemLook look, int size, String entry, List<String> rankColors, String empty) {

    public TopItem {
        rankColors = List.copyOf(rankColors);
    }

    String rankColor(int rank) {
        if (rankColors.isEmpty()) {
            return "";
        }
        return rankColors.get(Math.min(rank, rankColors.size()) - 1);
    }
}
