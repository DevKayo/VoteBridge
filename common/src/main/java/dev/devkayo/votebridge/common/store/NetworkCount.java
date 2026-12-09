package dev.devkayo.votebridge.common.store;

/**
 * The numbers the proxy gives a vote on a network: the player's total and
 * monthly votes and streak including this one, and the vote's place in the
 * network-wide sequence that drives the vote party.
 */
public record NetworkCount(int total, int month, int streak, boolean streakGrew, long sequence) {

    public NetworkCount(int total, int month, long sequence) {
        this(total, month, 0, false, sequence);
    }
}
