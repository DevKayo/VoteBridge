package dev.devkayo.votebridge.server;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.menu.MenuConfig;
import dev.devkayo.votebridge.common.menu.MenuLoader;
import org.junit.jupiter.api.Test;

class BundledMenuTest {

    @Test
    void theShippedMenuParsesWithoutProblems() throws IOException {
        InputStream stream = getClass().getClassLoader().getResourceAsStream(VoteMenus.FILE);

        MenuLoader.Result result = MenuLoader.parse(Yaml.read(stream), MenuItems::isItem);

        assertEquals(List.of(), result.problems());
        MenuConfig menu = result.menu();
        assertTrue(menu.enabled());
        assertEquals(4, menu.rows());
        assertEquals("minecraftvote.net", menu.sites().get(0).site());
        assertEquals(13, menu.sites().get(0).slot());
        assertEquals(22, menu.stats().orElseThrow().slot());
        assertTrue(menu.claim().isPresent());
        assertTrue(menu.top().isPresent());
        assertTrue(menu.close().isPresent());
    }

    @Test
    void theShippedConfigLoadsWithEveryFeatureReadable() throws IOException {
        InputStream stream = getClass().getClassLoader().getResourceAsStream("config.yml");

        PluginConfig config = ConfigLoader.parse(Yaml.read(stream));

        assertEquals(List.of("https://minecraftvote.net/vote/your-server"), config.voteLinks());
        assertEquals(0.1, config.defaultReward().chance().get(0).chance());
        assertTrue(config.permissionBonus().containsKey("votebridge.bonus.vip"));
        assertTrue(config.reminder().enabled());
        assertEquals(300, config.broadcasts().cooldownSeconds());
        assertEquals(2, config.milestones().steps().size());
        assertEquals(2, config.streaks().steps().size());
        for (String key : List.of("links-hover", "players-only", "menu-reload-failed", "claimed")) {
            assertTrue(config.messages().texts().containsKey(key), key);
        }
    }
}
