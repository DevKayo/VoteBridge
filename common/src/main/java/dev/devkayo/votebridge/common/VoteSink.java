package dev.devkayo.votebridge.common;

import java.time.Instant;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.PlayerVotes;

/** Receives incoming votes, either to reward them or to forward them to a backend. */
public interface VoteSink {

    /** @param castAt when the vote was cast; used to match a polled vote to its Votifier delivery */
    void accept(String player, String site, boolean fromVotifier, Instant castAt);

    /** Hands out or forwards queued votes for a player and returns how many there were. */
    int claim(String player);

    /**
     * A vote a proxy forwarded together with the numbers it gave it. Returns the
     * player's counts afterwards, which go back to the proxy in the ack.
     */
    default PlayerVotes acceptForwarded(String player, String site, Instant castAt, NetworkCount count) {
        accept(player, site, false, castAt);
        return PlayerVotes.NONE;
    }

    /** The proxy's numbers for a player who just joined this server. */
    default void applySync(NetworkSync sync) {
    }
}
