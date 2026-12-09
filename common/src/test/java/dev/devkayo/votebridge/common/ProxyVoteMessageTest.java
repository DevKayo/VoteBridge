package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import dev.devkayo.votebridge.common.proxy.ProxySyncMessage;
import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import dev.devkayo.votebridge.common.store.NetworkCount;
import dev.devkayo.votebridge.common.store.NetworkSync;
import dev.devkayo.votebridge.common.store.TopVoter;
import org.junit.jupiter.api.Test;

class ProxyVoteMessageTest {

    private static final String SECRET = "a-shared-secret";
    private static final NetworkCount COUNT = new NetworkCount(3, 2, 7);
    private static final long NOW = 1_700_000_000_000L;

    @Test
    void roundTripsPlayerAndSite() {
        ProxyVoteMessage sent = new ProxyVoteMessage("Notch", "minecraftvote.net", NOW - 1000L, NOW, COUNT);

        ProxyVoteMessage received = ProxyVoteMessage.decode(sent.encode(SECRET), SECRET, NOW);

        assertNotNull(received);
        assertEquals("Notch", received.player());
        assertEquals("minecraftvote.net", received.site());
        assertEquals(NOW - 1000L, received.castAt());
    }

    @Test
    void rejectsAnotherSecret() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW, COUNT).encode(SECRET);

        assertNull(ProxyVoteMessage.decode(payload, "guessed", NOW));
    }

    @Test
    void rejectsATamperedPlayerName() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW, COUNT).encode(SECRET);
        payload[3] = (byte) 'X';

        assertNull(ProxyVoteMessage.decode(payload, SECRET, NOW));
    }

    @Test
    void rejectsAnOldMessage() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW, COUNT).encode(SECRET);

        assertNull(ProxyVoteMessage.decode(payload, SECRET, NOW + 120_000L));
    }

    @Test
    void reportsTheRejectionReason() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW, COUNT).encode(SECRET);

        assertEquals(ProxyVoteMessage.Rejected.SIGNATURE,
                ProxyVoteMessage.check(payload, "guessed", NOW).rejected());
        assertEquals(ProxyVoteMessage.Rejected.EXPIRED,
                ProxyVoteMessage.check(payload, SECRET, NOW + 120_000L).rejected());
        assertEquals(ProxyVoteMessage.Rejected.MALFORMED,
                ProxyVoteMessage.check(new byte[] {9, 9, 9}, SECRET, NOW).rejected());
        assertNull(ProxyVoteMessage.check(payload, SECRET, NOW).rejected());
    }

    @Test
    void rejectsGarbage() {
        assertNull(ProxyVoteMessage.decode(new byte[] {1, 2, 3}, SECRET, NOW));
        assertNull(ProxyVoteMessage.decode(new byte[0], SECRET, NOW));
    }

    @Test
    void carriesTheNumbersTheProxyGaveTheVote() {
        NetworkCount count = new NetworkCount(42, 7, 5, true, 1234L);
        ProxyVoteMessage sent = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW, count);

        assertEquals(count, ProxyVoteMessage.decode(sent.encode(SECRET), SECRET, NOW).count());
    }

    @Test
    void roundTripsASync() {
        NetworkSync sync = new NetworkSync("Notch", 12, 3, 4, 20_000L, NOW - 5_000L,
                Map.of("minecraftvote.net", NOW - 5_000L, "other.net", NOW - 9_000L), 99L,
                List.of(new TopVoter("jeb_", 9), new TopVoter("Notch", 3)));

        byte[] payload = ProxySyncMessage.encode(sync, NOW, SECRET);

        assertTrue(ProxyVoteMessage.isSync(payload));
        assertEquals(sync, ProxySyncMessage.decode(payload, SECRET, NOW));
        assertNull(ProxySyncMessage.decode(payload, "guessed", NOW));
        assertNull(ProxySyncMessage.decode(payload, SECRET, NOW + 120_000L));
        payload[5] = (byte) (payload[5] ^ 1);
        assertNull(ProxySyncMessage.decode(payload, SECRET, NOW));
    }

    @Test
    void aSyncIsNeverReadAsAVote() {
        NetworkSync sync = new NetworkSync("Notch", 1, 1, 1, 1L, NOW, Map.of(), 1L, List.of());

        assertNull(ProxyVoteMessage.decode(ProxySyncMessage.encode(sync, NOW, SECRET), SECRET, NOW));
    }
}
