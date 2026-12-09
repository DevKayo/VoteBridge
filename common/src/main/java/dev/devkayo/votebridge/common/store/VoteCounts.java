package dev.devkayo.votebridge.common.store;

/** Vote counts of one player around a single new vote. */
public record VoteCounts(int before, int after, int total, int month) {
}
