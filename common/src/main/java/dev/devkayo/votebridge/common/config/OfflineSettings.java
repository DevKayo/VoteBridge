package dev.devkayo.votebridge.common.config;

public record OfflineSettings(boolean queue, int maxPerPlayer) {

    public OfflineSettings {
        maxPerPlayer = Math.max(1, maxPerPlayer);
    }

    public static OfflineSettings defaults() {
        return new OfflineSettings(true, 50);
    }
}
