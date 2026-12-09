package dev.devkayo.votebridge.common.store;

import java.time.Instant;
import java.util.Locale;
import java.util.Map;

/** When a player last voted, overall and per site. {@code last} is null if they never did. */
public record LastVotes(Instant last, Map<String, Instant> sites) {

    public static final LastVotes NEVER = new LastVotes(null, Map.of());

    public LastVotes {
        sites = Map.copyOf(sites);
    }

    /** Null if the player has no vote on record for that site. */
    public Instant site(String site) {
        return sites.get(site.toLowerCase(Locale.ROOT));
    }
}
