package dev.devkayo.votebridge.common.config;

/** @param v1 whether the built in listener takes votes in the old RSA format of Votifier 1 */
public record VotifierSettings(VotifierMode mode, String host, int port, String token, boolean v1) {

    public static final int DEFAULT_PORT = 8192;

    public VotifierSettings {
        mode = mode == null ? VotifierMode.AUTO : mode;
        host = host == null || host.isBlank() ? "0.0.0.0" : host.trim();
        port = port < 1 || port > 65535 ? DEFAULT_PORT : port;
        token = token == null ? "" : token.trim();
    }

    public VotifierSettings(VotifierMode mode, String host, int port, String token) {
        this(mode, host, port, token, true);
    }

    public static VotifierSettings defaults() {
        return new VotifierSettings(VotifierMode.AUTO, "0.0.0.0", DEFAULT_PORT, "");
    }

    public VotifierSettings withToken(String replacement) {
        return new VotifierSettings(mode, host, port, replacement, v1);
    }

    public boolean tokenSet() {
        return !token.isEmpty();
    }

    @Override
    public String toString() {
        return "VotifierSettings[mode=" + mode + ", host=" + host + ", port=" + port
                + ", token=" + (tokenSet() ? "set" : "unset") + ", v1=" + v1 + "]";
    }
}
