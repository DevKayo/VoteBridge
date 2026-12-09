package dev.devkayo.votebridge.common.store;

/** @param streak days in a row with a vote, 0 once a day was missed */
public record PlayerVotes(int total, int month, int queued, int streak) {

    public static final PlayerVotes NONE = new PlayerVotes(0, 0, 0, 0);

    public PlayerVotes(int total, int month, int queued) {
        this(total, month, queued, 0);
    }
}
