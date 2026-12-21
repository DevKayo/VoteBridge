package dev.devkayo.votebridge.common.menu;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.store.LastVotes;
import dev.devkayo.votebridge.common.store.PlayerVotes;
import dev.devkayo.votebridge.common.store.TopVoter;
import org.junit.jupiter.api.Test;

class MenuRendererTest {

    private static final Instant NOW = Instant.parse("2026-12-09T12:00:00Z");

    private static final String MENU = """
            rows: 3
            filler: { material: PAPER, slots: none }
            site-defaults:
              lore-ready: ["{status}", "click"]
              lore-waiting: ["{status}"]
              message: ["Vote:", "&a{link_short}"]
            sites:
              mv: { slot: 11, site: "minecraftvote.net", name: "#{number} {site}" }
              other: { slot: 15, site: "other.net", cooldown-hours: 12 }
            items:
              stats:
                slot: 13
                lore: ["{votes}/{votes_month}", "{last_vote}", "{status}", "{milestone_lines}", "{party_lines}", "{queued_lines}"]
                milestone-lines: ["next {milestone_next} left {milestone_left} {milestone_bar}"]
                milestone-done-lines: ["done"]
                party-lines: ["party {party_votes}/{party_needed}"]
                queued-lines: ["queued {queued}"]
              top-voters:
                slot: 4
                size: 3
                lore: ["{top_lines}"]
                entry: "{rank_color}{rank}. {player} {votes}"
                rank-colors: ["&6", "&7"]
              claim: { slot: 22, name: "claim {queued}" }
              close: { slot: 26 }
            texts:
              status-ready: "ready"
              status-cooldown: "wait {time}"
              last-vote: "{time} ago"
              last-vote-never: "never"
            progress-bar: { length: 4, symbol: "|", filled: "+", empty: "-" }
            """;

    private static MenuConfig menu() {
        return MenuLoader.parse(Yaml.read(new StringReader(MENU)), name -> true).menu();
    }

    private static MenuState state(PlayerVotes votes, LastVotes last, List<String> links, int party,
            List<TopVoter> top) {
        TreeMap<Integer, Reward> steps = new TreeMap<>(Map.of(5, Reward.NONE, 10, Reward.NONE));
        return new MenuState("Notch", "[P] ", NOW, votes, last, links,
                new Milestones(true, MilestonePeriod.MONTHLY, steps), new VoteParty(true, 50, List.of(), ""),
                party, top);
    }

