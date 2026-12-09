package dev.devkayo.votebridge.common.votifier;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class JsonTest {

    @Test
    void decodesAllEscapes() {
        Map<String, Object> values = Json.object(
                "{\"slash\":\"a\\/b\",\"quote\":\"\\\"\",\"line\":\"x\\n\",\"unicode\":\"\\u00e4\"}");
        assertEquals("a/b", Json.text(values, "slash"));
        assertEquals("\"", Json.text(values, "quote"));
        assertEquals("x\n", Json.text(values, "line"));
        assertEquals("\u00e4", Json.text(values, "unicode"));
    }

    @Test
    void unwrapsOnlyTheEnvelopeLayer() {
        Map<String, Object> envelope = Json.object(
                "{\"payload\":\"{\\\"a\\\":\\\"x\\\\/y\\\"}\\n\"}");
        assertEquals("{\"a\":\"x\\/y\"}\n", Json.text(envelope, "payload"));
    }

    @Test
    void readsNumbersAndIgnoresFieldOrder() {
        Map<String, Object> values = Json.object("{\"signature\":\"s\",\"timestamp\":1700000000123}");
        assertEquals(1700000000123L, Json.number(values, "timestamp", 0L));
        assertEquals(0L, Json.number(values, "missing", 0L));
        assertNull(Json.text(values, "missing"));
    }

    @Test
    void refusesWhatIsNotOneObject() {
        assertThrows(IllegalArgumentException.class, () -> Json.object("[1,2]"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"a\":1} trailing"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"a\":1,\"a\":2}"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"a\":}"));
        assertThrows(IllegalArgumentException.class, () -> Json.object(""));
    }

    @Test
    void refusesUnpairedSurrogates() {
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"u\":\"\\uD800\"}"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"u\":\"a\\uDC00b\"}"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"u\":\"\\uD83D\\u0041\"}"));
        assertThrows(IllegalArgumentException.class, () -> Json.object("{\"\\uD800\":1}"));
    }

    @Test
    void keepsSurrogatePairs() {
        Map<String, Object> values = Json.object("{\"u\":\"\\uD83D\\uDE00\",\"raw\":\"\uD83D\uDE00\"}");
        assertEquals("\uD83D\uDE00", Json.text(values, "u"));
        assertEquals("\uD83D\uDE00", Json.text(values, "raw"));
    }

    @Test
    void writesEscapedFieldsInOrder() {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("status", "error");
        fields.put("error", "say \"no\"\n");
        assertEquals("{\"status\":\"error\",\"error\":\"say \\\"no\\\"\\n\"}", Json.write(fields));
        assertNotEquals("", Json.write(Map.of()));
    }
}
