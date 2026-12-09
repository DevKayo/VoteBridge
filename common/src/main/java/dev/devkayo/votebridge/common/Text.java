package dev.devkayo.votebridge.common;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Text {

    private static final char SECTION = '§';
    private static final String CODES = "0123456789abcdefklmnorABCDEFKLMNOR";
    private static final Pattern HEX = Pattern.compile("&#([0-9a-fA-F]{6})");
    private static final Pattern FORMATTING = Pattern.compile(SECTION + "[0-9A-FK-ORXa-fk-orx]");

    private Text() {
    }

    /**
     * Turns {@code &a} style codes and {@code &#RRGGBB} hex colours into section codes.
     * Hex becomes the {@code §x§R§R§G§G§B§B} form that Spigot, Paper, BungeeCord and
     * Velocity all read; clients before 1.16 show the nearest legacy colour.
     */
    public static String color(String text) {
        if (text == null) {
            return "";
        }
        Matcher hex = HEX.matcher(text);
        StringBuilder expanded = new StringBuilder(text.length() + 16);
        while (hex.find()) {
            StringBuilder code = new StringBuilder(14).append(SECTION).append('x');
            for (char digit : hex.group(1).toLowerCase().toCharArray()) {
                code.append(SECTION).append(digit);
            }
            hex.appendReplacement(expanded, Matcher.quoteReplacement(code.toString()));
        }
        hex.appendTail(expanded);

        char[] chars = expanded.toString().toCharArray();
        for (int i = 0; i < chars.length - 1; i++) {
            if (chars[i] == '&' && CODES.indexOf(chars[i + 1]) >= 0) {
                chars[i] = SECTION;
            }
        }
        return new String(chars);
    }

    public static String strip(String text) {
        return FORMATTING.matcher(color(text)).replaceAll("");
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
