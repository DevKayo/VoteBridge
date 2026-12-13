package dev.devkayo.votebridge.common;

import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/** Validates the player and site names a vote site sends; both end up in console commands. */
public final class VoteInput {

    /** Java names, or Floodgate names with the {@code .} or {@code *} prefix. */
    private static final Pattern PLAYER = Pattern.compile("[.*]?[A-Za-z0-9_]{1,16}");

    private static final Pattern NOT_SITE = Pattern.compile("[^\\p{L}\\p{N} ._:/()-]");

    private static final int SITE_LENGTH = 64;

    private static final OncePer REJECTED = new OncePer(60_000L);

    private VoteInput() {
    }

    private static final Duration CAST_PAST = Duration.ofDays(2);
    private static final Duration CAST_FUTURE = Duration.ofMinutes(10);

    /**
     * When the vote was cast, read from the timestamp a vote site sends: epoch
     * milliseconds, epoch seconds or ISO-8601. Anything missing, unreadable or
     * implausibly far from {@code now} gives {@code now}.
     */
    public static Instant castAt(String raw, Instant now) {
        Instant sent = sentCastAt(raw, now);
        return sent == null ? now : sent;
    }

    /**
     * The cast time the vote site sent, or null where {@link #castAt} falls back
     * to {@code now}. Only a time the site sent can recognise a repeated delivery.
     */
    public static Instant sentCastAt(String raw, Instant now) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String value = raw.trim();
        Instant parsed;
        try {
            if (value.chars().allMatch(Character::isDigit) && value.length() <= 15) {
                long number = Long.parseLong(value);
                parsed = number >= 100_000_000_000L ? Instant.ofEpochMilli(number) : Instant.ofEpochSecond(number);
            } else {
                parsed = Instant.parse(value);
            }
        } catch (NumberFormatException | DateTimeParseException broken) {
            return null;
        }
        if (parsed.isBefore(now.minus(CAST_PAST)) || parsed.isAfter(now.plus(CAST_FUTURE))) {
            return null;
        }
        return parsed;
    }

    public static boolean validPlayer(String player) {
        return player != null && PLAYER.matcher(player).matches();
    }

    /** Strips characters that are not allowed instead of rejecting the name. */
    public static String site(String site) {
        if (site == null) {
            return "unknown";
        }
        String cleaned = NOT_SITE.matcher(site).replaceAll("").trim();
        if (cleaned.length() > SITE_LENGTH) {
            cleaned = cleaned.substring(0, SITE_LENGTH).trim();
        }
        return cleaned.isEmpty() ? "unknown" : cleaned;
    }

    public static void reportRejected(Platform platform, String player, String site) {
        if (REJECTED.due(System.currentTimeMillis())) {
            platform.info("Ignored a vote from " + site(site) + " for \"" + printable(player)
                    + "\": not a Minecraft name. Further ones are not logged for a minute.");
        }
    }

    private static String printable(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder out = new StringBuilder();
        text.codePoints().limit(32).forEach(c -> out.append(
                c >= 0x20 && c < 0x7f ? Character.toString(c) : "?"));
        return out.toString();
    }
}
