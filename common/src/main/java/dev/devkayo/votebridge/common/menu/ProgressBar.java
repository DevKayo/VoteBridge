package dev.devkayo.votebridge.common.menu;

/** A row of {@code length} symbols, the reached part in {@code filled}, the rest in {@code empty}. */
public record ProgressBar(int length, String symbol, String filled, String empty) {

    public static final int MAX_LENGTH = 40;

    public ProgressBar {
        length = Math.max(1, Math.min(MAX_LENGTH, length));
    }

    public static ProgressBar defaults() {
        return new ProgressBar(10, "■", "&#ABFF64", "&8");
    }

    public String render(long value, long goal) {
        int reached = goal <= 0 ? length : (int) Math.max(0, Math.min(length, value * length / goal));
        return filled + symbol.repeat(reached) + empty + symbol.repeat(length - reached);
    }

    public static int percent(long value, long goal) {
        return goal <= 0 ? 100 : (int) Math.max(0, Math.min(100, value * 100 / goal));
    }
}
