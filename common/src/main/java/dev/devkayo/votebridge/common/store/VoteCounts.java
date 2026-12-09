package dev.devkayo.votebridge.common.store;

/**
 * Vote counts of one player around a single new vote.
 *
 * @param streak days in a row with a vote, including today
 * @param streakGrew true for the first vote of a day, the one that made the streak longer
 */
public record VoteCounts(int before, int after, int total, int month, int streak, boolean streakGrew) {

    public VoteCounts(int before, int after, int total, int month) {
        this(before, after, total, month, 0, false);
    }
}
