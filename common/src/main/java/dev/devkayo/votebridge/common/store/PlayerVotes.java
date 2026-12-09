package dev.devkayo.votebridge.common.store;

public record PlayerVotes(int total, int month, int queued) {

    public static final PlayerVotes NONE = new PlayerVotes(0, 0, 0);
}
