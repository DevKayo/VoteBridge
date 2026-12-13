package dev.devkayo.votebridge.common.site;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import org.junit.jupiter.api.Test;

class SiteClientReadTest {

    /** Sends nothing until it is closed, like a server that stops in the middle of the body. */
    private static final class Stalled extends InputStream {

        private final CountDownLatch closed = new CountDownLatch(1);

        @Override
        public int read() throws IOException {
            try {
                closed.await();
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
            }
            throw new IOException("stream closed");
        }

        @Override
        public void close() {
            closed.countDown();
        }
    }

    @Test
    void readsACompleteAnswer() throws IOException {
        InputStream body = new ByteArrayInputStream("{\"ok\":true}".getBytes(StandardCharsets.UTF_8));

        assertEquals("{\"ok\":true}", SiteClient.read(body, Duration.ofSeconds(5)));
    }

    @Test
    void givesUpOnABodyThatStopsArriving() {
        IOException error = assertTimeoutPreemptively(Duration.ofSeconds(5),
                () -> assertThrows(IOException.class, () -> SiteClient.read(new Stalled(), Duration.ofMillis(200))));

        assertTrue(error.getMessage().contains("did not arrive completely"), error.getMessage());
    }
}
