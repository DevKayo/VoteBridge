package dev.devkayo.votebridge.common.votifier;

import java.io.IOException;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.config.ConfigFile;

/** The Votifier v2 token, stored in config.yml. */
public final class VotifierToken {

    private static final int TOKEN_CHARS = 32;

    private static final String FRESH_BLOCK = """

            # Vote intake mode:
            #   SELF        built-in Votifier listener
            #   NUVOTIFIER  use an installed NuVotifier
            #   OFF         no intake
            #   AUTO        NUVOTIFIER if installed, otherwise SELF
            #
            # token: paste this into your server settings on the vote site. Keep it private.
            votifier:
              mode: AUTO
              host: "0.0.0.0"
              port: 8192
              token: "%s"
            """;

    private VotifierToken() {
    }

    public static String generate() {
        return ConfigFile.randomSecret(TOKEN_CHARS);
    }

    /** Returns {@code current} when it is set, otherwise a new token stored in {@code configFile}. */
    public static String ensure(Path configFile, String current) throws IOException {
        if (!current.isBlank()) {
            return current;
        }
        String token = generate();
        ConfigFile.rewrite(configFile, source -> insert(source, token));
        return token;
    }

    static String insert(String config, String token) {
        return ConfigFile.setInBlock(config, "votifier", "token", token, FRESH_BLOCK.formatted(token));
    }
}
