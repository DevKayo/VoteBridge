package dev.devkayo.votebridge.common.menu;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import dev.devkayo.votebridge.common.config.Section;
import dev.devkayo.votebridge.common.config.Yaml;

/**
 * Reads menu.yml. A wrong value never stops the menu: it is reported with its
 * key and replaced by something sensible, so one typo cannot take {@code /vote}
 * away from every player.
 */
public final class MenuLoader {

    public static final int MAX_COOLDOWN_HOURS = 720;
    private static final int MAX_TOP = 10;
    private static final String FALLBACK_MATERIAL = "PAPER";
    private static final String FALLBACK_FILLER = "GRAY_STAINED_GLASS_PANE";

    private static final Set<String> ROOT_KEYS = Set.of("enabled", "title", "rows", "sounds", "filler",
            "sites", "site-defaults", "items", "custom-items", "texts", "time", "progress-bar");
    private static final Set<String> LOOK_KEYS = Set.of("enabled", "slot", "material", "name", "lore", "glow",
            "model-data", "viewer-head");
    private static final Set<String> SITE_KEYS = Set.of("site", "link", "cooldown-hours", "lore-ready",
            "lore-waiting", "message");
    private static final Set<String> STATS_KEYS = Set.of("milestone-lines", "milestone-done-lines",
            "party-lines", "queued-lines");
    private static final Set<String> TOP_KEYS = Set.of("size", "entry", "rank-colors", "empty");
    private static final Set<String> CUSTOM_KEYS = Set.of("slots", "run-as", "commands", "close");

    /** The parsed menu and what was wrong with it, one line per problem, already naming the key. */
    public record Result(MenuConfig menu, List<String> problems) {

        public Result {
            problems = List.copyOf(problems);
        }
    }

    private final Predicate<String> isItem;
    private final List<String> problems = new ArrayList<>();
    private int size;

    private MenuLoader(Predicate<String> isItem) {
        this.isItem = isItem;
    }

