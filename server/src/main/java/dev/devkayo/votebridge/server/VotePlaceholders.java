package dev.devkayo.votebridge.server;

import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.store.TopVoter;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/** The {@code %votebridge_...%} placeholders; the README lists them. */
final class VotePlaceholders extends PlaceholderExpansion {

    private static final Pattern TOP = Pattern.compile("top_([1-9]|10)_(name|votes)");
    private static final int TOP_SIZE = 10;
    private static final long TOP_MILLIS = 5_000L;

    private record Top(List<TopVoter> voters, long at) {
    }

    private final VoteService service;
    /** Scoreboards ask several times a second for every player, and the list is sorted from all players. */
    private volatile Top top = new Top(List.of(), 0L);
    private final String version;

    VotePlaceholders(VoteService service, String version) {
        this.service = service;
        this.version = version;
    }

    @Override
    public @NotNull String getIdentifier() {
        return "votebridge";
    }

    @Override
    public @NotNull String getAuthor() {
        return "DevKayo";
    }

    @Override
    public @NotNull String getVersion() {
        return version;
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    public String onRequest(OfflinePlayer player, @NotNull String params) {
        String key = params.toLowerCase(Locale.ROOT);
        VoteParty party = service.config().voteParty();
        switch (key) {
            case "party_votes":
                return String.valueOf(service.partyVotes());
            case "party_needed":
                return String.valueOf(party.votesNeeded());
            case "party_left":
                return String.valueOf(Math.max(0, party.votesNeeded() - service.partyVotes()));
            default:
                break;
        }
        Matcher place = TOP.matcher(key);
        if (place.matches()) {
            int index = Integer.parseInt(place.group(1)) - 1;
            List<TopVoter> voters = topVoters();
            boolean name = place.group(2).equals("name");
            if (index >= voters.size()) {
                return name ? "-" : "0";
            }
            return name ? voters.get(index).name() : String.valueOf(voters.get(index).votes());
        }
        if (player == null || player.getName() == null) {
            return null;
        }
        PlayerVotes votes = service.votes(player.getName());
        return switch (key) {
            case "votes" -> String.valueOf(votes.total());
            case "votes_month" -> String.valueOf(votes.month());
            case "queued" -> String.valueOf(votes.queued());
            case "streak" -> String.valueOf(votes.streak());
            default -> null;
        };
    }

    private List<TopVoter> topVoters() {
        long now = System.currentTimeMillis();
        Top known = top;
        if (now - known.at() >= TOP_MILLIS) {
            known = new Top(service.store().topThisMonth(TOP_SIZE), now);
            top = known;
        }
        return known.voters();
    }
}
