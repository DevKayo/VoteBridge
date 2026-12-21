package dev.devkayo.votebridge.common.menu;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import dev.devkayo.votebridge.common.Text;
import dev.devkayo.votebridge.common.config.MilestonePeriod;
import dev.devkayo.votebridge.common.config.Milestones;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.VoteParty;
import dev.devkayo.votebridge.common.store.TopVoter;

/** Turns the menu config and a player's numbers into the items of one opened menu. */
public final class MenuRenderer {

    private static final Duration FALLBACK_COOLDOWN = Duration.ofHours(24);

    /** Lets everyone vote again from 00:00 UTC instead of 24 hours after the last vote. */
    private static final String DAILY_RESET_SITE = "minecraftvote.net";

    private final MenuConfig menu;
    private final MenuState state;
    private final MenuTexts texts;
    private final Map<String, String> values = new HashMap<>();
    private final Map<String, List<String>> blocks = new HashMap<>();

    private MenuRenderer(MenuConfig menu, MenuState state) {
        this.menu = menu;
        this.state = state;
        this.texts = menu.texts();
    }

    /** The filled slots, sorted by slot. Later layers win: filler, custom items, then the rest. */
    public static List<MenuSlot> render(MenuConfig menu, MenuState state) {
        return new MenuRenderer(menu, state).render();
    }

    private List<MenuSlot> render() {
        fillValues();
        Map<Integer, MenuSlot> slots = new TreeMap<>();
        menu.filler().ifPresent(filler -> place(slots, filler.slots(), look(filler.look(), values),
                MenuAction.NONE));
        for (CustomItem custom : menu.custom()) {
            MenuAction action = custom.commands().isEmpty() && !custom.close()
                    ? MenuAction.NONE
                    : new MenuAction.RunCommands(custom.console(), commands(custom.commands()), custom.close());
            place(slots, custom.item().slots(), look(custom.item().look(), values), action);
        }
        for (int index = 0; index < menu.sites().size(); index++) {
            site(slots, menu.sites().get(index), index + 1);
        }
        menu.top().ifPresent(top -> top(slots, top));
        menu.stats().ifPresent(stats -> {
            blocks.put("milestone_lines", milestoneBlock(stats));
            blocks.put("party_lines", state.party().enabled() ? stats.partyLines() : List.of());
            blocks.put("queued_lines", state.votes().queued() > 0 ? stats.queuedLines() : List.of());
            place(slots, List.of(stats.slot()), look(stats.look(), values), MenuAction.NONE);
            blocks.clear();
        });
        if (state.votes().queued() > 0) {
            menu.claim().ifPresent(claim -> place(slots, claim.slots(), look(claim.look(), values),
                    new MenuAction.Claim()));
        }
        menu.close().ifPresent(close -> place(slots, close.slots(), look(close.look(), values),
                new MenuAction.Close()));
        return new ArrayList<>(slots.values());
    }

    private void fillValues() {
        values.put("player", state.player());
        values.put("prefix", state.prefix());
        values.put("votes", String.valueOf(state.votes().total()));
        values.put("votes_month", String.valueOf(state.votes().month()));
        values.put("queued", String.valueOf(state.votes().queued()));
        values.put("streak", String.valueOf(state.votes().streak()));
        values.put("last_vote", lastVote(state.last().last()));
        values.put("status", overallStatus());

        Milestones milestones = state.milestones();
        int count = milestones.period() == MilestonePeriod.TOTAL ? state.votes().total() : state.votes().month();
        Integer next = milestones.enabled() ? milestones.steps().higherKey(count) : null;
        values.put("milestone_votes", String.valueOf(count));
        values.put("milestone_next", next == null ? "-" : String.valueOf(next));
        values.put("milestone_left", next == null ? "0" : String.valueOf(next - count));
        values.put("milestone_bar", texts.bar().render(count, next == null ? 0 : next));
        values.put("milestone_percent", String.valueOf(ProgressBar.percent(count, next == null ? 0 : next)));

        VoteParty party = state.party();
        int needed = party.votesNeeded();
        values.put("party_votes", String.valueOf(state.partyVotes()));
        values.put("party_needed", String.valueOf(needed));
        values.put("party_left", String.valueOf(Math.max(0, needed - state.partyVotes())));
        values.put("party_bar", texts.bar().render(state.partyVotes(), needed));
        values.put("party_percent", String.valueOf(ProgressBar.percent(state.partyVotes(), needed)));
    }

    private List<String> milestoneBlock(StatsItem stats) {
        Milestones milestones = state.milestones();
        if (!milestones.enabled() || milestones.steps().isEmpty()) {
            return List.of();
        }
        return "-".equals(values.get("milestone_next")) ? stats.milestoneDoneLines() : stats.milestoneLines();
    }

    private void site(Map<Integer, MenuSlot> slots, SiteButton button, int number) {
        String link = normalizeLink(button.link().isEmpty() || PluginConfig.isPlaceholderVoteLink(button.link())
                ? matchLink(button.site(), state.voteLinks())
                : button.link());
        Instant last = state.last().site(button.site());
        Duration left = remaining(button);
        boolean ready = !link.isEmpty() && left.isZero();

        Map<String, String> site = new HashMap<>(values);
        site.put("site", button.site());
        site.put("link", link);
        site.put("link_short", shortLink(link));
        site.put("number", String.valueOf(number));
        site.put("cooldown", left.isZero() ? "" : texts.time().format(left));
        site.put("last_vote", lastVote(last));
        site.put("status", link.isEmpty() ? Text.color(texts.statusNoLink()) : status(left));

        List<String> lore = new ArrayList<>(button.look().lore());
        lore.addAll(ready ? button.loreReady() : button.loreWaiting());
        ItemLook look = look(button.look().withText(button.look().name(), lore), site);

        MenuAction action;
        if (link.isEmpty()) {
            action = new MenuAction.Notice(Text.render(texts.noLink(), site));
        } else {
            List<MenuAction.ChatLine> lines = new ArrayList<>();
            for (String line : button.message()) {
                lines.add(new MenuAction.ChatLine(Text.render(line, site), line.contains("{link")));
            }
            action = new MenuAction.OpenLink(link, Text.render(texts.linkHover(), site), lines);
        }
        place(slots, List.of(button.slot()), look, action);
    }

