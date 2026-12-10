package dev.devkayo.votebridge.server;

import java.io.IOException;
import java.time.Instant;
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
    private static final int[] SLOTS = {10, 11, 12, 13, 14, 15, 16};
    private static final int MAX_COMMANDS = SLOTS.length;

    private final VoteBridgePlugin plugin;
    private final Scheduling scheduling;
    private final Map<UUID, Consumer<String>> prompts = new ConcurrentHashMap<>();

    AdminGui(VoteBridgePlugin plugin, Scheduling scheduling) {
        this.plugin = plugin;
        this.scheduling = scheduling;
    }

    boolean waitingForInput(Player player) {
        return prompts.containsKey(player.getUniqueId());
    }

    /** Handles the chat line of a player with an open prompt. */
    void answer(Player player, String message) {
        Consumer<String> accept = prompts.remove(player.getUniqueId());
        if (accept == null) {
            return;
        }
        if (AdminLang.isCancel(message)) {
            player.sendMessage(say(player, "prompt.cancelled"));
            open(player);
            return;
        }
        accept.accept(message.trim());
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
        PluginConfig config = plugin.service().config();
        List<String> commands = config.defaultReward().commands();
        String listeningText = plugin.votifierStatus().getOrDefault("votifier-label-listening", "");
        boolean listening = !listeningText.isEmpty() && !listeningText.startsWith("no");
        boolean link = !config.shownVoteLinks().isEmpty();
        boolean site = config.site().usable();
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
        status.add(check(player, listening, t(player, "check.votifier") + " &8(" + port + ")", false));
        status.add(check(player, hasCommands, t(player, "check.reward"), false));
        status.add(check(player, link, t(player, "check.link"), false));
        status.add(check(player, site, t(player, "check.site") + " &8" + t(player, "check.optional"), true));
        status.add("");
        status.add(Text.color("&#FCD05C" + t(player, "next")));
        String next = !listening ? t(player, "next.votifier", "port", port)
                : !hasCommands ? t(player, "next.reward")
                : !link ? t(player, "next.link") : t(player, "next.done");
        status.add(Text.color("&#FCD05C| &f" + next));
        menu.set(10, item("GLOBE_BANNER_PATTERN", t(player, "status.name"), status, ready));

        List<String> reward = new ArrayList<>();
        reward.add(t(player, "reward.tag"));
        reward.add("");
        reward.add(head(t(player, "info")));
        reward.add(line(t(player, "reward.what")));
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
                click -> ask(player, "prompt.key", text -> saveKey(player, text)));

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
            plugin.service().accept(player.getName(), "test", false, Instant.now());
            player.sendMessage(say(player, "tested"));
        });

        menu.set(20, toggle(player, "broadcast.name", "broadcast.what", config.broadcasts().enabled()),
                click -> change(player, text -> ConfigFile.setBoolean(text, "broadcasts", "enabled",
                        !plugin.service().config().broadcasts().enabled()), false));
        menu.set(22, item("COMPARATOR", t(player, "reload.name"), List.of(t(player, "tag"), "",
                head(t(player, "info")), line(t(player, "reload.what")), line(t(player, "help3")),
                line(t(player, "help4")), "", t(player, "click.reload")), false),
                click -> {
                    plugin.reload();
                    plugin.reloadMenu();
                    player.sendMessage(say(player, "reloaded"));
                    open(player);
                });
        menu.set(24, toggle(player, "reminder.name", "reminder.what", config.reminder().enabled()),
                click -> change(player, text -> ConfigFile.setBoolean(text, "reminder", "enabled",
                        !plugin.service().config().reminder().enabled()), false));
        menu.open(player);
    }

    private static String check(Player player, boolean ok, String label, boolean optional) {
        String mark = ok ? "&a✔ " : optional ? "&7○ " : "&c✗ ";
        return Text.color(BAR.replace("&f", "") + mark + (ok ? "&f" : "&7") + label);
    }

    private static String shorten(String text) {
        return text.length() > 38 ? text.substring(0, 37) + "…" : text;
    }

    private void reward(Player player) {
        PluginConfig config = plugin.service().config();
        List<String> commands = config.defaultReward().commands();
        AdminMenu menu = new AdminMenu(t(player, "title.reward"), 3);

        if (commands.isEmpty()) {
            menu.set(13, item("PAPER", t(player, "reward.empty"), List.of(t(player, "reward.tag"), "",
                    line(t(player, "reward.empty.lore")), line(t(player, "reward.empty.lore2"))), false));
        }
        for (int index = 0; index < commands.size() && index < MAX_COMMANDS; index++) {
            int position = index;
            menu.set(SLOTS[index], item("PAPER", "§f" + shorten(commands.get(index)),
                    List.of(t(player, "reward.cmd.tag"), "", head(t(player, "info")),
                            line(t(player, "reward.cmd.runs")),
                            line(t(player, "reward.cmd.order", "n", String.valueOf(index + 1))), "",
                            t(player, "reward.remove")), false), click -> {
                                if (click == ClickType.RIGHT || click == ClickType.SHIFT_RIGHT) {
                                    List<String> left = new ArrayList<>(commands);
                                    left.remove(position);
                                    changeReward(player, left);
                                }
                            });
        }

        menu.set(19, item("ARROW", t(player, "back"), List.of(t(player, "back.lore")), false), click -> open(player));
        presetButton(menu, player, 21, "1 Diamond", "give {player} diamond 1", commands);
        menu.set(22, item("LIME_DYE", t(player, "reward.add"), List.of(t(player, "reward.tag"), "",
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
                    changeReward(player, plus(commands, command));
                }));
        presetButton(menu, player, 23, "5 Emeralds", "give {player} emerald 5", commands);

        String message = config.defaultReward().message();
        menu.set(25, item("OAK_SIGN", t(player, "reward.msg.name"), List.of(t(player, "reward.tag"), "",
                head(t(player, "info")), line(t(player, "reward.msg.what")), "", head(t(player, "now")),
                line(message.isEmpty() ? t(player, "reward.msg.none") : shorten(Text.strip(message)))), false));
        menu.open(player);
    }

    private void presetButton(AdminMenu menu, Player player, int slot, String what, String command,
            List<String> commands) {
        menu.set(slot, item("LIME_DYE", t(player, "reward.preset", "what", what), List.of(t(player, "reward.tag"), "",
                head(t(player, "info")), line(t(player, "reward.preset.what")), sub(command), "",
                t(player, "click.preset")), false), click -> changeReward(player, plus(commands, command)));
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
        player.closeInventory();
        prompts.put(player.getUniqueId(), accept);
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

    private void changeReward(Player player, List<String> commands) {
        change(player, config -> ConfigFile.setDefaultRewardCommands(config, commands), true);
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
            boolean ok = saved;
            scheduling.global(() -> {
                if (ok) {
                    plugin.reload();
                }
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

    private static List<String> plus(List<String> commands, String added) {
        List<String> copy = new ArrayList<>(commands);
        if (copy.size() < MAX_COMMANDS) {
            copy.add(added);
        }
        return copy;
    }

    private ItemStack toggle(Player player, String nameKey, String whatKey, boolean on) {
        return item(on ? "LIME_DYE" : "GRAY_DYE", t(player, nameKey), List.of(t(player, "tag"), "",
                head(t(player, "info")), line(t(player, whatKey)), "", head(t(player, "state")),
                line(t(player, on ? "on" : "off")), "", t(player, "click.toggle")), on);
    }

    private static ItemStack item(String material, String name, List<String> lore, boolean glow) {
        return MenuItems.build(new ItemLook(material, name, lore, glow, 0, false), null);
    }
}
