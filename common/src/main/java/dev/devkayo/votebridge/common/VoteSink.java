package dev.devkayo.votebridge.common;

import java.time.Instant;

/** Receives incoming votes, either to reward them or to forward them to a backend. */
public interface VoteSink {

    /** @param castAt when the vote was cast; used to match a polled vote to its Votifier delivery */
    void accept(String player, String site, boolean fromVotifier, Instant castAt);

    /** Hands out or forwards queued votes for a player and returns how many there were. */
    int claim(String player);
}
