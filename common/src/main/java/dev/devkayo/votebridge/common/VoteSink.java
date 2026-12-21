package dev.devkayo.votebridge.common;

import java.time.Instant;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.PlayerVotes;

/** Receives incoming votes, either to reward them or to forward them to a backend. */
public interface VoteSink {

    /** @param castAt when the vote was cast; used to match a polled vote to its Votifier delivery */
    void accept(String player, String site, boolean fromVotifier, Instant castAt);

    /**
     * A vote from {@code /vb test}. It must not count as the site's delivery of a
     * real vote, or the player's next real vote would be skipped as a repeat.
     */
    default void acceptTest(String player, String site) {
        accept(player, site, false, Instant.now());
    }

    /** Hands out or forwards queued votes for a player and returns how many there were. */
    int claim(String player);

    /**
     * A vote that came over Votifier. {@code sent} is the cast time the vote site
     * sent, null when it sent none; a sink may drop a delivery that repeats one.
     */
    default void acceptVotifier(String player, String site, Instant sent) {
        accept(player, site, true, sent == null ? Instant.now() : sent);
    }

    /**
     * A vote a proxy forwarded together with the numbers it gave it. {@code id}
     * is the same on every send of the vote, so a resend after a lost ack is not
     * rewarded twice. Returns the player's counts afterwards, which go back to the
     * proxy in the ack. Throws when the vote could not be handled; it is then not
     * acked and the proxy sends it again.
     */
    default PlayerVotes acceptForwarded(String player, String site, Instant castAt, NetworkCount count, long id) {
        accept(player, site, false, castAt);
        return PlayerVotes.NONE;
    }

    /** The player's counts as this sink knows them; {@link PlayerVotes#NONE} where it keeps none. */
    default PlayerVotes votes(String player) {
        return PlayerVotes.NONE;
    }

    /** The proxy's numbers for a player who just joined this server. */
    default void applySync(NetworkSync sync) {
    }
}