    @Test
    void theOwnSiteIsReadyAgainFromMidnightUtc() {
        LastVotes yesterday = new LastVotes(Instant.parse("2026-12-08T22:00:00Z"), Map.of(
                "minecraftvote.net", Instant.parse("2026-12-08T22:00:00Z"),
                "other.net", Instant.parse("2026-12-09T02:00:00Z")));
        List<String> links = List.of("https://minecraftvote.net/vote/x", "https://other.net/v");

        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu(),
                state(PlayerVotes.NONE, yesterday, links, 0, List.of())));

        assertEquals("ready", slots.get(11).look().lore().get(0));
        assertTrue(slots.get(15).look().lore().get(0).startsWith("wait "));
    }

    private static Map<Integer, MenuSlot> bySlot(List<MenuSlot> slots) {
        Map<Integer, MenuSlot> map = new TreeMap<>();
        slots.forEach(slot -> map.put(slot.slot(), slot));
        return map;
    }

    @Test
    void aNewPlayerSeesReadyButtonsAndNoClaim() {
        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu(),
                state(PlayerVotes.NONE, LastVotes.NEVER, List.of("https://minecraftvote.net/vote/x"), 0, List.of())));

        MenuSlot mv = slots.get(11);
        assertEquals("#1 minecraftvote.net", mv.look().name());
        assertEquals(List.of("ready", "click"), mv.look().lore());
        MenuAction.OpenLink link = assertInstanceOf(MenuAction.OpenLink.class, mv.action());
        assertEquals("https://minecraftvote.net/vote/x", link.url());
        assertEquals(List.of(new MenuAction.ChatLine("Vote:", false),
                new MenuAction.ChatLine(Text.color("&aminecraftvote.net/vote/x"), true)), link.lines());

        MenuSlot stats = slots.get(13);
        assertEquals(List.of("0/0", "never", "ready", "next 5 left 5 +-||||", "party 0/50"), stats.look().lore());
        assertFalse(slots.containsKey(22), "nothing queued, so no claim button");
        assertInstanceOf(MenuAction.Close.class, slots.get(26).action());
    }

    @Test
    void aSiteWithoutLinkSaysSoWhenClicked() {
        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu(),
                state(PlayerVotes.NONE, LastVotes.NEVER, List.of("https://minecraftvote.net/vote/your-server"), 0,
                        List.of())));

        MenuSlot other = slots.get(15);
        MenuAction.Notice notice = assertInstanceOf(MenuAction.Notice.class, other.action());
        assertTrue(notice.message().contains("other.net"));
        assertTrue(notice.message().startsWith("[P] "));
        assertInstanceOf(MenuAction.Notice.class, slots.get(11).action(), "the example link is not a link");
    }

    @Test
    void showsTheCooldownPerSite() {
        LastVotes last = new LastVotes(NOW.minus(Duration.ofHours(3)),
                Map.of("minecraftvote.net", NOW.minus(Duration.ofHours(3))));
        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu(), state(new PlayerVotes(7, 6, 2), last,
                List.of("https://minecraftvote.net/vote/x", "other.net/vote/x"), 49,
                List.of(new TopVoter("Notch", 6), new TopVoter("jeb_", 4), new TopVoter("Dinnerbone", 1)))));

        assertEquals(List.of("wait 12h 0m"), slots.get(11).look().lore());
        assertEquals(List.of("ready", "click"), slots.get(15).look().lore());
        assertEquals("https://other.net/vote/x",
                assertInstanceOf(MenuAction.OpenLink.class, slots.get(15).action()).url());
        assertEquals(List.of("7/6", "3h 0m ago", "ready", "next 10 left 4 +||-||", "party 49/50", "queued 2"),
                slots.get(13).look().lore());
        assertEquals(List.of(Text.color("&61. Notch 6"), Text.color("&72. jeb_ 4"), Text.color("&73. Dinnerbone 1")),
                slots.get(4).look().lore());
        assertEquals("claim 2", slots.get(22).look().name());
        assertInstanceOf(MenuAction.Claim.class, slots.get(22).action());
    }

    @Test
    void statsStatusIsTheSoonestSiteWhenAllAreOnCooldown() {
        LastVotes last = new LastVotes(NOW.minus(Duration.ofHours(1)), Map.of(
                "minecraftvote.net", NOW.minus(Duration.ofHours(1)),
                "other.net", NOW.minus(Duration.ofHours(2))));
        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu(),
                state(new PlayerVotes(10, 10, 0), last, List.of(), 0, List.of())));

        assertEquals("wait 10h 0m", slots.get(13).look().lore().get(2));
        assertEquals("done", slots.get(13).look().lore().get(3));
    }

    @Test
    void customItemsRunTheirCommandsWithThePlayerFilledIn() {
        MenuConfig menu = MenuLoader.parse(Yaml.read(new StringReader("""
                custom-items:
                  shop: { slot: 1, commands: ["/shop open {player}"], run-as: CONSOLE, close: true }
                  deco: { slot: 2 }
                """)), name -> true).menu();
        Map<Integer, MenuSlot> slots = bySlot(MenuRenderer.render(menu,
                state(PlayerVotes.NONE, LastVotes.NEVER, List.of(), 0, List.of())));

        MenuAction.RunCommands run = assertInstanceOf(MenuAction.RunCommands.class, slots.get(1).action());
        assertEquals(List.of("shop open Notch"), run.commands());
        assertTrue(run.console());
        assertTrue(run.close());
        assertInstanceOf(MenuAction.Nothing.class, slots.get(2).action());
    }

    @Test
    void matchesVoteLinksByHost() {
        List<String> links = List.of("https://www.planetminecraft.com/server/x/vote/", "https://minecraftvote.net/vote/y");

        assertEquals("https://minecraftvote.net/vote/y", MenuRenderer.matchLink("MinecraftVote.net", links));
        assertEquals(links.get(0), MenuRenderer.matchLink("planetminecraft.com", links));
        assertEquals("", MenuRenderer.matchLink("vote.net", links));
    }

    @Test
    void acceptsOnlyWebLinks() {
        assertEquals("https://a.net/x", MenuRenderer.normalizeLink("a.net/x"));
        assertEquals("http://a.net", MenuRenderer.normalizeLink("http://a.net"));
        assertEquals("", MenuRenderer.normalizeLink("javascript:alert(1)"));
        assertEquals("", MenuRenderer.normalizeLink("ftp://a.net"));
        assertEquals("", MenuRenderer.normalizeLink("https://exa mple.net"));
        assertEquals("a.net/vote/x", MenuRenderer.shortLink("https://www.a.net/vote/x/"));
    }

    @Test
    void formatsDurationsWithTheLargestUnit() {
        TimeFormat time = TimeFormat.defaults();

        assertEquals("1d 2h", time.format(Duration.ofHours(26).plusMinutes(5)));
        assertEquals("3h 12m", time.format(Duration.ofMinutes(192)));
        assertEquals("5m", time.format(Duration.ofSeconds(330)));
        assertEquals("42s", time.format(Duration.ofSeconds(42)));
        assertEquals("0s", time.format(Duration.ofSeconds(-5)));
    }

    @Test
    void drawsProgressBars() {
        ProgressBar bar = new ProgressBar(5, "|", "a", "b");

        assertEquals("a||b|||", bar.render(2, 5));
        assertEquals("a|||||b", bar.render(9, 5));
        assertEquals("a|||||b", bar.render(0, 0));
        assertEquals(40, ProgressBar.percent(2, 5));
    }
}
