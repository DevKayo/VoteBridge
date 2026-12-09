package dev.devkayo.votebridge.common.menu;

import java.util.List;
import java.util.Optional;

/** The parsed menu.yml. Slots are already checked against the menu size. */
public record MenuConfig(
        boolean enabled,
        String title,
        int rows,
        String openSound,
        String clickSound,
        Optional<MenuItem> filler,
        List<SiteButton> sites,
        Optional<StatsItem> stats,
        Optional<TopItem> top,
        Optional<MenuItem> claim,
        Optional<MenuItem> close,
        List<CustomItem> custom,
        MenuTexts texts) {

    public static final int SLOTS_PER_ROW = 9;

    public MenuConfig {
        sites = List.copyOf(sites);
        custom = List.copyOf(custom);
    }

    /** Used when menu.yml cannot be read: {@code /vote} prints the chat links. */
    public static MenuConfig disabled() {
        return new MenuConfig(false, "", 3, "", "", Optional.empty(), List.of(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), List.of(), MenuTexts.defaults());
    }

    public int size() {
        return rows * SLOTS_PER_ROW;
    }

    public int topSize() {
        return top.map(TopItem::size).orElse(0);
    }
}