    private void top(Map<Integer, MenuSlot> slots, TopItem top) {
        List<String> entries = new ArrayList<>();
        List<TopVoter> voters = state.top();
        for (int rank = 1; rank <= voters.size(); rank++) {
            TopVoter voter = voters.get(rank - 1);
            Map<String, String> entry = new HashMap<>(values);
            entry.put("rank", String.valueOf(rank));
            entry.put("rank_color", top.rankColor(rank));
            entry.put("player", voter.name());
            entry.put("votes", String.valueOf(voter.votes()));
            entries.add(Text.fill(top.entry(), entry));
        }
        if (entries.isEmpty() && !top.empty().isEmpty()) {
            entries.add(top.empty());
        }
        blocks.put("top_lines", entries);
        place(slots, List.of(top.slot()), look(top.look(), values), MenuAction.NONE);
        blocks.clear();
    }

    private ItemLook look(ItemLook look, Map<String, String> with) {
        List<String> lore = new ArrayList<>();
        for (String line : look.lore()) {
            List<String> block = blockFor(line);
            if (block == null) {
                lore.add(Text.render(line, with));
            } else {
                block.forEach(blockLine -> lore.add(Text.render(blockLine, with)));
            }
        }
        return look.withText(Text.render(look.name(), with), lore);
    }

    private List<String> blockFor(String line) {
        String trimmed = line.trim();
        if (trimmed.length() < 3 || trimmed.charAt(0) != '{' || trimmed.charAt(trimmed.length() - 1) != '}') {
            return null;
        }
        return blocks.get(trimmed.substring(1, trimmed.length() - 1));
    }

    private List<String> commands(List<String> commands) {
        List<String> filled = new ArrayList<>(commands.size());
        for (String command : commands) {
            String text = Text.fill(command, values).trim();
            filled.add(text.startsWith("/") ? text.substring(1) : text);
        }
        return filled;
    }

    private String overallStatus() {
        if (menu.sites().isEmpty()) {
            return status(remaining(state.last().last(), FALLBACK_COOLDOWN));
        }
        Duration soonest = null;
        for (SiteButton button : menu.sites()) {
            Duration left = remaining(button);
            if (soonest == null || left.compareTo(soonest) < 0) {
                soonest = left;
            }
        }
        return status(soonest);
    }

    private String status(Duration left) {
        return left.isZero()
                ? Text.color(texts.statusReady())
                : Text.render(texts.statusCooldown(), Map.of("time", texts.time().format(left)));
    }

    private String lastVote(Instant last) {
        if (last == null) {
            return Text.color(texts.lastVoteNever());
        }
        Duration ago = Duration.between(last, state.now());
        Duration shown = ago.isNegative() ? Duration.ZERO : ago;
        return Text.render(texts.lastVote(), Map.of("time", texts.time().format(shown)));
    }

    private Duration remaining(SiteButton button) {
        Instant last = state.last().site(button.site());
        Duration cooldown = Duration.ofHours(button.cooldownHours());
        if (last != null && cooldown.equals(FALLBACK_COOLDOWN)
                && DAILY_RESET_SITE.equalsIgnoreCase(button.site().trim())) {
            Instant reset = last.truncatedTo(ChronoUnit.DAYS).plus(1, ChronoUnit.DAYS);
            return remaining(last, Duration.between(last, reset));
        }
        return remaining(last, cooldown);
    }

    private Duration remaining(Instant last, Duration cooldown) {
        if (last == null) {
            return Duration.ZERO;
        }
        Duration left = Duration.between(state.now(), last.plus(cooldown));
        return left.isNegative() ? Duration.ZERO : left;
    }

    private static void place(Map<Integer, MenuSlot> slots, List<Integer> at, ItemLook look, MenuAction action) {
        for (int slot : at) {
            slots.put(slot, new MenuSlot(slot, look, action));
        }
    }

    /** The vote-links entry whose host is the site or a subdomain of it, or empty. */
    static String matchLink(String site, List<String> links) {
        String wanted = site.trim().toLowerCase(Locale.ROOT);
        for (String link : links) {
            String host = host(normalizeLink(link));
            if (!host.isEmpty() && (host.equals(wanted) || host.endsWith("." + wanted))) {
                return link;
            }
        }
        return "";
    }

    /** An http(s) URL with a host, https added if the scheme is missing, or empty if it is not one. */
    public static String normalizeLink(String link) {
        String text = link == null ? "" : link.trim();
        if (text.isEmpty() || PluginConfig.isPlaceholderVoteLink(text)) {
            return "";
        }
        if (!text.contains("://")) {
            text = "https://" + text;
        }
        try {
            URI uri = new URI(text);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            if ((scheme.equals("https") || scheme.equals("http")) && uri.getHost() != null) {
                return text;
            }
        } catch (URISyntaxException malformed) {
            return "";
        }
        return "";
    }

    public static String shortLink(String link) {
        String text = link.replaceFirst("^[a-zA-Z]+://", "");
        if (text.startsWith("www.")) {
            text = text.substring(4);
        }
        return text.endsWith("/") ? text.substring(0, text.length() - 1) : text;
    }

    private static String host(String link) {
        try {
            String host = new URI(link).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException malformed) {
            return "";
        }
    }
}
