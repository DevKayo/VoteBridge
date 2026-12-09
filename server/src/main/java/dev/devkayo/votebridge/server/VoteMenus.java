package dev.devkayo.votebridge.server;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.VoteService;
import dev.devkayo.votebridge.common.menu.MenuAction;
import dev.devkayo.votebridge.common.menu.MenuConfig;
import dev.devkayo.votebridge.common.menu.MenuLoader;
import dev.devkayo.votebridge.common.menu.MenuRenderer;
import dev.devkayo.votebridge.common.menu.MenuSlot;
import dev.devkayo.votebridge.common.menu.MenuState;
import dev.devkayo.votebridge.common.store.LastVotes;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import org.bukkit.entity.Player;

/** Loads menu.yml, opens the vote menu and carries out clicks. */
final class VoteMenus {

    static final String FILE = "menu.yml";

    // Delay before acting on a click: closing an inventory inside its own click event is unsafe.
    private static final long NEXT_TICK = 1L;

    private final VoteBridgePlugin plugin;
    private final BukkitPlatform platform;
    private volatile MenuConfig menu = MenuConfig.disabled();

    VoteMenus(VoteBridgePlugin plugin, BukkitPlatform platform) {
        this.plugin = plugin;
        this.platform = platform;
    }

    boolean enabled() {
        return menu.enabled();
    }

    /**
     * Reads menu.yml. Wrong values are logged with their key and replaced; only a
     * file that is not valid YAML keeps the previous menu and returns false.
     */
    boolean load() {
        Path file = plugin.getDataFolder().toPath().resolve(FILE);
        MenuLoader.Result result;
        try (InputStream defaults = plugin.getResource(FILE)) {
            result = MenuLoader.loadOrCreate(file, defaults, MenuItems::isItem);
        } catch (IOException | RuntimeException error) {
            platform.warn("menu.yml could not be read, so " + (menu.enabled() ? "the menu stays as it was"
                    : "/vote prints the chat links") + " until it is fixed: " + error.getMessage()
                    + ". Fix the line named here and run /vb reload.");
            return false;
        }
        for (String problem : result.problems()) {
            platform.warn("menu.yml: " + problem);
        }
        try {
            preview(result.menu());
        } catch (RuntimeException error) {
            platform.warn("menu.yml: the items could not be built, so /vote prints the chat links"
                    + " until it is fixed.", error);
            menu = MenuConfig.disabled();
            return false;
        }
        menu = result.menu();
        return true;
    }

    // Builds every item once, so a problem shows up in the log at load and not when a player opens the menu.
    private void preview(MenuConfig candidate) {
        if (!candidate.enabled()) {
            return;
        }
        MenuState empty = new MenuState("Steve", "", Instant.now(), new PlayerVotes(0, 0, 1), LastVotes.NEVER,
                List.of(), plugin.service().config().milestones(), plugin.service().config().voteParty(), 0,
                List.of());
        for (MenuSlot slot : MenuRenderer.render(candidate, empty)) {
            MenuItems.build(slot.look(), null);
        }
    }

    void open(Player player) {
        MenuConfig current = menu;
        VoteService service = plugin.service();
        MenuState state = MenuState.of(service, player.getName(), Instant.now(), current.topSize());
        List<MenuSlot> slots = MenuRenderer.render(current, state);
        String title = Text.render(current.title(), Map.of("player", player.getName()));
        platform.scheduling().forPlayer(player, () -> {
            VoteMenu opened = new VoteMenu(title, current.size(), slots, current.clickSound(), player);
            player.openInventory(opened.getInventory());
            playSound(player, current.openSound());
        }, 0L);
    }

    void click(Player player, VoteMenu menu, int slot) {
        MenuAction action = menu.click(slot, System.currentTimeMillis());
        if (action instanceof MenuAction.Nothing) {
            return;
        }
        playSound(player, menu.clickSound());
        platform.scheduling().forPlayer(player, () -> run(player, action), NEXT_TICK);
    }

    private void run(Player player, MenuAction action) {
        if (action instanceof MenuAction.OpenLink link) {
            player.closeInventory();
            for (MenuAction.ChatLine line : link.lines()) {
                if (line.link()) {
                    Chat.sendLink(player, line.text(), link.url(), link.hover());
                } else {
                    player.sendMessage(line.text());
                }
            }
        } else if (action instanceof MenuAction.Notice notice) {
            player.closeInventory();
            Chat.send(player, notice.message());
        } else if (action instanceof MenuAction.Claim) {
            player.closeInventory();
            VoteCommand.claim(plugin.service(), player);
        } else if (action instanceof MenuAction.Close) {
            player.closeInventory();
        } else if (action instanceof MenuAction.RunCommands commands) {
            if (commands.close()) {
                player.closeInventory();
            }
            for (String command : commands.commands()) {
                if (commands.console()) {
                    platform.runConsoleCommand(command);
                } else {
                    player.performCommand(command);
                }
            }
        }
    }

    private void playSound(Player player, String sound) {
        if (!sound.isBlank()) {
            platform.playSound(player.getName(), sound);
        }
    }
}
