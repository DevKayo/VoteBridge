package dev.devkayo.votebridge.common.store;

import java.util.List;
import java.util.Map;

/**
 * A player's numbers as the proxy has them, sent to the backend the player
 * joins. Per-site times are epoch milliseconds keyed by lower case site name.
 */
public record NetworkSync(String player, int total, int month, int streak, long streakDay, long lastVote,
        Map<String, Long> sites, long sequence, List<TopVoter> top) {

    public NetworkSync {
        sites = Map.copyOf(sites);
        top = List.copyOf(top);
    }
}
