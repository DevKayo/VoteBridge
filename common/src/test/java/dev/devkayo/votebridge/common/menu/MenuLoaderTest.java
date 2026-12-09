package dev.devkayo.votebridge.common.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import dev.devkayo.votebridge.common.config.Section;
import dev.devkayo.votebridge.common.config.Yaml;
import org.junit.jupiter.api.Test;

class MenuLoaderTest {

    private static final Predicate<String> ITEMS =
            Set.of("PAPER", "GRASS_BLOCK", "GRAY_STAINED_GLASS_PANE", "BARRIER", "CHEST")::contains;

    private static MenuLoader.Result parse(String yaml) {
        Section root = Yaml.read(new StringReader(yaml));
        return MenuLoader.parse(root, ITEMS);
    }

    @Test
    void anEmptyFileGivesAnEnabledMenuWithDefaults() {
        MenuLoader.Result result = parse("{}");

        MenuConfig menu = result.menu();
        assertTrue(menu.enabled());
        assertEquals(4, menu.rows());
        assertEquals(36, menu.size());
        assertTrue(menu.sites().isEmpty());
        assertTrue(menu.stats().isEmpty());
        assertEquals(22, menu.filler().orElseThrow().slots().size(), "border of a 4 row menu");
        assertEquals(MenuTexts.defaults(), menu.texts());
        assertTrue(result.problems().isEmpty());
    }

    @Test
    void readsASiteButtonAndFillsInSiteDefaults() {
        MenuLoader.Result result = parse("""
                site-defaults:
                  cooldown-hours: 12
                  lore-ready: ["ready"]
                  lore-waiting: ["waiting"]
                  message: ["{link}"]
                sites:
                  mv:
                    slot: 13
                    material: grass_block
                    site: "minecraftvote.net"
                    name: "&aMV"
                  other:
                    slot: 14
                    site: "other.net"
                    cooldown-hours: 6
                    message: ["own"]
                """);

        List<SiteButton> sites = result.menu().sites();
        assertEquals(2, sites.size());
        SiteButton mv = sites.get(0);
        assertEquals("GRASS_BLOCK", mv.look().material());
        assertEquals(12, mv.cooldownHours());
        assertEquals(List.of("ready"), mv.loreReady());
        assertEquals(List.of("{link}"), mv.message());
        assertEquals("", mv.link());
        SiteButton other = sites.get(1);
        assertEquals("PAPER", other.look().material());
        assertEquals(6, other.cooldownHours());
        assertEquals(List.of("own"), other.message());
        assertTrue(result.problems().isEmpty(), result.problems().toString());
    }

    @Test
    void reportsAnUnknownMaterialWithItsKeyAndFallsBack() {
        MenuLoader.Result result = parse("""
                sites:
                  mv: { slot: 13, site: "minecraftvote.net", material: EMERALDD }
                filler: { material: NOPE_PANE }
                """);

        assertEquals("PAPER", result.menu().sites().get(0).look().material());
        assertEquals("GRAY_STAINED_GLASS_PANE", result.menu().filler().orElseThrow().look().material());
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("sites.mv.material: \"EMERALDD\"")));
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("filler.material:")));
    }

    @Test
    void clampsRowsAndCooldownAndLeavesOutItemsOutsideTheMenu() {
        MenuLoader.Result result = parse("""
                rows: 9
                sites:
                  inside: { slot: 53, site: "a.net", cooldown-hours: 5000 }
                  outside: { slot: 54, site: "b.net" }
                  noslot: { site: "c.net" }
                items:
                  close: { slot: "x" }
                """);

        MenuConfig menu = result.menu();
        assertEquals(6, menu.rows());
        assertEquals(1, menu.sites().size());
        assertEquals(MenuLoader.MAX_COOLDOWN_HOURS, menu.sites().get(0).cooldownHours());
        assertTrue(menu.close().isEmpty());
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("rows: 9")));
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("sites.outside.slot: 54")));
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("sites.noslot.slot is missing")));
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("items.close.slot: x")));
    }

    @Test
    void skipsDisabledItemsWithoutComplaint() {
        MenuLoader.Result result = parse("""
                enabled: false
                sites:
                  mv: { enabled: false, slot: 13, site: "minecraftvote.net" }
                items:
                  stats: { enabled: false, slot: 22 }
                  close: { enabled: false, slot: 31 }
                custom-items:
                  deco: { enabled: false, slots: [0] }
                filler: { material: AIR }
                """);

        MenuConfig menu = result.menu();
        assertFalse(menu.enabled());
        assertTrue(menu.sites().isEmpty());
        assertTrue(menu.stats().isEmpty());
        assertTrue(menu.close().isEmpty());
        assertTrue(menu.custom().isEmpty());
        assertTrue(menu.filler().isEmpty());
        assertTrue(result.problems().isEmpty(), result.problems().toString());
    }

    @Test
    void readsSlotListsRangesAndRunAs() {
        MenuLoader.Result result = parse("""
                rows: 3
                custom-items:
                  shop:
                    slots: [0, "2-4", "40", "9-x"]
                    commands: ["/shop {player}"]
                    run-as: console
                  bad:
                    slot: 1
                    run-as: ADMIN
                """);

        List<CustomItem> custom = result.menu().custom();
        assertEquals(List.of(0, 2, 3, 4), custom.get(0).item().slots());
        assertTrue(custom.get(0).console());
        assertFalse(custom.get(1).console());
        assertEquals(3, result.problems().size(), result.problems().toString());
    }

    @Test
    void warnsAboutMisspelledKeys() {
        MenuLoader.Result result = parse("""
                titel: "x"
                items:
                  close: { slot: 1, materail: BARRIER }
                """);

        assertTrue(result.problems().contains("titel is not a known setting and is ignored. Check the spelling."));
        assertTrue(result.problems().stream().anyMatch(line -> line.startsWith("items.close.materail")));
    }

    @Test
    void readsTextsTimeAndBar() {
        MenuLoader.Result result = parse("""
                texts: { status-ready: "go" }
                time: { hours: "{hours} hours" }
                progress-bar: { length: 99, symbol: "|" }
                """);

        MenuTexts texts = result.menu().texts();
        assertEquals("go", texts.statusReady());
        assertEquals("{hours} hours", texts.time().hours());
        assertEquals("{minutes}m", texts.time().minutes());
        assertEquals(ProgressBar.MAX_LENGTH, texts.bar().length());
        assertEquals("|", texts.bar().symbol());
        assertEquals(1, result.problems().size());
    }
}
