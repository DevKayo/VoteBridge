package dev.devkayo.votebridge.common.config;

import java.io.IOException;
import java.io.InputStream;
import java.io.Reader;
import java.util.Map;
import org.yaml.snakeyaml.DumperOptions;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.constructor.SafeConstructor;
import org.yaml.snakeyaml.representer.Representer;

/** SnakeYAML access through a safe constructor. */
public final class Yaml {

    private static final int MAX_CODE_POINTS = 8 * 1024 * 1024;

    /**
     * votes.yml is never pruned and grows by roughly 85 characters per voter, on a
     * network backend by up to 64 vote ids (20 characters each) per recent voter.
     */
    public static final int MAX_STORE_CODE_POINTS = 64 * 1024 * 1024;

    private Yaml() {
    }

    private static org.yaml.snakeyaml.Yaml reader() {
        return reader(MAX_CODE_POINTS);
    }

    private static org.yaml.snakeyaml.Yaml reader(int maxCodePoints) {
        LoaderOptions options = new LoaderOptions();
        options.setCodePointLimit(maxCodePoints);
        options.setAllowDuplicateKeys(false);
        return new org.yaml.snakeyaml.Yaml(new SafeConstructor(options),
                new Representer(new DumperOptions()), new DumperOptions(), options);
    }

    public static org.yaml.snakeyaml.Yaml writer() {
        DumperOptions options = new DumperOptions();
        options.setDefaultFlowStyle(DumperOptions.FlowStyle.BLOCK);
        options.setIndent(2);
        return new org.yaml.snakeyaml.Yaml(options);
    }

    public static Section read(Reader source) {
        return Section.of(reader().load(source));
    }

    public static Section read(Reader source, int maxCodePoints) {
        return Section.of(reader(maxCodePoints).load(source));
    }

    public static Section read(InputStream source) throws IOException {
        try (InputStream stream = source) {
            return Section.of(reader().load(stream));
        }
    }

    /** Also parses JSON, since YAML is a superset. */
    public static Object readValue(String text) {
        return reader().load(text);
    }

    public static String write(Map<String, Object> values) {
        return writer().dump(values);
    }
}
