package dev.devkayo.votebridge.common.menu;

/** Shared texts of the menu, used by several items. */
public record MenuTexts(String statusReady, String statusCooldown, String statusNoLink, String lastVote,
        String lastVoteNever, String noLink, String linkHover, TimeFormat time, ProgressBar bar) {

    public static MenuTexts defaults() {
        return new MenuTexts(
                "&#5BC236✔ &fReady to vote!",
                "&#FF5B5B✗ &fCooldown: &#FF5B5B{time}",
                "&#FF5B5B✗ &fLink not set up yet",
                "&f{time} ago",
                "&fnever",
                "{prefix}&#FF5B5BThe vote link for &f{site} &#FF5B5Bis not set up yet.",
                "&#5BC236Click to open the vote page",
                TimeFormat.defaults(),
                ProgressBar.defaults());
    }
}
