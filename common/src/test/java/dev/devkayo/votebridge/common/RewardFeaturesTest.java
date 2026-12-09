package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.random.RandomGenerator;
import dev.devkayo.votebridge.common.config.ConfigException;
import dev.devkayo.votebridge.common.config.ConfigLoader;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.config.Reward;
import dev.devkayo.votebridge.common.config.Yaml;
import dev.devkayo.votebridge.common.reward.PlatformDispatcher;
import dev.devkayo.votebridge.common.reward.RewardEngine;
import dev.devkayo.votebridge.common.store.VoteStore;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class RewardFeaturesTest {

    private static final class MovableClock extends Clock {

        Instant now = Instant.parse("2026-12-09T12:00:00Z");

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    /** Hands out the given doubles and ints in order. */
    private static final class Scripted implements RandomGenerator {

        private final double[] doubles;
        private final int[] ints;
        private int nextDouble;
        private int nextInt;

        Scripted(double[] doubles, int[] ints) {
            this.doubles = doubles;
            this.ints = ints;
        }

        @Override
        public long nextLong() {
            return 0L;
        }

        @Override
        public double nextDouble() {
            return doubles[nextDouble++ % doubles.length];
        }

        @Override
        public int nextInt(int bound) {
            return ints[nextInt++ % ints.length] % bound;
        }
    }

    private record Fixture(FakePlatform platform, VoteService service, MovableClock clock) {
    }

    private static PluginConfig parse(String yaml) {
        return ConfigLoader.parse(Yaml.read(new StringReader(yaml)));
    }

    private static Fixture fixture(Path folder, String yaml, RandomGenerator random) {
        FakePlatform platform = new FakePlatform();
        MovableClock clock = new MovableClock();
        VoteStore store = new VoteStore(folder.resolve("votes.yml"), clock);
        VoteService service = new VoteService(platform, store,
                new RewardEngine(new PlatformDispatcher(platform), random), parse(yaml), clock);
        platform.online.add("Notch");
        return new Fixture(platform, service, clock);
    }

    @Test
    void readsChanceAndRandomPools() {
        PluginConfig config = parse("""
                rewards:
                  default:
                    commands: ["base"]
                    chance:
                      - { chance: 0.25, commands: ["quarter"] }
                      - { chance: "5%", commands: ["rare"] }
                    random:
                      - { weight: 3, commands: ["common"] }
                      - { commands: ["uncommon"] }
                """);

        Reward reward = config.defaultReward();
        assertEquals(0.25, reward.chance().get(0).chance());
        assertEquals(0.05, reward.chance().get(1).chance(), 1e-9);
        assertEquals(3, reward.random().get(0).weight());
        assertEquals(1, reward.random().get(1).weight());
    }

    @Test
    void refusesAChanceOutsideZeroToOneWithItsKey() {
        ConfigException error = assertThrows(ConfigException.class, () -> parse("""
                rewards:
                  sites:
                    "a.net":
                      chance:
                        - { chance: 2, commands: ["x"] }
                """));

        assertTrue(error.getMessage().startsWith("rewards.sites.a.net.chance[1].chance: 2"), error.getMessage());
        assertThrows(ConfigException.class, () -> parse("""
                rewards:
                  default:
                    random:
                      - { weight: 0, commands: ["x"] }
                """));
    }

    @Test
    void anOldConfigLoadsWithTheNewFeaturesOff() {
        PluginConfig config = parse("""
                rewards:
                  default:
                    commands: ["give {player} diamond 1"]
                """);

        assertTrue(config.permissionBonus().isEmpty());
        assertEquals(false, config.streaks().enabled());
        assertEquals(false, config.reminder().enabled());
        assertTrue(config.broadcasts().enabled());
        assertEquals(0, config.broadcasts().cooldownSeconds());
    }

    @Test
    void paysChanceExtrasThatHitAndOneRandomPick(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                rewards:
                  default:
                    commands: ["base"]
                    chance:
                      - { chance: 0.5, commands: ["hit"] }
                      - { chance: 0.1, commands: ["miss"] }
                    random:
                      - { weight: 1, commands: ["first"] }
                      - { weight: 2, commands: ["second"] }
                """, new Scripted(new double[] {0.4, 0.3}, new int[] {1}));

        fixture.service().accept("Notch", "a.net", true, Instant.now());

        assertEquals(List.of("base", "hit", "second"), fixture.platform().commands);
    }

    @Test
    void paysThePermissionBonusOnTop(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                rewards:
                  default:
                    commands: ["base {player}"]
                permission-bonus:
                  "votebridge.bonus.vip": { commands: ["vip {player}"] }
                  "votebridge.bonus.mvp": { commands: ["mvp {player}"] }
                """, RandomGenerator.getDefault());
        fixture.platform().permissions.add("votebridge.bonus.vip");

        fixture.service().accept("Notch", "a.net", true, Instant.now());

        assertEquals(List.of("base Notch", "vip Notch"), fixture.platform().commands);
    }

    @Test
    void sendsTitleAndActionBar(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                rewards:
                  default:
                    title: "&aThanks"
                    subtitle: "{votes} votes"
                    actionbar: "&7+1"
                messages:
                  thanks: ""
                """, RandomGenerator.getDefault());

        fixture.service().accept("Notch", "a.net", true, Instant.now());

        assertEquals(List.of("Notch: §aThanks / 1 votes", "Notch: bar §7+1"), fixture.platform().titles);
    }

    @Test
    void announcesOnePlayerOncePerBroadcastCooldown(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                rewards:
                  default:
                    broadcast: "{player} voted on {site}"
                broadcasts:
                  enabled: true
                  cooldown-seconds: 60
                """, RandomGenerator.getDefault());
        fixture.platform().online.add("jeb_");

        fixture.service().accept("Notch", "a.net", true, Instant.now());
        fixture.service().accept("Notch", "b.net", true, Instant.now());
        fixture.service().accept("jeb_", "a.net", true, Instant.now());
        fixture.clock().now = fixture.clock().now.plusSeconds(61);
        fixture.service().accept("Notch", "c.net", true, Instant.now());

        assertEquals(List.of("Notch voted on a.net", "jeb_ voted on a.net", "Notch voted on c.net"),
                fixture.platform().broadcasts);
    }

    @Test
    void broadcastsCanBeSwitchedOff(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                rewards:
                  default:
                    commands: ["base"]
                    broadcast: "{player} voted"
                broadcasts:
                  enabled: false
                """, RandomGenerator.getDefault());

        fixture.service().accept("Notch", "a.net", true, Instant.now());

        assertEquals(List.of("base"), fixture.platform().commands);
        assertTrue(fixture.platform().broadcasts.isEmpty());
    }

    @Test
    void paysAStreakStepOnTheDayItIsReached(@TempDir Path folder) {
        Fixture fixture = fixture(folder, """
                streaks:
                  enabled: true
                  steps:
                    3: { commands: ["streak {player} {count}"] }
                """, RandomGenerator.getDefault());

        for (int day = 0; day < 3; day++) {
            fixture.service().accept("Notch", "a.net", true, Instant.now());
            fixture.service().accept("Notch", "b.net", true, Instant.now());
            fixture.clock().now = fixture.clock().now.plusSeconds(86_400);
        }

        assertEquals(List.of("streak Notch 3"), fixture.platform().commands);
        assertEquals(3, fixture.service().store().votes("Notch").streak());
    }

    @Test
    void aMissedDayStartsTheStreakOver(@TempDir Path folder) {
        Fixture fixture = fixture(folder, "{}", RandomGenerator.getDefault());

        fixture.service().accept("Notch", "a.net", true, Instant.now());
        fixture.clock().now = fixture.clock().now.plusSeconds(86_400);
        fixture.service().accept("Notch", "a.net", true, Instant.now());
        assertEquals(2, fixture.service().store().votes("Notch").streak());

        fixture.clock().now = fixture.clock().now.plusSeconds(2 * 86_400);
        assertEquals(0, fixture.service().store().votes("Notch").streak(), "a day was missed");
        fixture.service().accept("Notch", "a.net", true, Instant.now());
        assertEquals(1, fixture.service().store().votes("Notch").streak());
    }
}
