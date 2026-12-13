package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import dev.devkayo.votebridge.common.config.PluginConfig;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.proxy.ProxyVoteReceiver;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ProxyVoteReceiverTest {

    private static final String SECRET = "the-one-both-sides-have";
    private static final NetworkCount COUNT = new NetworkCount(3, 2, 7);
    private static final long NOW = 1_700_000_000_000L;
    private static final long TEN_MINUTES = 600_000L;

    private static final class Sink implements VoteSink {

        final List<String> accepted = new ArrayList<>();
        boolean failOnce;

        @Override
        public void accept(String player, String site, boolean fromVotifier, Instant castAt) {
            if (failOnce) {
                failOnce = false;
                throw new IllegalStateException("could not hand out the reward");
            }
            accepted.add(player + "@" + site);
        }

        @Override
        public int claim(String player) {
            return 0;
        }
    }

    @Test
    void acceptsAVoteSignedWithTheSameSecret(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);

        fixture.receiver().receive(payload(SECRET), NOW, fixture.acks()::add);

        assertEquals(List.of("Notch@minecraftvote.net"), fixture.sink().accepted);
        assertEquals(List.of("The first vote forwarded by a proxy arrived and was accepted (Notch"
                        + " on minecraftvote.net), so this server and the proxy share the same"
                        + " proxy.secret."),
                fixture.platform().notes);
    }

    @Test
    void acceptsSeveralVotesInTheSameMillisecond(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);

        for (int i = 0; i < 3; i++) {
            byte[] vote = new ProxyVoteMessage("Notch", "minecraftvote.net", NOW - 1_000L, NOW,
                    new NetworkCount(i + 1, i + 1, i + 1)).encode(SECRET);
            fixture.receiver().receive(vote, NOW, fixture.acks()::add);
        }

        assertEquals(3, fixture.sink().accepted.size(), fixture.sink().accepted.toString());
    }

    @Test
    void aVoteThatFailedIsNotAckedAndCountsWhenSentAgain(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);
        fixture.sink().failOnce = true;
        byte[] packet = payload(SECRET);

        fixture.receiver().receive(packet, NOW, fixture.acks()::add);

        assertTrue(fixture.acks().isEmpty(), "a failed vote must not be acked");
        assertTrue(fixture.sink().accepted.isEmpty());

        fixture.receiver().receive(packet, NOW + 1_000L, fixture.acks()::add);

        assertEquals(List.of("Notch@minecraftvote.net"), fixture.sink().accepted);
        assertEquals(1, fixture.acks().size());
    }

    @Test
    void dropsTheSamePacketSentTwice(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);
        byte[] packet = payload(SECRET);

        fixture.receiver().receive(packet, NOW, fixture.acks()::add);
        fixture.receiver().receive(packet, NOW + 1_000L, fixture.acks()::add);

        assertEquals(List.of("Notch@minecraftvote.net"), fixture.sink().accepted);
    }

    @Test
    void acksTheVoteItAcceptedWithItsOwnNonce(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);
        ProxyVoteMessage sent = new ProxyVoteMessage("Notch", "minecraftvote.net", NOW - 1_000L, NOW, COUNT);

        fixture.receiver().receive(sent.encode(SECRET), NOW, fixture.acks()::add);

        assertEquals(1, fixture.acks().size());
        assertEquals(sent.nonce(), ProxyVoteMessage.acknowledged(fixture.acks().get(0), SECRET).nonce());
    }

    @Test
    void acksARepeatButRewardsItOnlyOnce(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);
        byte[] packet = payload(SECRET);

        fixture.receiver().receive(packet, NOW, fixture.acks()::add);
        fixture.receiver().receive(packet, NOW + 1_000L, fixture.acks()::add);

        assertEquals(2, fixture.acks().size());
        assertEquals(1, fixture.sink().accepted.size());
    }

    @Test
    void neverAcksAVoteItDidNotAccept(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);

        fixture.receiver().receive(payload("what-the-proxy-has"), NOW, fixture.acks()::add);
        fixture.receiver().receive(payload(SECRET), NOW + 120_000L, fixture.acks()::add);

        assertTrue(fixture.acks().isEmpty());
        assertTrue(fixture.platform().notes.stream().anyMatch(note -> note.contains("clocks")),
                fixture.platform().notes.toString());
    }

    @Test
    void aVoteCannotBeReflectedBackAsAnAck() {
        byte[] vote = new ProxyVoteMessage("Notch", "site", NOW, NOW, COUNT).encode(SECRET);

        assertNull(ProxyVoteMessage.acknowledged(vote, SECRET));
    }

    @Test
    void anAckSignedWithAnotherSecretIsNoAck() {
        ProxyVoteMessage sent = new ProxyVoteMessage("Notch", "site", NOW, NOW, COUNT);

        assertNull(ProxyVoteMessage.acknowledged(sent.acknowledgement("other", 1, 1), SECRET));
    }

    @Test
    void warnsAboutAMismatchedSecretOncePerTenMinutes(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);

        fixture.receiver().receive(payload("what-the-proxy-has"), NOW, fixture.acks()::add);
        fixture.receiver().receive(payload("what-the-proxy-has"), NOW + 1_000L, fixture.acks()::add);
        fixture.receiver().receive(payload("what-the-proxy-has"), NOW + TEN_MINUTES, fixture.acks()::add);

        assertTrue(fixture.sink().accepted.isEmpty());
        assertEquals(2, fixture.platform().notes.size(), fixture.platform().notes.toString());
        assertTrue(fixture.platform().notes.get(0).contains("different proxy.secret"),
                fixture.platform().notes.toString());
        assertTrue(fixture.platform().notes.get(0).contains(folder.resolve("config.yml").toString()),
                fixture.platform().notes.toString());
    }

    @Test
    void dropsMalformedAndReplayedMessagesSilently(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, false);
        byte[] payload = payload(SECRET);

        fixture.receiver().receive(new byte[] {9, 9, 9}, NOW, fixture.acks()::add);
        fixture.receiver().receive(payload, NOW, fixture.acks()::add);
        fixture.receiver().receive(payload, NOW, fixture.acks()::add);

        assertEquals(1, fixture.sink().accepted.size());
        assertTrue(fixture.platform().notes.stream()
                        .noneMatch(note -> note.contains("proxy.secret than")),
                fixture.platform().notes.toString());
    }

    @Test
    void ignoresEverythingWhileNoSecretIsSet(@TempDir Path folder) {
        Fixture fixture = fixture(folder, "", false);

        fixture.receiver().receive(payload(SECRET), NOW, fixture.acks()::add);

        assertTrue(fixture.sink().accepted.isEmpty());
        assertTrue(fixture.platform().notes.isEmpty(), fixture.platform().notes.toString());
    }

    @Test
    void debugLogsTheVotePath(@TempDir Path folder) {
        Fixture fixture = fixture(folder, SECRET, true);

        fixture.receiver().receive(payload(SECRET), NOW, fixture.acks()::add);

        assertTrue(fixture.platform().notes.stream()
                        .anyMatch(note -> note.contains("over the proxy")),
                fixture.platform().notes.toString());
    }

    private record Fixture(FakePlatform platform, Sink sink, ProxyVoteReceiver receiver, List<byte[]> acks) {
    }

    private static Fixture fixture(Path folder, String secret, boolean debug) {
        FakePlatform platform = new FakePlatform();
        Sink sink = new Sink();
        PluginConfig config = PluginConfig.defaults().withProxySecret(secret);
        PluginConfig withDebug = new PluginConfig(config.site(), config.voteLinks(), config.execute(),
                config.proxySecret(), config.messages(), config.defaultReward(), config.siteRewards(),
                config.milestones(), config.voteParty(), config.offline(), config.votifier(), debug,
                config.permissionBonus(), config.streaks(), config.reminder(), config.broadcasts());
        return new Fixture(platform, sink, new ProxyVoteReceiver(
                platform, () -> withDebug, () -> sink, folder.resolve("config.yml")), new ArrayList<>());
    }

    private static byte[] payload(String secret) {
        return new ProxyVoteMessage("Notch", "minecraftvote.net", NOW - 1_000L, NOW, COUNT).encode(secret);
    }
}
