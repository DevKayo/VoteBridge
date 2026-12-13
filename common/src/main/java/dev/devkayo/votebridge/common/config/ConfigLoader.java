package dev.devkayo.votebridge.common.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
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
                votifierSection.string("token", ""),
                votifierSection.bool("v1", true));

        Section rewardSection = root.section("rewards");
        Reward defaultReward = reward(rewardSection.section("default"), "rewards.default");
        Section sites = rewardSection.section("sites");
        Map<String, Reward> siteRewards = new LinkedHashMap<>();
        for (String key : sites.keys()) {
            siteRewards.put(key.toLowerCase(Locale.ROOT), reward(sites.section(key), "rewards.sites." + key));
        }
        Section bonusSection = root.section("permission-bonus");
        Map<String, Reward> bonus = new LinkedHashMap<>();
        for (String permission : bonusSection.keys()) {
            bonus.put(permission, reward(bonusSection.section(permission), "permission-bonus." + permission));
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
                root.bool("debug", false),
                bonus,
                streaks(root.section("streaks")),
                reminder(root.section("reminder")),
                broadcasts(root.section("broadcasts")));
    }

    private static Reward reward(Section section, String path) {
        List<Reward.ChanceReward> chance = new ArrayList<>();
        List<Object> chanceEntries = list(section.value("chance"));
        for (int index = 0; index < chanceEntries.size(); index++) {
            Section entry = Section.of(chanceEntries.get(index));
            String entryPath = path + ".chance[" + (index + 1) + "]";
            double probability = probability(entry.value("chance"), entryPath + ".chance");
            chance.add(new Reward.ChanceReward(probability, reward(entry, entryPath)));
        }
        List<Reward.WeightedReward> random = new ArrayList<>();
        List<Object> randomEntries = list(section.value("random"));
        for (int index = 0; index < randomEntries.size(); index++) {
            Section entry = Section.of(randomEntries.get(index));
            String entryPath = path + ".random[" + (index + 1) + "]";
            int weight = entry.integer("weight", 1);
            if (weight < 1) {
                throw new ConfigException(entryPath + ".weight: " + entry.value("weight")
                        + " is not a whole number of 1 or more.");
            }
            random.add(new Reward.WeightedReward(weight, reward(entry, entryPath)));
        }
        return new Reward(
                section.strings("commands"),
                section.string("message", ""),
                section.string("broadcast", ""),
                section.string("sound", ""),
                section.string("title", ""),
                section.string("subtitle", ""),
                section.string("actionbar", ""),
                chance,
                random);
    }

    // Only a list holds extras. Inside a chance entry, "chance" is the number itself.
    private static List<Object> list(Object value) {
        return value instanceof List<?> items ? new ArrayList<>(items) : List.of();
    }

    private static double probability(Object value, String path) {
        double parsed;
        if (value instanceof Number number) {
            parsed = number.doubleValue();
        } else {
            String text = value == null ? "" : String.valueOf(value).trim();
            try {
                parsed = text.endsWith("%")
                        ? Double.parseDouble(text.substring(0, text.length() - 1).trim()) / 100.0
                        : Double.parseDouble(text);
            } catch (NumberFormatException notANumber) {
                throw new ConfigException(path + ": \"" + text + "\" is not a chance. Write a number between"
                        + " 0 and 1, like 0.25, or a percentage like \"25%\".");
            }
        }
        if (parsed < 0 || parsed > 1 || Double.isNaN(parsed)) {
            throw new ConfigException(path + ": " + value + " is not between 0 and 1 (or 0% and 100%).");
        }
        return parsed;
    }

    private static Milestones milestones(Section section) {
        return new Milestones(
                section.bool("enabled", false),
                period(section.string("period", "MONTHLY")),
                steps(section.section("steps"), "milestones.steps"));
    }

    private static Streaks streaks(Section section) {
        return new Streaks(section.bool("enabled", false), steps(section.section("steps"), "streaks.steps"));
    }

    private static TreeMap<Integer, Reward> steps(Section steps, String path) {
        TreeMap<Integer, Reward> parsed = new TreeMap<>();
        for (String key : steps.keys()) {
            try {
                parsed.put(Integer.parseInt(key.trim()), reward(steps.section(key), path + "." + key));
            } catch (NumberFormatException ignored) {
                // non-numeric steps are skipped
            }
        }
        return parsed;
    }

    private static Reminder reminder(Section section) {
        return new Reminder(
                section.bool("enabled", false),
                section.bool("on-join", true),
                section.integer("interval-minutes", 60),
                section.integer("after-hours", 24),
                section.strings("message"));
    }

    private static Broadcasts broadcasts(Section section) {
        return new Broadcasts(section.bool("enabled", true), section.integer("cooldown-seconds", 0));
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
