package dev.devkayo.votebridge.common;

/** Log lines for {@code debug: true}. They must not contain tokens, secrets or keys. */
public final class Debug {

    private static final String TAG = "[debug] ";

    private Debug() {
    }

    public static void vote(Platform platform, boolean on, String path, String player, String site) {
        if (on) {
            platform.info(TAG + "vote for " + player + " on " + site + " came in over " + path + ".");
        }
    }

    public static void rejected(Platform platform, boolean on, String remote, String reason) {
        if (on) {
            platform.info(TAG + "connection from " + remote + " was rejected: " + reason + ".");
        }
    }
}
