package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.reward.RewardAction;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import org.junit.jupiter.api.Test;

class RewardResolutionTest {

    private static final Reward DEFAULT =
            new Reward(List.of("give {player} diamond 1"), "default", "", "ENTITY_PLAYER_LEVELUP");
    private static final Reward OVERRIDE =
            new Reward(List.of("give {player} diamond 2"), "double", "", "");

    private static PluginConfig config() {
        PluginConfig base = PluginConfig.defaults();
        return new PluginConfig(base.site(), base.voteLinks(), base.execute(), "", base.messages(),
                DEFAULT, Map.of("minecraftvote.net", OVERRIDE), base.milestones(), base.voteParty(),
                base.offline(), base.votifier(), false,
                base.permissionBonus(), base.streaks(), base.reminder(), base.broadcasts());
    }

    @Test
    void usesTheSiteOverride() {
        assertSame(OVERRIDE, config().rewardFor("minecraftvote.net"));
    }

    @Test
    void matchesTheSiteNameIgnoringCase() {
        assertSame(OVERRIDE, config().rewardFor("MinecraftVote.NET"));
    }

    @Test
    void fallsBackToTheDefaultForUnknownSites() {
        assertSame(DEFAULT, config().rewardFor("some-other-list.com"));
        assertSame(DEFAULT, config().rewardFor(null));
    }

    @Test
    void buildsCommandsAndTextWithPlaceholdersFilledIn() {
        RewardAction action = RewardEngine.build("Notch", "minecraftvote.net", DEFAULT,
                Map.of("player", "Notch", "site", "minecraftvote.net"), "");

        assertEquals(List.of("give Notch diamond 1"), action.commands());
        assertEquals("ENTITY_PLAYER_LEVELUP", action.sound());
    }

    @Test
    void skipsEmptyCommandLines() {
        Reward reward = new Reward(List.of("  ", "say hi"), "", "", "");
        assertEquals(List.of("say hi"),
                RewardEngine.build("Notch", "site", reward, Map.of(), "").commands());
    }

    @Test
    void putsThePrefixWhereThePlaceholderStands() {
        Reward reward = new Reward(List.of(), "{prefix}hello", "everyone", "");

        RewardAction action = RewardEngine.build("Notch", "site", reward, Map.of(), "&a[Vote] &f");

        assertEquals("§a[Vote] §fhello", action.message());
        assertEquals("everyone", action.broadcast());
    }
}
