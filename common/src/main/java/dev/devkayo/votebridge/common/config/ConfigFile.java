package dev.devkayo.votebridge.common.config;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.security.SecureRandom;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Line based edits on config.yml. Values are written in place so the comments
 * in the file survive, which dumping the parsed YAML would not.
 */
public final class ConfigFile {

    private static final String ALPHABET =
            "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";

    private static final SecureRandom RANDOM = new SecureRandom();

    private static final Object WRITE_LOCK = new Object();

    private static final Pattern LIST_ENTRY = Pattern.compile("^(\\s*-\\s*)(.*)$");

    private ConfigFile() {
    }

    public static String randomSecret(int chars) {
        StringBuilder secret = new StringBuilder(chars);
        for (int index = 0; index < chars; index++) {
            secret.append(ALPHABET.charAt(RANDOM.nextInt(ALPHABET.length())));
        }
        return secret.toString();
    }

    /** Applies {@code edit} through a temporary file, so a crash cannot truncate the original. */
    public static void rewrite(Path file, UnaryOperator<String> edit) throws IOException {
        synchronized (WRITE_LOCK) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            String edited = edit.apply(source);
            if (edited.equals(source)) {
                return;
            }
            Path temporary = file.resolveSibling(file.getFileName() + ".new");
            Files.writeString(temporary, edited, StandardCharsets.UTF_8);
            keepPermissions(file, temporary);
            Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    // The file holds secrets; a fresh temporary file would get default permissions.
    private static void keepPermissions(Path original, Path replacement) throws IOException {
        if (Files.getFileStore(original).supportsFileAttributeView(PosixFileAttributeView.class)) {
            Files.setPosixFilePermissions(replacement, Files.getPosixFilePermissions(original));
        }
    }

    /**
     * Sets {@code key} inside {@code block}, adding the line if it is missing and
     * appending {@code freshBlock} if the whole block is.
     */
    public static String setInBlock(String config, String block, String key, String value,
            String freshBlock) {
        String[] lines = config.split("\n", -1);
        Pattern head = Pattern.compile("^" + Pattern.quote(block) + ":\\s*(#.*)?$");
        Pattern entry = Pattern.compile("^(\\s+)" + Pattern.quote(key) + ":.*$");

        int start = blockStart(lines, head);
        if (start < 0) {
            return config + freshBlock;
        }
        for (int index = start + 1; index < lines.length && inBlock(lines[index]); index++) {
            Matcher line = entry.matcher(strip(lines[index]));
            if (line.matches()) {
                lines[index] = line.group(1) + key + ": " + quoted(value) + ending(lines[index]);
                return String.join("\n", lines);
            }
        }
        lines[start] = lines[start] + "\n  " + key + ": " + quoted(value);
        return String.join("\n", lines);
    }

    /** Replaces the first entry of the {@code key} list that {@code match} accepts, if any. */
    public static String replaceListEntry(String config, String key, Predicate<String> match,
            String replacement) {
        String[] lines = config.split("\n", -1);
        int start = blockStart(lines, Pattern.compile("^" + Pattern.quote(key) + ":\\s*(#.*)?$"));
        if (start < 0) {
            return config;
        }
        for (int index = start + 1; index < lines.length && inBlock(lines[index]); index++) {
            Matcher entry = LIST_ENTRY.matcher(strip(lines[index]));
            if (entry.matches() && match.test(unquote(entry.group(2)))) {
                lines[index] = entry.group(1) + quoted(replacement) + ending(lines[index]);
                return String.join("\n", lines);
            }
        }
        return config;
    }

    /** Sets a true/false value inside {@code block}, which must already exist in the file. */
    public static String setBoolean(String config, String block, String key, boolean value) {
        String[] lines = config.split("\n", -1);
        Pattern head = Pattern.compile("^" + Pattern.quote(block) + ":\\s*(#.*)?$");
        Pattern entry = Pattern.compile("^(\\s+)" + Pattern.quote(key) + ":.*$");
        int start = blockStart(lines, head);
        if (start < 0) {
            return config;
        }
        for (int index = start + 1; index < lines.length && inBlock(lines[index]); index++) {
            Matcher line = entry.matcher(strip(lines[index]));
            if (line.matches()) {
                lines[index] = line.group(1) + key + ": " + value + ending(lines[index]);
                return String.join("\n", lines);
            }
        }
        lines[start] = lines[start] + "\n  " + key + ": " + value;
        return String.join("\n", lines);
    }

    /** Appends {@code value} to the top level list {@code key}; false-safe if the list is missing. */
    public static String addListEntry(String config, String key, String value) {
        String[] lines = config.split("\n", -1);
        int start = blockStart(lines, Pattern.compile("^" + Pattern.quote(key) + ":\\s*(#.*)?$"));
        if (start < 0) {
            return config + (config.endsWith("\n") ? "" : "\n") + key + ":\n  - " + quoted(value) + "\n";
        }
        int last = start;
        String indent = "  ";
        for (int index = start + 1; index < lines.length && inBlock(lines[index]); index++) {
            Matcher entry = LIST_ENTRY.matcher(strip(lines[index]));
            if (entry.matches()) {
                last = index;
                indent = entry.group(1);
            }
        }
        lines[last] = lines[last] + "\n" + (indent.contains("-") ? indent : indent + "- ") + quoted(value);
        return String.join("\n", lines);
    }

    /** Removes the list entry whose unquoted text equals {@code value}. */
    public static String removeListEntry(String config, String key, String value) {
        String[] lines = config.split("\n", -1);
        int start = blockStart(lines, Pattern.compile("^" + Pattern.quote(key) + ":\\s*(#.*)?$"));
        if (start < 0) {
            return config;
        }
        for (int index = start + 1; index < lines.length && inBlock(lines[index]); index++) {
            Matcher entry = LIST_ENTRY.matcher(strip(lines[index]));
            if (entry.matches() && unquote(entry.group(2)).equals(value)) {
                java.util.List<String> kept = new java.util.ArrayList<>(java.util.Arrays.asList(lines));
                kept.remove(index);
                return String.join("\n", kept);
            }
        }
        return config;
    }

    /**
     * Replaces the one line {@code commands: [...]} of {@code rewards.default}
     * with the given commands, written as a flow list on that single line.
     */
    public static String setDefaultRewardCommands(String config, java.util.List<String> commands) {
        String[] lines = config.split("\n", -1);
        int rewards = blockStart(lines, Pattern.compile("^rewards:\\s*(#.*)?$"));
        if (rewards < 0) {
            return config;
        }
        int def = -1;
        for (int index = rewards + 1; index < lines.length && inBlock(lines[index]); index++) {
            if (strip(lines[index]).matches("^\\s{2}default:\\s*(#.*)?$")) {
                def = index;
                break;
            }
        }
        if (def < 0) {
            return config;
        }
        StringBuilder list = new StringBuilder("[");
        for (int index = 0; index < commands.size(); index++) {
            list.append(index == 0 ? "" : ", ").append(quoted(commands.get(index)));
        }
        list.append(']');
        for (int index = def + 1; index < lines.length; index++) {
            String text = strip(lines[index]);
            if (!text.isBlank() && !text.startsWith("    ") && !text.trim().startsWith("#")) {
                break;
            }
            if (text.matches("^\\s{4}commands:.*$")) {
                lines[index] = "    commands: " + list + ending(lines[index]);
                return String.join("\n", lines);
            }
        }
        lines[def] = lines[def] + "\n    commands: " + list;
        return String.join("\n", lines);
    }

    // Values can come from the site API; a quote or line break could inject YAML keys.
    static String quoted(String value) {
        for (int index = 0; index < value.length(); index++) {
            char c = value.charAt(index);
            if (c == '"' || c == '\\' || Character.isISOControl(c) || Character.isSurrogate(c)
                    || c == '\u2028' || c == '\u2029') {
                throw new IllegalArgumentException("refusing to write a value with a quote, a backslash"
                        + " or a control character into config.yml");
            }
        }
        return '"' + value + '"';
    }

    private static int blockStart(String[] lines, Pattern head) {
        for (int index = 0; index < lines.length; index++) {
            if (head.matcher(strip(lines[index])).matches()) {
                return index;
            }
        }
        return -1;
    }

    private static boolean inBlock(String line) {
        String text = strip(line);
        return text.isBlank() || text.startsWith(" ") || text.startsWith("\t")
                || text.trim().startsWith("#") || text.trim().startsWith("-");
    }

    private static String unquote(String value) {
        String text = value.trim();
        if (text.length() > 1 && (text.startsWith("\"") && text.endsWith("\"")
                || text.startsWith("'") && text.endsWith("'"))) {
            return text.substring(1, text.length() - 1);
        }
        return text;
    }

    private static String ending(String line) {
        return line.endsWith("\r") ? "\r" : "";
    }

    private static String strip(String line) {
        return line.endsWith("\r") ? line.substring(0, line.length() - 1) : line;
    }
}
