package dev.devkayo.votebridge.common.config;

/** A config.yml value that is valid YAML but not a valid setting. */
public final class ConfigException extends RuntimeException {

    public ConfigException(String message) {
        super(message);
    }
}
