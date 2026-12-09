package dev.devkayo.votebridge.common.store;

import java.util.regex.Pattern;

/**
 * A vote waiting for its player. {@code castAt} is 0 when unknown and
 * {@code count} null unless a proxy already numbered the vote.
 *
 * <p>Stored as {@code site|castAt|total|month|sequence|streak|streakGrew}. Site names never
 * contain {@code |} (see {@code VoteInput.site}), and a plain site name, as
 * older versions wrote it, reads as a vote without numbers.
 */
public record QueuedVote(String site, long castAt, NetworkCount count) {

    private static final char SEPARATOR = '|';

    public static QueuedVote of(String site) {
        return new QueuedVote(site, 0L, null);
    }

    String encode() {
        if (castAt == 0L && count == null) {
            return site;
        }
        StringBuilder text = new StringBuilder(site).append(SEPARATOR).append(castAt);
        if (count != null) {
            text.append(SEPARATOR).append(count.total()).append(SEPARATOR).append(count.month())
                    .append(SEPARATOR).append(count.sequence()).append(SEPARATOR).append(count.streak())
                    .append(SEPARATOR).append(count.streakGrew() ? 1 : 0);
        }
        return text.toString();
    }

    static QueuedVote decode(String stored) {
        String[] parts = stored.split(Pattern.quote(String.valueOf(SEPARATOR)), -1);
        if (parts.length < 2) {
            return of(stored);
        }
        try {
            long cast = Long.parseLong(parts[1]);
            NetworkCount count = parts.length >= 7
                    ? new NetworkCount(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                            Integer.parseInt(parts[5]), "1".equals(parts[6]), Long.parseLong(parts[4]))
                    : null;
            return new QueuedVote(parts[0], cast, count);
        } catch (NumberFormatException broken) {
            return of(parts[0]);
        }
    }
}
