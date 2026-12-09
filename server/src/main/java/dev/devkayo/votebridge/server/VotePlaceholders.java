package dev.devkayo.votebridge.server;

import java.util.Locale;
import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import org.bukkit.OfflinePlayer;
import org.jetbrains.annotations.NotNull;

/** %votebridge_votes%, %votebridge_votes_month%, %votebridge_queued% and %votebridge_streak%. */
final class VotePlaceholders extends PlaceholderExpansion {

    private final VoteService service;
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
        if (player == null || player.getName() == null) {
            return null;
        }
        PlayerVotes votes = service.votes(player.getName());
        return switch (params.toLowerCase(Locale.ROOT)) {
            case "votes" -> String.valueOf(votes.total());
            case "votes_month" -> String.valueOf(votes.month());
            case "queued" -> String.valueOf(votes.queued());
            case "streak" -> String.valueOf(votes.streak());
            default -> null;
        };
    }
}
