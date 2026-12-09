package dev.devkayo.votebridge.common.config;

import java.util.Locale;

public enum VotifierMode {

    /** Picks {@link #NUVOTIFIER} when NuVotifier is installed and usable, else {@link #SELF}. */
    AUTO,

    /** The plugin binds its own Votifier port. */
    SELF,

    /** An installed NuVotifier owns the port and hands votes over through its event. */
    NUVOTIFIER,

    /** No Votifier intake; only the site API delivers votes. */
    OFF;

    public static VotifierMode parse(String value) {
        if (value == null) {
            return AUTO;
        }
        String text = value.trim().toUpperCase(Locale.ROOT);
        // YAML parses an unquoted OFF or NO as boolean false.
        if (text.equals("FALSE")) {
            return OFF;
        }
        return ConfigLoader.choice("votifier.mode", value, VotifierMode.class);
    }
}
