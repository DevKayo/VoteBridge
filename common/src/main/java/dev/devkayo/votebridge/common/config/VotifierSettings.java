package dev.devkayo.votebridge.common.config;

public record VotifierSettings(VotifierMode mode, String host, int port, String token) {

    public static final int DEFAULT_PORT = 8192;

    public VotifierSettings {
        mode = mode == null ? VotifierMode.AUTO : mode;
        host = host == null || host.isBlank() ? "0.0.0.0" : host.trim();
        port = port < 1 || port > 65535 ? DEFAULT_PORT : port;
        token = token == null ? "" : token.trim();
    }

    public static VotifierSettings defaults() {
        return new VotifierSettings(VotifierMode.AUTO, "0.0.0.0", DEFAULT_PORT, "");
    }

    public VotifierSettings withToken(String replacement) {
        return new VotifierSettings(mode, host, port, replacement);
    }

    public boolean tokenSet() {
        return !token.isEmpty();
    }

    @Override
    public String toString() {
        return "VotifierSettings[mode=" + mode + ", host=" + host + ", port=" + port
                + ", token=" + (tokenSet() ? "set" : "unset") + "]";
    }
}
