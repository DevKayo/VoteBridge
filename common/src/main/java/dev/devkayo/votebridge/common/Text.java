package dev.devkayo.votebridge.common;

import java.util.Map;

public final class Text {

    private static final char SECTION = '§';
    private static final String CODES = "0123456789abcdefklmnorABCDEFKLMNOR";

    private Text() {
    }

    public static String color(String text) {
        if (text == null) {
            return "";
        }
        char[] chars = text.toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && CODES.indexOf(chars[i + 1]) >= 0) {
                chars[i] = SECTION;
            }
        }
        return new String(chars);
    }

    public static String strip(String text) {
        return color(text).replaceAll(SECTION + "[0-9A-FK-ORa-fk-or]", "");
    }

    public static String fill(String template, Map<String, String> values) {
        if (template == null) {
            return "";
        }
        String result = template;
        for (Map.Entry<String, String> entry : values.entrySet()) {
            result = result.replace("{" + entry.getKey() + "}", entry.getValue());
        }
        return result;
    }

    public static String render(String template, Map<String, String> values) {
        return color(fill(template, values));
    }
}
