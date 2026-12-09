package dev.devkayo.votebridge.common.config;

import java.util.List;

/**
 * Reminds players who have not voted for {@code afterHours} hours. Lines that
 * contain {@code {link}} are repeated once per vote link.
 */
public record Reminder(boolean enabled, boolean onJoin, int intervalMinutes, int afterHours, List<String> message) {

    public Reminder {
        intervalMinutes = Math.max(0, intervalMinutes);
        afterHours = Math.max(1, afterHours);
        message = List.copyOf(message);
    }

    public static Reminder disabled() {
        return new Reminder(false, false, 0, 24, List.of());
    }
}
