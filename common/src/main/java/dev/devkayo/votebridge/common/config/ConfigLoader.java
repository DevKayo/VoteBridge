package dev.devkayo.votebridge.common.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

public final class ConfigLoader {

    private ConfigLoader() {
    }

    /** Copies {@code defaults} to {@code file} when it does not exist yet, then reads it. */
    public static PluginConfig loadOrCreate(Path file, InputStream defaults) throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream stream = defaults) {
                Files.copy(stream, file);
            }
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(Yaml.read(reader));
        }
    }

    public static PluginConfig parse(Section root) {
        Section siteSection = root.section("site");
        SiteSettings site = new SiteSettings(
                siteSection.bool("enabled", false),
                siteSection.string("url", "https://minecraftvote.net"),
                siteSection.string("key", ""),
                siteSection.integer("poll-seconds", 300));

        Section messageSection = root.section("messages");
        Map<String, String> texts = new LinkedHashMap<>();
        for (String key : messageSection.keys()) {
            if (!"prefix".equals(key)) {
                // YAML parses an unquoted "no" or "false" as boolean false: message disabled.
                boolean off = Boolean.FALSE.equals(messageSection.value(key));
                texts.put(key, off ? "" : messageSection.string(key, ""));
            }
        }
        Messages messages = new Messages(messageSection.string("prefix", ""), texts);

        Section votifierSection = root.section("votifier");
        VotifierSettings votifier = new VotifierSettings(
                VotifierMode.parse(votifierSection.string("mode", "AUTO")),
                votifierSection.string("host", "0.0.0.0"),
                votifierSection.integer("port", VotifierSettings.DEFAULT_PORT),
                votifierSection.string("token", ""));

        Section rewardSection = root.section("rewards");
        Reward defaultReward = reward(rewardSection.section("default"));
        Section sites = rewardSection.section("sites");
        Map<String, Reward> siteRewards = new LinkedHashMap<>();
        for (String key : sites.keys()) {
            siteRewards.put(key.toLowerCase(Locale.ROOT), reward(sites.section(key)));
        }

        return new PluginConfig(
                site,
                root.strings("vote-links"),
                executeMode(root.string("execute", "SERVER")),
                root.section("proxy").string("secret", ""),
                messages,
                defaultReward,
                siteRewards,
                milestones(root.section("milestones")),
                voteParty(root.section("vote-party")),
                offline(root.section("offline")),
                votifier,
                root.bool("debug", false));
    }

    private static Reward reward(Section section) {
        List<String> commands = section.strings("commands");
        return new Reward(
                commands,
                section.string("message", ""),
                section.string("broadcast", ""),
                section.string("sound", ""));
    }

    private static Milestones milestones(Section section) {
        Section steps = section.section("steps");
        TreeMap<Integer, Reward> parsed = new TreeMap<>();
        for (String key : steps.keys()) {
            try {
                parsed.put(Integer.parseInt(key.trim()), reward(steps.section(key)));
            } catch (NumberFormatException ignored) {
                // non-numeric steps are skipped
            }
        }
        return new Milestones(
                section.bool("enabled", false),
                period(section.string("period", "MONTHLY")),
                parsed);
    }

    private static VoteParty voteParty(Section section) {
        return new VoteParty(
                section.bool("enabled", false),
                section.integer("votes-needed", 50),
                section.strings("commands"),
                section.string("broadcast", ""));
    }

    private static OfflineSettings offline(Section section) {
        return new OfflineSettings(section.bool("queue", true), section.integer("max-per-player", 50));
    }

    private static ExecuteMode executeMode(String value) {
        return choice("execute", value, ExecuteMode.class);
    }

    private static MilestonePeriod period(String value) {
        return choice("milestones.period", value, MilestonePeriod.class);
    }

    static <E extends Enum<E>> E choice(String key, String value, Class<E> type) {
        String text = value.trim().toUpperCase(Locale.ROOT);
        for (E option : type.getEnumConstants()) {
            if (option.name().equals(text)) {
                return option;
            }
        }
        throw new ConfigException(key + ": \"" + value.trim() + "\" is not one of "
                + Arrays.stream(type.getEnumConstants()).map(Enum::name)
                        .collect(Collectors.joining(", ")) + ".");
    }
}
