package dev.devkayo.votebridge.common.menu;

/** Shared texts of the menu, used by several items. */
public record MenuTexts(String statusReady, String statusCooldown, String statusNoLink, String lastVote,
        String lastVoteNever, String noLink, String linkHover, TimeFormat time, ProgressBar bar) {

    public static MenuTexts defaults() {
        return new MenuTexts(
                "&#ABFF64✔ &fReady to vote!",
                "&#FF0072✗ &fCooldown: &#FF0072{time}",
                "&#FF0072✗ &fLink not set up yet",
                "&f{time} ago",
                "&fnever",
                "{prefix}&#FF0072The vote link for &f{site} &#FF0072is not set up yet.",
                "&#ABFF64Click to open the vote page",
                TimeFormat.defaults(),
                ProgressBar.defaults());
    }
}
