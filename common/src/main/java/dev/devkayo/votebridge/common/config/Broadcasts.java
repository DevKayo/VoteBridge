package dev.devkayo.votebridge.common.config;

/**
 * Whether vote broadcasts are sent at all, and how long one player's votes stay
 * quiet after a broadcast, so voting on five sites does not fill the chat.
 */
public record Broadcasts(boolean enabled, int cooldownSeconds) {

    public Broadcasts {
        cooldownSeconds = Math.max(0, cooldownSeconds);
    }

    public static Broadcasts defaults() {
        return new Broadcasts(true, 0);
    }
}
