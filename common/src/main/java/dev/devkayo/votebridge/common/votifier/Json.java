package dev.devkayo.votebridge.common.votifier;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Strict JSON parser for the Votifier protocol. Not snakeyaml, because the v2
 * signature covers the payload string exactly as received.
 */
public final class Json {

    private static final int MAX_DEPTH = 8;

    private final String text;
    private int at;
    private int depth;

    private Json(String text) {
        this.text = text;
    }

    /** @throws IllegalArgumentException when the text is not exactly one JSON object */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(String text) {
        Json reader = new Json(text);
        Object value = reader.read();
        if (!(value instanceof Map)) {
            throw fail("top level value is not an object");
        }
        return (Map<String, Object>) value;
    }

    public static String text(Map<String, Object> object, String key) {
        Object value = object.get(key);
        return value instanceof String string ? string : null;
    }

    public static long number(Map<String, Object> object, String key, long fallback) {
        Object value = object.get(key);
        return value instanceof Number number ? number.longValue() : fallback;
    }

    public static String write(Map<String, String> fields) {
        StringBuilder out = new StringBuilder("{");
        for (Map.Entry<String, String> field : fields.entrySet()) {
            if (out.length() > 1) {
                out.append(',');
            }
            quote(out, field.getKey()).append(':');
            quote(out, field.getValue());
        }
        return out.append('}').toString();
    }

    private static StringBuilder quote(StringBuilder out, String value) {
        out.append('"');
        for (int index = 0; index < value.length(); index++) {
            char symbol = value.charAt(index);
            switch (symbol) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (symbol < 0x20) {
                        out.append(String.format("\\u%04x", (int) symbol));
                    } else {
                        out.append(symbol);
                    }
                }
            }
        }
        return out.append('"');
    }

    private Object read() {
        Object value = value();
        skipSpace();
        if (at < text.length()) {
            throw fail("trailing data");
        }
        return value;
    }

    private Object value() {
        skipSpace();
        char symbol = peek();
        return switch (symbol) {
            case '{' -> object();
            case '[' -> array();
            case '"' -> string();
            case 't' -> literal("true", Boolean.TRUE);
            case 'f' -> literal("false", Boolean.FALSE);
            case 'n' -> literal("null", null);
            default -> number();
        };
    }

    private Map<String, Object> object() {
        enter();
        Map<String, Object> values = new LinkedHashMap<>();
        at++;
        skipSpace();
        if (peek() == '}') {
            at++;
            depth--;
            return values;
        }
        while (true) {
            skipSpace();
            if (peek() != '"') {
                throw fail("key is not a string");
            }
            String key = string();
            skipSpace();
            expect(':');
            if (values.containsKey(key)) {
                throw fail("duplicate key");
            }
            values.put(key, value());
            skipSpace();
            char next = next();
            if (next == '}') {
                depth--;
                return values;
            }
            if (next != ',') {
                throw fail("expected , or }");
            }
        }
    }

    private List<Object> array() {
        enter();
        List<Object> values = new ArrayList<>();
        at++;
        skipSpace();
        if (peek() == ']') {
            at++;
            depth--;
            return values;
        }
        while (true) {
            values.add(value());
            skipSpace();
            char next = next();
            if (next == ']') {
                depth--;
                return values;
            }
            if (next != ',') {
                throw fail("expected , or ]");
            }
        }
    }

    private String string() {
        at++;
        StringBuilder out = new StringBuilder();
        while (true) {
            char symbol = next();
            if (symbol == '"') {
                return wellFormed(out.toString());
            }
            if (symbol < 0x20) {
                throw fail("control character in string");
            }
            if (symbol != '\\') {
                out.append(symbol);
                continue;
            }
            char escape = next();
            switch (escape) {
                case '"', '\\', '/' -> out.append(escape);
                case 'b' -> out.append('\b');
                case 'f' -> out.append('\f');
                case 'n' -> out.append('\n');
                case 'r' -> out.append('\r');
                case 't' -> out.append('\t');
                case 'u' -> out.append(unicode());
                default -> throw fail("unknown escape");
            }
        }
    }

    private static String wellFormed(String value) {
        for (int index = 0; index < value.length(); index++) {
            char symbol = value.charAt(index);
            if (Character.isHighSurrogate(symbol) && index + 1 < value.length()
                    && Character.isLowSurrogate(value.charAt(index + 1))) {
                index++;
            } else if (Character.isSurrogate(symbol)) {
                throw fail("unpaired surrogate");
            }
        }
        return value;
    }

    private char unicode() {
        if (at + 4 > text.length()) {
            throw fail("short unicode escape");
        }
        String digits = text.substring(at, at + 4);
        at += 4;
        try {
            return (char) Integer.parseInt(digits, 16);
        } catch (NumberFormatException broken) {
            throw fail("unicode escape is not hex");
        }
    }

    private Object number() {
        int start = at;
        while (at < text.length() && "+-.eE0123456789".indexOf(text.charAt(at)) >= 0) {
            at++;
        }
        String raw = text.substring(start, at);
        if (raw.isEmpty()) {
            throw fail("not a value");
        }
        try {
            return raw.indexOf('.') < 0 && raw.indexOf('e') < 0 && raw.indexOf('E') < 0
                    ? (Object) Long.valueOf(raw)
                    : (Object) Double.valueOf(raw);
        } catch (NumberFormatException broken) {
            throw fail("not a number");
        }
    }

    private Object literal(String word, Object value) {
        if (!text.startsWith(word, at)) {
            throw fail("not a value");
        }
        at += word.length();
        return value;
    }

    private void enter() {
        if (++depth > MAX_DEPTH) {
            throw fail("nested too deeply");
        }
    }

    private void expect(char symbol) {
        if (next() != symbol) {
            throw fail("expected " + symbol);
        }
    }

    private char peek() {
        if (at >= text.length()) {
            throw fail("ended early");
        }
        return text.charAt(at);
    }

    private char next() {
        char symbol = peek();
        at++;
        return symbol;
    }

    private void skipSpace() {
        while (at < text.length() && Character.isWhitespace(text.charAt(at))) {
            at++;
        }
    }

    private static IllegalArgumentException fail(String reason) {
        return new IllegalArgumentException(reason);
    }
}
