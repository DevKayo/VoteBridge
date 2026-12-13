package dev.devkayo.votebridge.common.store;

import java.util.regex.Pattern;

/**
 * A vote waiting for its player. {@code castAt} is 0 when unknown, {@code count}
 * null unless a proxy already numbered the vote and {@code id} 0 until a proxy
 * sent it for the first time. The id goes out as the nonce of every send of
 * this vote, so a backend recognises a resend after a lost ack.
 *
 * <p>Stored as {@code site|castAt|total|month|sequence|streak|streakGrew|id}, or
 * {@code site|castAt|id} without numbers. Site names never contain {@code |}
 * (see {@code VoteInput.site}), a plain site name, as older versions wrote it,
 * reads as a vote without numbers, and older versions read the id as an extra
 * field they ignore.
 */
public record QueuedVote(String site, long castAt, NetworkCount count, long id) {

    private static final char SEPARATOR = '|';
    private static final int WITH_COUNT = 7;

    public QueuedVote(String site, long castAt, NetworkCount count) {
        this(site, castAt, count, 0L);
    }

    public static QueuedVote of(String site) {
        return new QueuedVote(site, 0L, null);
    }

    public QueuedVote withCount(NetworkCount numbers) {
        return new QueuedVote(site, castAt, numbers, id);
    }

    public QueuedVote withId(long replacement) {
        return new QueuedVote(site, castAt, count, replacement);
    }

    String encode() {
        if (castAt == 0L && count == null && id == 0L) {
            return site;
        }
        StringBuilder text = new StringBuilder(site).append(SEPARATOR).append(castAt);
        if (count != null) {
            text.append(SEPARATOR).append(count.total()).append(SEPARATOR).append(count.month())
                    .append(SEPARATOR).append(count.sequence()).append(SEPARATOR).append(count.streak())
                    .append(SEPARATOR).append(count.streakGrew() ? 1 : 0);
        }
        if (id != 0L) {
            text.append(SEPARATOR).append(id);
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
            if (parts.length >= WITH_COUNT) {
                NetworkCount count = new NetworkCount(Integer.parseInt(parts[2]), Integer.parseInt(parts[3]),
                        Integer.parseInt(parts[5]), "1".equals(parts[6]), Long.parseLong(parts[4]));
                long id = parts.length > WITH_COUNT ? Long.parseLong(parts[WITH_COUNT]) : 0L;
                return new QueuedVote(parts[0], cast, count, id);
            }
            long id = parts.length == 3 ? Long.parseLong(parts[2]) : 0L;
            return new QueuedVote(parts[0], cast, null, id);
        } catch (NumberFormatException broken) {
            return of(parts[0]);
        }
    }
}
