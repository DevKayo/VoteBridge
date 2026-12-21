package dev.devkayo.votebridge.server;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.config.ConfigFile;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.VotifierMode;
import dev.devkayo.votebridge.common.menu.ItemLook;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;

/**
 * The admin window of {@code /vb}: status at a glance, the reward, vote links,
 * the MinecraftVote.net key and the main switches, without touching config.yml.
 * Changes are written into the file in place (comments stay) and applied at once.
 */
final class AdminGui {

    private static final Pattern LINK = Pattern.compile("https://[^\\s\"\\\\]{4,190}");
    private static final Pattern KEY = Pattern.compile("[A-Za-z0-9_-]{16,128}");
    private static final int MAX_COMMAND = 200;
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16, 19, 20, 21, 22, 23, 24, 25};
    private static final int MAX_COMMANDS = SLOTS.length;
    private static final String ADMIN = "votebridge.admin";
    /** Long enough to type a command; afterwards a line is ordinary chat again. */
    private static final long PROMPT_MILLIS = 120_000L;
    /** Longer, because a key pasted too late would show up in public chat. */
    private static final long KEY_PROMPT_MILLIS = 900_000L;
    private static final String FRESH_REMINDER = """

            reminder:
              enabled: %s
              message:
                - "{prefix}You can vote and support the server! &7(/vote)"
            """;

    private record Prompt(Consumer<String> accept, long until) {
    }

    private final VoteBridgePlugin plugin;
    private final Scheduling scheduling;
    private final Map<UUID, Prompt> prompts = new ConcurrentHashMap<>();

    AdminGui(VoteBridgePlugin plugin, Scheduling scheduling) {
        this.plugin = plugin;
        this.scheduling = scheduling;
    }

    boolean waitingForInput(Player player) {
        Prompt prompt = prompts.get(player.getUniqueId());
        return prompt != null && System.currentTimeMillis() < prompt.until();
    }

    /** Handles the chat line of a player with an open prompt. */
    void answer(Player player, String message) {
        Prompt prompt = prompts.remove(player.getUniqueId());
        if (prompt == null || !allowed(player)) {
            return;
        }
        if (AdminLang.isCancel(message)) {
            player.sendMessage(say(player, "prompt.cancelled"));
            open(player);
            return;
        }
        prompt.accept().accept(message.trim());
    }

    /**
     * Runs a click one tick later: a window must not be closed or opened inside its own click event.
     * The permission is checked again because it can be taken away while the window is open.
     */
    void click(Player player, AdminMenu menu, int slot, ClickType type) {
        scheduling.forPlayer(player, () -> {
            if (allowed(player)) {
                menu.click(slot, type, System.currentTimeMillis());
            } else {
                player.closeInventory();
            }
        }, 1L);
    }

    private static boolean allowed(Player player) {
        return player.hasPermission(ADMIN);
    }

    void forget(Player player) {
        prompts.remove(player.getUniqueId());
    }

    // ---- windows -----------------------------------------------------------------------------

    private static final String BAR = "&#FF00EE| &f";

    /** A chat line with the prefix from config.yml, like every other message of the plugin. */
    private String say(Player player, String key) {
        return AdminLang.say(plugin.service().config().messages().prefix(), player, key);
    }

    private static String t(Player player, String key, String... pairs) {
        return AdminLang.text(player, key, pairs);
    }

    private static String line(String text) {
        return Text.color(BAR + text);
    }

    private static String sub(String text) {
        return Text.color("&#FF00EE| &7" + text);
    }

    private static String head(String text) {
        return Text.color("&#FF00EE" + text);
    }

    void open(Player player) {
        forget(player);
        PluginConfig config = plugin.service().config();
        List<String> commands = config.defaultReward().commands();
        String listeningText = plugin.votifierStatus().getOrDefault("votifier-label-listening", "");
        boolean site = config.site().usable();
        VotifierMode mode = plugin.votifierMode();
        boolean listening = switch (mode) {
            case NUVOTIFIER -> true;
            // Votes come from the site API, or from a proxy: it has sent its numbers once the secrets match.
            case OFF -> site || plugin.service().store().networkVotes() >= 0;
            default -> !listeningText.isEmpty() && !listeningText.startsWith("no");
        };
        boolean link = !config.shownVoteLinks().isEmpty();
        boolean hasCommands = !commands.isEmpty();
        boolean ready = listening && hasCommands && link;
        String port = String.valueOf(config.votifier().port());

        AdminMenu menu = new AdminMenu(t(player, "title"), 3);

        List<String> status = new ArrayList<>();
        status.add(t(player, "tag"));
        status.add("");
        status.add(t(player, ready ? "status.ready" : "status.todo"));
        status.add("");
        status.add(head(t(player, "info")));
        status.add(check(player, listening, t(player, "check.votifier")
                + (mode == VotifierMode.SELF ? " &8(" + port + ")" : ""), false));
        status.add(check(player, hasCommands, t(player, "check.reward"), false));
        status.add(check(player, link, t(player, "check.link"), false));
        status.add(check(player, site, t(player, "check.site") + " &8" + t(player, "check.optional"), true));
        status.add("");
        status.add(Text.color("&#FCD05C" + t(player, "next")));
        String next = !listening ? t(player, mode == VotifierMode.OFF ? "next.proxy" : "next.votifier", "port", port)
                : !hasCommands ? t(player, "next.reward")
                : !link ? t(player, "next.link") : t(player, "next.done");
        status.add(Text.color("&#FCD05C| &f" + next));
        menu.set(10, item("GLOBE_BANNER_PATTERN", t(player, "status.name"), status, ready));

        List<String> reward = new ArrayList<>();
        reward.add(t(player, "reward.tag"));
        reward.add("");
        reward.add(head(t(player, "info")));
        reward.add(line(t(player, "reward.what")));
        reward.addAll(ownRewards(player, config));
        reward.add("");
        reward.add(head(t(player, "now")));
        if (commands.isEmpty()) {
            reward.add(line(t(player, "reward.none")));
        } else {
            reward.add(line(t(player, "reward.cmds") + ": &#FF00EE" + commands.size()));
            for (int index = 0; index < commands.size() && index < 3; index++) {
                reward.add(sub(shorten(commands.get(index))));
            }
            if (commands.size() > 3) {
                reward.add(sub(t(player, "reward.more", "n", String.valueOf(commands.size() - 3))));
            }
        }
        reward.add("");
        reward.add(t(player, "click.edit"));
        menu.set(12, item("DIAMOND", t(player, "reward.name"), reward, false), click -> reward(player));

        List<String> links = new ArrayList<>();
        links.add(t(player, "link.tag"));
        links.add("");
        links.add(head(t(player, "info")));
        links.add(line(t(player, "link.what")));
        links.add(line(t(player, "link.shown")));
        links.add("");
        links.add(head(t(player, "now")));
        links.add(link ? line(shorten(config.shownVoteLinks().get(0))
                + (config.shownVoteLinks().size() > 1 ? " &7(+" + (config.shownVoteLinks().size() - 1) + ")" : ""))
                : line(t(player, "link.none")));
        links.add("");
        links.add(t(player, "click.link"));
        menu.set(13, item("PAPER", t(player, "link.name"), links, false),
                click -> ask(player, "prompt.link", text -> saveLink(player, text)));

        List<String> siteLore = new ArrayList<>();
        siteLore.add(t(player, "site.tag"));
        siteLore.add("");
        siteLore.add(head(t(player, "info")));
        siteLore.add(line(t(player, "site.what")));
        siteLore.add(line(t(player, "site.benefit1")));
        siteLore.add(line(t(player, "site.benefit2")));
        siteLore.add("");
        siteLore.add(head(t(player, "now")));
        siteLore.add(line(site ? t(player, "site.ok") : t(player, "site.off")));
        siteLore.add("");
        siteLore.add(t(player, "click.key"));
        menu.set(14, item("TRIPWIRE_HOOK", t(player, "site.name"), siteLore, site),
                click -> ask(player, "prompt.key", text -> saveKey(player, text), KEY_PROMPT_MILLIS));

        List<String> votifier = new ArrayList<>();
        votifier.add(t(player, "votifier.tag"));
        votifier.add("");
        votifier.add(head(t(player, "info")));
        votifier.add(line(t(player, "votifier.what")));
        votifier.add("");
        votifier.add(head(t(player, "now")));
        votifier.add(line(t(player, "votifier.address") + ": &#FF00EE" + t(player, "votifier.address.v")));
        votifier.add(line(t(player, "votifier.port") + ": &#FF00EE" + port));
        votifier.add(line(t(player, "votifier.token") + ": "
                + t(player, config.votifier().tokenSet() ? "votifier.token.set" : "votifier.token.none")));
        votifier.add("");
        votifier.add(t(player, "click.details"));
        menu.set(15, item("ENDER_EYE", t(player, "votifier.name"), votifier, false), click -> details(player));

        List<String> test = new ArrayList<>();
        test.add(t(player, "test.tag"));
        test.add("");
        test.add(head(t(player, "info")));
        test.add(line(t(player, "test.what")));
        test.add(line(t(player, "test.pays")));
        test.add("");
        test.add(t(player, "click.test"));
        menu.set(16, item("EMERALD", t(player, "test.name"), test, false), click -> {
            player.closeInventory();
            plugin.service().acceptTest(player.getName(), "test");
            player.sendMessage(say(player, "tested"));
        });

        menu.set(20, toggle(player, "broadcast.name", "broadcast.what", config.broadcasts().enabled()),
                click -> change(player, text -> ConfigFile.setBoolean(text, "broadcasts", "enabled",
                        !config.broadcasts().enabled(), "\nbroadcasts:\n  enabled: "
                                + !config.broadcasts().enabled() + "\n"), false));
        menu.set(22, item("COMPARATOR", t(player, "reload.name"), List.of(t(player, "tag"), "",
                head(t(player, "info")), line(t(player, "reload.what")), line(t(player, "help3")),
                line(t(player, "help4")), "", t(player, "click.reload")), false),
                click -> {
                    boolean ok = plugin.reload() & plugin.reloadMenu();
                    player.sendMessage(say(player, ok ? "reloaded" : "reload.failed"));
                    open(player);
                });
        menu.set(24, toggle(player, "reminder.name", "reminder.what", config.reminder().enabled()),
                click -> change(player, text -> ConfigFile.setBoolean(text, "reminder", "enabled",
                        !config.reminder().enabled(),
                        FRESH_REMINDER.formatted(!config.reminder().enabled())), false));
        menu.open(player);
    }

    /** The sites whose own entry under rewards.sites replaces the reward set here. */
    private static List<String> ownRewards(Player player, PluginConfig config) {
        if (config.siteRewards().isEmpty()) {
            return List.of();
        }
        List<String> lines = new ArrayList<>();
        lines.add(line("&#FCD05C" + t(player, "reward.own")));
        config.siteRewards().keySet().stream().limit(3).forEach(site -> lines.add(sub(shorten(site))));
        return lines;
    }

    private static String check(Player player, boolean ok, String label, boolean optional) {
        String mark = ok ? "&a✔ " : optional ? "&7○ " : "&c✗ ";
        return Text.color(BAR.replace("&f", "") + mark + (ok ? "&f" : "&7") + label);
    }

    private static String shorten(String text) {
        return text.length() > 38 ? text.substring(0, 37) + "…" : text;
    }

    private void reward(Player player) {
        forget(player);
        PluginConfig config = plugin.service().config();
        List<String> commands = config.defaultReward().commands();
        AdminMenu menu = new AdminMenu(t(player, "title.reward"), 5);

        if (commands.isEmpty()) {
            menu.set(13, item("PAPER", t(player, "reward.empty"), List.of(t(player, "reward.tag"), "",
                    line(t(player, "reward.empty.lore")), line(t(player, "reward.empty.lore2"))), false));
        }
        for (int index = 0; index < commands.size() && index < MAX_COMMANDS; index++) {
            String command = commands.get(index);
            menu.set(SLOTS[index], item("PAPER", "§f" + shorten(command),
                    List.of(t(player, "reward.cmd.tag"), "", head(t(player, "info")),
                            line(t(player, "reward.cmd.runs")),
                            line(t(player, "reward.cmd.order", "n", String.valueOf(index + 1))), "",
                            t(player, "reward.remove")), false), click -> {
                                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                                    changeReward(player, now -> now.remove(command));
                                }
                            });
        }

        menu.set(37, item("ARROW", t(player, "back"), List.of(t(player, "back.lore")), false), click -> open(player));
        presetButton(menu, player, 39, "1 Diamond", "give {player} diamond 1");
        menu.set(40, item("LIME_DYE", t(player, "reward.add"), List.of(t(player, "reward.tag"), "",
                head(t(player, "info")), line(t(player, "reward.add.what")),
                line(t(player, "reward.add.example") + ": &#FF00EEgive {player} diamond 3"),
                line(t(player, "reward.add.player")), line(t(player, "reward.help3")), "",
                t(player, "click.add")), false),
                click -> ask(player, "prompt.command", text -> {
                    String command = text.startsWith("/") ? text.substring(1) : text;
                    if (command.isBlank() || command.length() > MAX_COMMAND) {
                        reject(player, "prompt.bad.command");
                        return;
                    }
                    addReward(player, command);
                }));
        presetButton(menu, player, 41, "5 Emeralds", "give {player} emerald 5");

        String message = config.defaultReward().message();
        menu.set(43, item("OAK_SIGN", t(player, "reward.msg.name"), List.of(t(player, "reward.tag"), "",
                head(t(player, "info")), line(t(player, "reward.msg.what")), "", head(t(player, "now")),
                line(message.isEmpty() ? t(player, "reward.msg.none") : shorten(Text.strip(message)))), false));
        menu.open(player);
    }

    private void presetButton(AdminMenu menu, Player player, int slot, String what, String command) {
        menu.set(slot, item("LIME_DYE", t(player, "reward.preset", "what", what), List.of(t(player, "reward.tag"), "",
                head(t(player, "info")), line(t(player, "reward.preset.what")), sub(command), "",
                t(player, "click.preset")), false), click -> addReward(player, command));
    }

    private void details(Player player) {
        PluginConfig config = plugin.service().config();
        player.closeInventory();
        player.sendMessage(say(player, "details.header"));
        player.sendMessage(AdminLang.text(player, "details.line", "label", "Port",
                "value", String.valueOf(config.votifier().port())));
        player.sendMessage(AdminLang.text(player, "details.line", "label", "Mode",
                "value", plugin.votifierStatus().getOrDefault("votifier-label-mode", "?")));
        if (config.votifier().tokenSet()) {
            BaseComponent[] copy = TextComponent.fromLegacyText(AdminLang.text(player, "details.copy"));
            ClickEvent click = new ClickEvent(ClickEvent.Action.COPY_TO_CLIPBOARD, config.votifier().token());
            for (BaseComponent part : copy) {
                part.setClickEvent(click);
            }
            player.spigot().sendMessage(copy);
        } else {
            player.sendMessage(say(player, "details.notoken"));
        }
        player.sendMessage(say(player, "details.hint"));
    }

    // ---- changes -----------------------------------------------------------------------------

    private void ask(Player player, String key, Consumer<String> accept) {
        ask(player, key, accept, PROMPT_MILLIS);
    }

    private void ask(Player player, String key, Consumer<String> accept, long millis) {
        player.closeInventory();
        prompts.put(player.getUniqueId(), new Prompt(accept, System.currentTimeMillis() + millis));
        player.sendMessage("");
        player.sendMessage(say(player, key));
        player.sendMessage(say(player, "prompt.cancel"));
    }

    private void saveLink(Player player, String text) {
        if (!LINK.matcher(text).matches()) {
            reject(player, "prompt.bad.link");
            return;
        }
        change(player, config -> ConfigFile.addListEntry(config, "vote-links", text), false);
    }

    private void saveKey(Player player, String text) {
        if (!KEY.matcher(text).matches()) {
            reject(player, "prompt.bad.key");
            return;
        }
        change(player, config -> ConfigFile.setInBlock(config, "site", "key", text,
                "\nsite:\n  key: \"" + text + "\"\n"), false);
    }

    private void reject(Player player, String key) {
        player.sendMessage(say(player, key));
        open(player);
    }

    private void addReward(Player player, String command) {
        if (plugin.service().config().defaultReward().commands().size() >= MAX_COMMANDS) {
            player.sendMessage(say(player, "reward.full"));
            reward(player);
            return;
        }
        changeReward(player, now -> now.add(command));
    }

    private void changeReward(Player player, Consumer<List<String>> edit) {
        change(player, config -> ConfigFile.editDefaultRewardCommands(config, commands -> {
            edit.accept(commands);
            return commands;
        }), true);
    }

    /** Writes the edit into config.yml, applies it and shows the window again. */
    private void change(Player player, UnaryOperator<String> edit, boolean backToReward) {
        scheduling.async(() -> {
            boolean saved;
            try {
                ConfigFile.rewrite(plugin.configPath(), edit);
                saved = true;
            } catch (IOException | RuntimeException error) {
                plugin.getLogger().warning("The admin menu could not write config.yml: " + error.getMessage());
                saved = false;
            }
            boolean written = saved;
            scheduling.global(() -> {
                boolean ok = written && plugin.reload();
                scheduling.forPlayer(player, () -> {
                    player.sendMessage(say(player, ok ? "saved" : "failed"));
                    if (backToReward) {
                        reward(player);
                    } else {
                        open(player);
                    }
                }, 0L);
            });
        });
    }

    // ---- helpers -----------------------------------------------------------------------------

    private ItemStack toggle(Player player, String nameKey, String whatKey, boolean on) {
        return item(on ? "LIME_DYE" : "GRAY_DYE", t(player, nameKey), List.of(t(player, "tag"), "",
                head(t(player, "info")), line(t(player, whatKey)), "", head(t(player, "state")),
                line(t(player, on ? "on" : "off")), "", t(player, "click.toggle")), on);
    }

    private static ItemStack item(String material, String name, List<String> lore, boolean glow) {
        return MenuItems.build(new ItemLook(material, name, lore, glow, 0, false), null);
    }
}
