package dev.devkayo.votebridge.common.config;

import java.io.IOException;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFileAttributeView;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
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

    /**
     * Applies {@code edit} through a temporary file, so a crash cannot truncate the
     * original. An edit that would leave a file the plugin cannot load is refused:
     * the running config would hide the damage until the next restart.
     */
    public static void rewrite(Path file, UnaryOperator<String> edit) throws IOException {
        synchronized (WRITE_LOCK) {
            String source = Files.readString(file, StandardCharsets.UTF_8);
            String edited = edit.apply(source);
            if (edited.equals(source)) {
                return;
            }
            try {
                ConfigLoader.parse(Yaml.read(new StringReader(edited)));
            } catch (RuntimeException broken) {
                throw new IOException("the change does not fit the way " + file.getFileName()
                        + " is written, so the file was left as it is. Please edit it by hand. ("
                        + broken.getMessage() + ")", broken);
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

    /**
     * Sets a true/false value inside {@code block}. A file from before the block
     * existed gets {@code freshBlock} at its end.
     */
    public static String setBoolean(String config, String block, String key, boolean value, String freshBlock) {
        String[] lines = config.split("\n", -1);
        Pattern head = Pattern.compile("^" + Pattern.quote(block) + ":\\s*(#.*)?$");
        Pattern entry = Pattern.compile("^(\\s+)" + Pattern.quote(key) + ":.*$");
        int start = blockStart(lines, head);
        if (start < 0) {
            requireMissing(lines, block);
            return config + (config.endsWith("\n") ? "" : "\n") + freshBlock;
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
        int start = blockStart(lines, Pattern.compile("^" + Pattern.quote(key) + ":\\s*(\\[\\s*]\\s*)?(#.*)?$"));
        if (start >= 0) {
            lines[start] = lines[start].replaceFirst(":\\s*\\[\\s*]", ":");
        }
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
                List<String> kept = new ArrayList<>(Arrays.asList(lines));
                kept.remove(index);
                return String.join("\n", kept);
            }
        }
        return config;
    }

    private static void requireMissing(String[] lines, String block) {
        if (blockStart(lines, Pattern.compile("^[\"']?" + Pattern.quote(block) + "[\"']?\\s*:.*$")) >= 0) {
            throw unknownLayout(block);
        }
    }

    private static IllegalArgumentException unknownLayout(String block) {
        return new IllegalArgumentException("\"" + block + "\" is written in a way this cannot change."
                + " Please edit it by hand.");
    }

    /**
     * Changes the commands of {@code rewards.default} starting from what the file
     * says, so an edit made by hand since the last reload is not overwritten.
     */
    public static String editDefaultRewardCommands(String config, UnaryOperator<List<String>> edit) {
        List<String> commands = new ArrayList<>(
                ConfigLoader.parse(Yaml.read(new StringReader(config))).defaultReward().commands());
        return setDefaultRewardCommands(config, edit.apply(commands));
    }

    /**
     * Replaces {@code commands} of {@code rewards.default}, whether it is a flow
     * list or a block list, with a flow list on a single line.
     */
    public static String setDefaultRewardCommands(String config, List<String> commands) {
        String[] lines = config.split("\n", -1);
        int rewards = blockStart(lines, Pattern.compile("^rewards:\\s*(#.*)?$"));
        if (rewards < 0) {
            throw unknownLayout("rewards");
        }
        int def = -1;
        for (int index = rewards + 1; index < lines.length && inBlock(lines[index]); index++) {
            if (strip(lines[index]).matches("^\\s{2}default:\\s*(#.*)?$")) {
                def = index;
                break;
            }
        }
        if (def < 0) {
            throw unknownLayout("rewards.default");
        }
        StringBuilder list = new StringBuilder("[");
        for (int index = 0; index < commands.size(); index++) {
            list.append(index == 0 ? "" : ", ").append(singleQuoted(commands.get(index)));
        }
        list.append(']');
        for (int index = def + 1; index < lines.length; index++) {
            String text = strip(lines[index]);
            if (!text.isBlank() && !text.startsWith("    ") && !text.trim().startsWith("#")) {
                break;
            }
            if (text.matches("^\\s{4}commands:.*$")) {
                lines[index] = "    commands: " + list + ending(lines[index]);
                return String.join("\n", withoutOldValue(lines, index + 1));
            }
        }
        lines[def] = lines[def] + "\n    commands: " + list;
        return String.join("\n", lines);
    }

    /** Drops the lines from {@code from} on that belong to the value of a key indented by four spaces. */
    private static List<String> withoutOldValue(String[] lines, int from) {
        List<String> kept = new ArrayList<>(Arrays.asList(lines).subList(0, from));
        int index = from;
        for (; index < lines.length; index++) {
            String text = strip(lines[index]);
            boolean comment = text.isBlank() || text.trim().startsWith("#");
            if (!comment && !text.matches("^ {5,}.*$|^ {4}[-\\]].*$")) {
                break;
            }
            if (comment) {
                kept.add(lines[index]);
            }
        }
        kept.addAll(Arrays.asList(lines).subList(index, lines.length));
        return kept;
    }

    // Values can come from the site API; a quote or line break could inject YAML keys.
    static String quoted(String value) {
        if (value.indexOf('"') >= 0 || value.indexOf('\\') >= 0 || unwritable(value)) {
            throw new IllegalArgumentException("refusing to write a value with a quote, a backslash"
                    + " or a control character into config.yml");
        }
        return '"' + value + '"';
    }

    // Commands such as tellraw need double quotes and backslashes, which mean nothing in single quotes.
    private static String singleQuoted(String value) {
        if (unwritable(value)) {
            throw new IllegalArgumentException("refusing to write a control character into config.yml");
        }
        return "'" + value.replace("'", "''") + "'";
    }

    private static boolean unwritable(String value) {
        return value.chars().anyMatch(c -> Character.isISOControl(c) || Character.isSurrogate((char) c)
                || c == '\u2028' || c == '\u2029');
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
