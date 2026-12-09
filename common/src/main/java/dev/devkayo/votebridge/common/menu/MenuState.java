package dev.devkayo.votebridge.common.menu;

import java.time.Instant;
import java.util.List;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.store.LastVotes;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import dev.devkayo.votebridge.common.store.TopVoter;
import dev.devkayo.votebridge.common.store.VoteStore;

/** Everything the menu shows for one player, read once when it opens. */
public record MenuState(String player, String prefix, Instant now, PlayerVotes votes, LastVotes last,
        List<String> voteLinks, Milestones milestones, VoteParty party, int partyVotes, List<TopVoter> top) {

    public MenuState {
        voteLinks = List.copyOf(voteLinks);
        top = List.copyOf(top);
    }

    public static MenuState of(VoteService service, String player, Instant now, int topSize) {
        PluginConfig config = service.config();
        VoteStore store = service.store();
        return new MenuState(player, config.messages().prefix(), now, store.votes(player),
                store.lastVotes(player), config.shownVoteLinks(), config.milestones(), config.voteParty(),
                service.partyVotes(), topSize > 0 ? store.topThisMonth(topSize) : List.of());
    }
}
