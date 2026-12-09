package io.github.eastmadc.masthead.content;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;

/**
 * The committed content fixtures (one per captured Minecraft version, made by tools/content.sh) and the fixer files.
 * Every test reaches them only through here (ContentGateTest's access gate), so deleting an in-between fixture breaks no test.
 */
public final class Fixtures {
    private Fixtures() {}

    static final Path DIR = Path.of("src/test/content");

    /** Every committed fixture, oldest first by data_version. Parsed on each call, so a caller may change its copy. */
    public static List<JsonObject> each() {
        List<JsonObject> out = new ArrayList<>();
        try (Stream<Path> s = Files.list(DIR)) {
            for (Path d : s.sorted().toList()) {
                Path f = d.resolve("content.json");
                if (Files.isRegularFile(f)) out.add(JsonParser.parseString(Files.readString(f)).getAsJsonObject());
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        out.sort(Comparator.comparingLong(f -> f.get("data_version").getAsLong()));
        return out;
    }

    public static JsonObject oldest() { return each().get(0); }

    public static JsonObject newest() { List<JsonObject> all = each(); return all.get(all.size() - 1); }

    /** A committed fixer input, e.g. fixer("control-2500"). */
    public static Path fixer(String name) { return DIR.resolve("fixer").resolve(name + ".json"); }

    /** A recorded fixer output, e.g. recorded("units.json"). */
    public static Path recorded(String name) { return DIR.resolve("fixer").resolve("recorded").resolve(name); }

    /** One line per capture: version, data_version, server jar sha256. */
    public static Path captured() { return DIR.resolve("captured.txt"); }
}
