package dev.devkayo.votebridge.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import dev.devkayo.votebridge.common.proxy.ProxyVoteMessage;
import org.junit.jupiter.api.Test;

class ProxyVoteMessageTest {

    private static final String SECRET = "a-shared-secret";
    private static final long NOW = 1_700_000_000_000L;

    @Test
    void roundTripsPlayerAndSite() {
        ProxyVoteMessage sent = new ProxyVoteMessage("Notch", "minecraftvote.net", NOW - 1000L, NOW);

        ProxyVoteMessage received = ProxyVoteMessage.decode(sent.encode(SECRET), SECRET, NOW);

        assertNotNull(received);
        assertEquals("Notch", received.player());
        assertEquals("minecraftvote.net", received.site());
        assertEquals(NOW - 1000L, received.castAt());
    }

    @Test
    void rejectsAnotherSecret() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW).encode(SECRET);

        assertNull(ProxyVoteMessage.decode(payload, "guessed", NOW));
    }

    @Test
    void rejectsATamperedPlayerName() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW).encode(SECRET);
        payload[3] = (byte) 'X';

        assertNull(ProxyVoteMessage.decode(payload, SECRET, NOW));
    }

    @Test
    void rejectsAnOldMessage() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW).encode(SECRET);

        assertNull(ProxyVoteMessage.decode(payload, SECRET, NOW + 120_000L));
    }

    @Test
    void reportsTheRejectionReason() {
        byte[] payload = new ProxyVoteMessage("Notch", "site", NOW - 1000L, NOW).encode(SECRET);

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
}