    /** Copies {@code defaults} to {@code file} when it does not exist yet, then reads it. */
    public static Result loadOrCreate(Path file, InputStream defaults, Predicate<String> isItem)
            throws IOException {
        if (!Files.exists(file)) {
            Files.createDirectories(file.getParent());
            try (InputStream stream = defaults) {
                Files.copy(stream, file);
            }
        }
        try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            return parse(Yaml.read(reader), isItem);
        }
    }

    /** @param isItem whether a material name exists on this server and can be shown in an inventory */
    public static Result parse(Section root, Predicate<String> isItem) {
        MenuLoader loader = new MenuLoader(isItem);
        MenuConfig menu = loader.menu(root);
        return new Result(menu, loader.problems);
    }

    private MenuConfig menu(Section root) {
        unknownKeys(root, "", ROOT_KEYS);
        int rows = number(root, "rows", "rows", 4, 1, 6);
        size = rows * MenuConfig.SLOTS_PER_ROW;
        Section sounds = root.section("sounds");
        Section items = root.section("items");
        return new MenuConfig(
                root.bool("enabled", true),
                root.string("title", "&8Vote"),
                rows,
                sounds.string("open", ""),
                sounds.string("click", ""),
                filler(root.section("filler")),
                sites(root.section("sites"), root.section("site-defaults")),
                stats(items),
                top(items),
                simple(items, "claim"),
                simple(items, "close"),
                custom(root.section("custom-items")),
                texts(root));
    }

    private Optional<MenuItem> filler(Section section) {
        String material = section.string("material", FALLBACK_FILLER).trim();
        if (isEmptyMaterial(material)) {
            return Optional.empty();
        }
        List<Integer> slots = slots(section.value("slots"), "filler.slots", "border");
        if (slots.isEmpty()) {
            return Optional.empty();
        }
        ItemLook look = new ItemLook(material(material, "filler.material", FALLBACK_FILLER),
                section.string("name", " "), List.of(), false, section.integer("model-data", 0), false);
        return Optional.of(new MenuItem(slots, look));
    }

    private List<SiteButton> sites(Section sites, Section defaults) {
        List<SiteButton> buttons = new ArrayList<>();
        int cooldownDefault = number(defaults, "cooldown-hours", "site-defaults.cooldown-hours", 24, 1,
                MAX_COOLDOWN_HOURS);
        for (String id : sites.keys()) {
            Section section = sites.section(id);
            String path = "sites." + id;
            if (!section.bool("enabled", true)) {
                continue;
            }
            unknownKeys(section, path + ".", LOOK_KEYS, SITE_KEYS);
            String site = section.string("site", "").trim();
            if (site.isEmpty()) {
                problems.add(path + ".site is missing. It has to be the service name the vote site sends,"
                        + " for example minecraftvote.net. The button is left out.");
                continue;
            }
            int slot = slot(section, path);
            if (slot < 0) {
                continue;
            }
            buttons.add(new SiteButton(id, slot, look(section, path), site, section.string("link", "").trim(),
                    number(section, "cooldown-hours", path + ".cooldown-hours", cooldownDefault, 1,
                            MAX_COOLDOWN_HOURS),
                    lines(section, defaults, "lore-ready"),
                    lines(section, defaults, "lore-waiting"),
                    lines(section, defaults, "message")));
        }
        return buttons;
    }

    private Optional<StatsItem> stats(Section items) {
        Section section = items.section("stats");
        String path = "items.stats";
        if (!items.has("stats") || !section.bool("enabled", true)) {
            return Optional.empty();
        }
        unknownKeys(section, path + ".", LOOK_KEYS, STATS_KEYS);
        int slot = slot(section, path);
        if (slot < 0) {
            return Optional.empty();
        }
        return Optional.of(new StatsItem(slot, look(section, path), section.strings("milestone-lines"),
                section.strings("milestone-done-lines"), section.strings("party-lines"),
                section.strings("queued-lines")));
    }

    private Optional<TopItem> top(Section items) {
        Section section = items.section("top-voters");
        String path = "items.top-voters";
        if (!items.has("top-voters") || !section.bool("enabled", true)) {
            return Optional.empty();
        }
        unknownKeys(section, path + ".", LOOK_KEYS, TOP_KEYS);
        int slot = slot(section, path);
        if (slot < 0) {
            return Optional.empty();
        }
        return Optional.of(new TopItem(slot, look(section, path),
                number(section, "size", path + ".size", 5, 1, MAX_TOP),
                section.string("entry", "{rank_color}#{rank} &f{player} &8- &7{votes}"),
                section.strings("rank-colors"),
                section.string("empty", "&7Nobody has voted this month yet.")));
    }

    private Optional<MenuItem> simple(Section items, String key) {
        Section section = items.section(key);
        String path = "items." + key;
        if (!items.has(key) || !section.bool("enabled", true)) {
            return Optional.empty();
        }
        unknownKeys(section, path + ".", LOOK_KEYS);
        int slot = slot(section, path);
        return slot < 0 ? Optional.empty() : Optional.of(new MenuItem(List.of(slot), look(section, path)));
    }

    private List<CustomItem> custom(Section section) {
        List<CustomItem> custom = new ArrayList<>();
        for (String id : section.keys()) {
            Section entry = section.section(id);
            String path = "custom-items." + id;
            if (!entry.bool("enabled", true)) {
                continue;
            }
            unknownKeys(entry, path + ".", LOOK_KEYS, CUSTOM_KEYS);
            List<Integer> slots = entry.has("slots")
                    ? slots(entry.value("slots"), path + ".slots", "none")
                    : singleSlot(entry, path);
            if (slots.isEmpty()) {
                continue;
            }
            custom.add(new CustomItem(new MenuItem(slots, look(entry, path)),
                    runAsConsole(entry.string("run-as", "PLAYER"), path + ".run-as"),
                    entry.strings("commands"), entry.bool("close", false)));
        }
        return custom;
    }

    private MenuTexts texts(Section root) {
        MenuTexts fallback = MenuTexts.defaults();
        Section texts = root.section("texts");
        Section time = root.section("time");
        Section bar = root.section("progress-bar");
        TimeFormat timeFallback = fallback.time();
        ProgressBar barFallback = fallback.bar();
        return new MenuTexts(
                texts.string("status-ready", fallback.statusReady()),
                texts.string("status-cooldown", fallback.statusCooldown()),
                texts.string("status-no-link", fallback.statusNoLink()),
                texts.string("last-vote", fallback.lastVote()),
                texts.string("last-vote-never", fallback.lastVoteNever()),
                texts.string("no-link", fallback.noLink()),
                texts.string("link-hover", fallback.linkHover()),
                new TimeFormat(
                        time.string("days", timeFallback.days()),
                        time.string("hours", timeFallback.hours()),
                        time.string("minutes", timeFallback.minutes()),
                        time.string("seconds", timeFallback.seconds())),
                new ProgressBar(
                        number(bar, "length", "progress-bar.length", barFallback.length(), 1,
                                ProgressBar.MAX_LENGTH),
                        bar.string("symbol", barFallback.symbol()),
                        bar.string("filled", barFallback.filled()),
                        bar.string("empty", barFallback.empty())));
    }

    private ItemLook look(Section section, String path) {
        return new ItemLook(
                material(section.string("material", FALLBACK_MATERIAL), path + ".material", FALLBACK_MATERIAL),
                section.string("name", ""),
                section.strings("lore"),
                section.bool("glow", false),
                Math.max(0, section.integer("model-data", 0)),
                section.bool("viewer-head", false));
    }

    // Site buttons share their lore and message with site-defaults unless they set their own.
    private static List<String> lines(Section own, Section defaults, String key) {
        return own.has(key) ? own.strings(key) : defaults.strings(key);
    }

    private String material(String configured, String path, String fallback) {
        String name = configured.trim().toUpperCase(Locale.ROOT).replace(' ', '_');
        if (name.startsWith("MINECRAFT:")) {
            name = name.substring("MINECRAFT:".length());
        }
        if (isItem.test(name)) {
            return name;
        }
        problems.add(path + ": \"" + configured.trim() + "\" is not an item on this server version,"
                + " so " + fallback + " is shown instead. Names are listed at"
                + " https://jd.papermc.io/paper/1.21/org/bukkit/Material.html");
        return fallback;
    }

    private static boolean isEmptyMaterial(String material) {
        String name = material.trim().toUpperCase(Locale.ROOT);
        return name.isEmpty() || "AIR".equals(name) || "EMPTY".equals(name) || "NONE".equals(name);
    }

    private int slot(Section section, String path) {
        Object value = section.value("slot");
        if (value == null) {
            problems.add(path + ".slot is missing, so the item is left out.");
            return -1;
        }
        Integer slot = asInt(value);
        if (slot == null || slot < 0 || slot >= size) {
            problems.add(path + ".slot: " + value + " is not a slot of this menu. With " + size / 9
                    + " rows the slots are 0 to " + (size - 1) + ". The item is left out.");
            return -1;
        }
        return slot;
    }

    private List<Integer> singleSlot(Section section, String path) {
        int slot = slot(section, path);
        return slot < 0 ? List.of() : List.of(slot);
    }

    /** Accepts {@code all}, {@code border}, {@code none}, or a list of numbers and ranges like {@code "9-17"}. */
    private List<Integer> slots(Object value, String path, String fallback) {
        Object spec = value == null ? fallback : value;
        TreeSet<Integer> slots = new TreeSet<>();
        if (spec instanceof List<?> list) {
            for (Object entry : list) {
                addSlots(String.valueOf(entry).trim(), slots, path);
            }
        } else {
            String keyword = String.valueOf(spec).trim().toLowerCase(Locale.ROOT);
            switch (keyword) {
                case "all" -> {
                    for (int slot = 0; slot < size; slot++) {
                        slots.add(slot);
                    }
                }
                case "border" -> slots.addAll(border());
                case "none", "" -> {
                }
                default -> addSlots(keyword, slots, path);
            }
        }
        return new ArrayList<>(slots);
    }

    private void addSlots(String entry, Set<Integer> into, String path) {
        int dash = entry.indexOf('-', 1);
        Integer from = asInt(dash < 0 ? entry : entry.substring(0, dash));
        Integer to = dash < 0 ? from : asInt(entry.substring(dash + 1));
        if (from == null || to == null || from < 0 || to >= size || from > to) {
            problems.add(path + ": \"" + entry + "\" is not a slot or range of this menu (0 to " + (size - 1)
                    + "). It is skipped.");
            return;
        }
        for (int slot = from; slot <= to; slot++) {
            into.add(slot);
        }
    }

    private List<Integer> border() {
        int rows = size / MenuConfig.SLOTS_PER_ROW;
        List<Integer> border = new ArrayList<>();
        for (int slot = 0; slot < size; slot++) {
            int row = slot / MenuConfig.SLOTS_PER_ROW;
            int column = slot % MenuConfig.SLOTS_PER_ROW;
            if (row == 0 || row == rows - 1 || column == 0 || column == MenuConfig.SLOTS_PER_ROW - 1) {
                border.add(slot);
            }
        }
        return border;
    }

    private boolean runAsConsole(String value, String path) {
        String mode = value.trim().toUpperCase(Locale.ROOT);
        if ("CONSOLE".equals(mode)) {
            return true;
        }
        if (!"PLAYER".equals(mode)) {
            problems.add(path + ": \"" + value.trim() + "\" is not PLAYER or CONSOLE. PLAYER is used.");
        }
        return false;
    }

    private int number(Section section, String key, String path, int fallback, int min, int max) {
        Object value = section.value(key);
        if (value == null) {
            return fallback;
        }
        Integer number = asInt(value);
        if (number == null) {
            problems.add(path + ": \"" + value + "\" is not a whole number. " + fallback + " is used.");
            return fallback;
        }
        if (number < min || number > max) {
            int clamped = Math.max(min, Math.min(max, number));
            problems.add(path + ": " + number + " is outside " + min + " to " + max + ". " + clamped
                    + " is used.");
            return clamped;
        }
        return number;
    }

    private static Integer asInt(Object value) {
        if (value instanceof Integer number) {
            return number;
        }
        try {
            return Integer.parseInt(String.valueOf(value).trim());
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    @SafeVarargs
    private void unknownKeys(Section section, String prefix, Set<String>... known) {
        for (String key : section.keys()) {
            boolean found = false;
            for (Set<String> set : known) {
                found |= set.contains(key);
            }
            if (!found) {
                problems.add(prefix + key + " is not a known setting and is ignored. Check the spelling.");
            }
        }
    }
}
