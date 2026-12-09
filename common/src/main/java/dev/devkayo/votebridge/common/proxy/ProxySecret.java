package dev.devkayo.votebridge.common.proxy;

import java.io.IOException;
import java.nio.file.Path;
import dev.devkayo.votebridge.common.Platform;
import dev.devkayo.votebridge.common.config.ConfigFile;
import dev.devkayo.votebridge.common.config.PluginConfig;

/** The secret shared by a proxy and its backends. It must not be logged. */
public final class ProxySecret {

    private static final int SECRET_CHARS = 40;

    private static final String FRESH_BLOCK = """

            # Only needed when a proxy forwards votes to this server. One random string,
            # the same on the proxy and on every backend server. Never share it.
            proxy:
              secret: "%s"
            """;

    private ProxySecret() {
    }

    public static String generate() {
        return ConfigFile.randomSecret(SECRET_CHARS);
    }

    public static boolean usable(String secret) {
        return secret != null && !secret.isBlank();
    }

    /** Returns {@code current} when it is set, otherwise a new secret stored in {@code configFile}. */
    public static String ensure(Path configFile, String current) throws IOException {
        if (usable(current)) {
            return current;
        }
        String secret = generate();
        ConfigFile.rewrite(configFile, source -> insert(source, secret));
        return secret;
    }

    /**
     * Generates and stores a secret if the config has none. If the write fails the
     * secret stays empty rather than using one that would be lost on restart.
     */
    public static PluginConfig fill(Platform platform, Path configFile, PluginConfig config) {
        if (usable(config.proxySecret())) {
            return config;
        }
        try {
            PluginConfig filled = config.withProxySecret(ensure(configFile, ""));
            platform.info("proxy.secret was empty, so a new one was generated and written to " + configFile
                    + ". Behind a proxy, every backend server needs the proxy's value:"
                    + " /vb proxysecret on the proxy console shows it.");
            return filled;
        } catch (IOException | RuntimeException error) {
            platform.warn(missingWarning(configFile), error);
            return config;
        }
    }

    static String insert(String config, String secret) {
        return ConfigFile.setInBlock(config, "proxy", "secret", secret, FRESH_BLOCK.formatted(secret));
    }

    /** Null when the secret is usable. */
    public static String forwardingWarning(String secret, Path configFile) {
        if (usable(secret)) {
            return null;
        }
        return "execute is SERVER but proxy.secret in " + configFile + " is empty, so a backend"
                + " server could not tell a forwarded vote from a packet a modded client made up."
                + " Votes are not forwarded; the rewards run on this proxy instead, so no vote is"
                + " lost. Put the same random string into proxy.secret here and in"
                + " plugins/VoteBridge/config.yml on every backend server, then run"
                + " /vb reload.";
    }

    public static String missingWarning(Path configFile) {
        return "proxy.secret in " + configFile + " is empty and no new one could be written, so"
                + " votes a proxy forwards are ignored. A single server without a proxy does not"
                + " need it. Behind a proxy, run /vb proxysecret on the proxy console and put"
                + " that value into proxy.secret here, then run /vb reload.";
    }

    public static String mismatchWarning(Path configFile) {
        return "A vote message arrived that is well formed but signed with a different"
                + " proxy.secret than the one in " + configFile + ", so it was ignored. That almost"
                + " always means a proxy in front of this server has another value: run"
                + " /vb proxysecret on the proxy console, put that value in here and run"
                + " /vb reload. Any client can send on this channel, so a single server"
                + " without a proxy can ignore it. Repeats are logged at most once every 10"
                + " minutes.";
    }
}
