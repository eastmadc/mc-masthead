package io.github.eastmadc.masthead.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/**
 * The fixer probe's inputs and what the game's fixer did to them (DESIGN.md, 'New game content and Minecraft updates'). Pure, so FixClassifyTest runs in CI
 * on the recorded outputs. tools/FixProbe.java runs the inputs through the newest server jar.
 */
public final class FixClassify {
    private FixClassify() {}

    /** Each stats category, and the registry its ids come from. */
    static final Map<String, String> CATEGORIES = new LinkedHashMap<>();
    static {
        CATEGORIES.put("mined", "block");
        for (String c : new String[]{"crafted", "used", "broken", "picked_up", "dropped"}) CATEGORIES.put(c, "item");
        CATEGORIES.put("killed", "entity_type");
        CATEGORIES.put("killed_by", "entity_type");
        CATEGORIES.put("custom", "custom_stat");
    }
    /** Probed with the older fixtures; their renames must come out of the fixer, or the probe does not reach it. */
    static final List<String> CONTROLS = List.of("control-2500", "control-3578");
    /** UpgradeTest's before files: probed and recorded, never part of stat_fixes. */
    static final List<String> PAIRS = List.of("m1", "m2", "m4");
    static final List<String> UNITS = List.of("DEFAULT", "DIVIDE_BY_TEN", "DISTANCE", "TIME");
    static final List<String> CONTROL_RENAMES = List.of("play_one_minute play_time", "zombie_pigman zombified_piglin",
            "zombie_pigman_spawn_egg zombified_piglin_spawn_egg", "grass_path dirt_path", "grass short_grass", "scute turtle_scute", "chain iron_chain");

    /** args: version being captured, its server jar, the inputs.json to write (left unwritten when this jar is not the newest). */
    public static void main(String[] a) throws Exception {
        Map<String, JsonObject> fixer = new LinkedHashMap<>();
        for (String n : CONTROLS) fixer.put(n, read(Fixtures.fixer(n)));
        for (String n : PAIRS) fixer.put(n, read(Fixtures.fixer(n)));
        Map<String, JsonObject> in = inputs(Fixtures.each(), a[0], Capture.version(Path.of(a[1])).get("world_version").getAsLong(), fixer);
        if (in.isEmpty()) return;
        JsonObject o = new JsonObject();
        in.forEach(o::add);
        Files.writeString(Path.of(a[2]), Capture.GSON.toJson(o));
    }

    /**
     * The probe's input files by name: every committed fixture other than the one being replaced (named by its version) at
     * its own data_version with its own ids, and every fixer file, each whole and one solo file per stat. Empty unless the
     * jar is above every other fixture and one exists, so an in-between capture never probes.
     */
    static Map<String, JsonObject> inputs(List<JsonObject> fixtures, String ver, long jarDv, Map<String, JsonObject> fixer) {
        List<JsonObject> others = fixtures.stream().filter(f -> !Capture.serverVersion(f).equals(ver)).toList();
        if (others.isEmpty() || others.stream().anyMatch(f -> f.get("data_version").getAsLong() >= jarDv)) return Map.of();
        Map<String, JsonObject> out = new TreeMap<>();
        for (JsonObject f : others) {
            JsonObject stats = new JsonObject();
            CATEGORIES.forEach((c, reg) -> {
                JsonObject ids = new JsonObject();
                for (JsonElement id : f.getAsJsonArray(reg)) ids.addProperty(id.getAsString(), 1);
                stats.add("minecraft:" + c, ids);
            });
            add(out, Capture.serverVersion(f), file(stats, f.get("data_version").getAsLong()));
        }
        fixer.forEach((n, file) -> add(out, n, file));
        return out;
    }

    /** name's whole file, and one file per stat holding only that stat at the same DataVersion. */
    static void add(Map<String, JsonObject> out, String name, JsonObject file) {
        out.put(name, file);
        long dv = file.get("DataVersion").getAsLong();
        file.getAsJsonObject("stats").entrySet().forEach(c -> c.getValue().getAsJsonObject().entrySet().forEach(s -> {
            JsonObject ids = new JsonObject(), stats = new JsonObject();
            ids.add(s.getKey(), s.getValue());
            stats.add(c.getKey(), ids);
            out.put(solo(name, c.getKey(), s.getKey()), file(stats, dv));
        }));
    }

    static String solo(String name, String category, String id) { return name + "~" + Capture.bare(category) + "~" + Capture.bare(id); }

    private static JsonObject file(JsonObject stats, long dv) {
        JsonObject f = new JsonObject();
        f.add("stats", stats);
        f.addProperty("DataVersion", dv);
        return f;
    }

    /**
     * stat_fixes for the fixture of the newest jar: every rename, merge and drop the fixer made to the probed fixtures and
     * controls (not the pairs), and their data_versions. Throws unless every control rename is there.
     */
    static JsonObject statFixes(Map<String, JsonObject> inputs, Function<String, JsonObject> out, JsonObject newest) {
        Map<String, JsonObject> fixes = new TreeMap<>();
        Set<Long> dvs = new TreeSet<>();
        inputs.forEach((n, in) -> {
            if (n.contains("~") || PAIRS.contains(n)) return;
            dvs.add(in.get("DataVersion").getAsLong());
            for (JsonObject x : classify(n, in, out, newest)) fixes.put(x.toString(), x);   // the union: one entry per answer
        });
        for (String r : CONTROL_RENAMES) {
            String[] w = r.split(" ");
            if (fixes.values().stream().noneMatch(x -> x.get("old").getAsString().equals("minecraft:" + w[0]) && x.has("new") && x.get("new").getAsString().equals("minecraft:" + w[1])))
                throw new IllegalStateException("the fixer did not rename " + w[0] + " to " + w[1] + ": the probe does not reach this jar's stats fixer");
        }
        JsonObject o = new JsonObject();
        JsonArray d = new JsonArray(), f = new JsonArray();
        dvs.forEach(d::add);
        fixes.values().forEach(f::add);
        o.add("data_versions", d);
        o.add("fixes", f);
        return o;
    }

    /**
     * What the fixer did to one input file, from its solo outputs: each stat X unchanged, dropped (X to nothing), merged
     * (X to Y, where another input stat also lands on Y, Y included) or renamed. reused: X is still in the newest registry.
     * out gives the output for an input name. Throws when the fixer splits or changes a stat, or acts on keys together.
     */
    static List<JsonObject> classify(String name, JsonObject in, Function<String, JsonObject> out, JsonObject newest) {
        Map<String, String> target = new TreeMap<>();   // "category id" -> "category id", or null for a drop
        in.getAsJsonObject("stats").entrySet().forEach(c -> c.getValue().getAsJsonObject().entrySet().forEach(s -> {
            String n = solo(name, c.getKey(), s.getKey());
            JsonObject o = out.apply(n);
            if (o == null) throw new IllegalStateException("no probe output for " + n + ": every input stat must be run alone");
            List<String> keys = keys(o);
            if (keys.size() > 1 || keys.size() == 1 && !(keys.get(0).startsWith(c.getKey() + " ")
                    && o.getAsJsonObject("stats").getAsJsonObject(c.getKey()).get(keys.get(0).split(" ")[1]).equals(s.getValue())))
                throw new IllegalStateException("the fixer split or changed a stat: " + n + " gave " + o.get("stats"));
            target.put(c.getKey() + " " + s.getKey(), keys.isEmpty() ? null : keys.get(0));
        }));
        Set<String> whole = new TreeSet<>(keys(out.apply(name))), targets = new TreeSet<>();
        target.values().forEach(t -> { if (t != null) targets.add(t); });
        if (!whole.equals(targets)) throw new IllegalStateException("the fixer acts on keys together in " + name + ": whole file " + whole + ", one at a time " + targets);
        Map<String, Integer> landings = new HashMap<>();
        target.values().forEach(t -> { if (t != null) landings.merge(t, 1, Integer::sum); });
        List<JsonObject> fixes = new ArrayList<>();
        target.forEach((x, y) -> {
            if (x.equals(y)) return;
            String[] k = x.split(" ");
            JsonObject f = new JsonObject();
            f.addProperty("category", k[0]);
            f.addProperty("old", k[1]);
            if (y != null) f.addProperty("new", y.split(" ")[1]);
            f.addProperty("kind", y == null ? "drop" : landings.get(y) > 1 ? "merge" : "rename");
            f.addProperty("reused", Capture.strings(newest, CATEGORIES.get(Capture.bare(k[0]))).contains(k[1]));
            fixes.add(f);
        });
        return fixes;
    }

    /** Every stat in a stats file, as "category id". */
    private static List<String> keys(JsonObject file) {
        List<String> out = new ArrayList<>();
        file.getAsJsonObject("stats").entrySet().forEach(c -> c.getValue().getAsJsonObject().keySet().forEach(id -> out.add(c.getKey() + " " + id)));
        return out;
    }

    /** custom_stat_units: each custom stat's unit, by matching how the game printed it to how each formatter prints. */
    static JsonObject units(JsonObject probed) {
        JsonObject formatters = probed.getAsJsonObject("formatters"), out = new JsonObject();
        Map<String, String> byText = new HashMap<>();
        for (String u : UNITS) byText.put(formatters.get(u).getAsString(), u);
        if (byText.size() != UNITS.size()) throw new IllegalStateException("two formatters print alike: " + formatters);
        probed.getAsJsonObject("stats").entrySet().forEach(e -> {
            String u = byText.get(e.getValue().getAsString());
            if (u == null) throw new IllegalStateException(e.getKey() + " prints as " + e.getValue() + ", like none of " + formatters + ": a new formatter?");
            out.addProperty(e.getKey(), u);
        });
        return out;
    }

    static JsonObject read(Path p) throws java.io.IOException { return JsonParser.parseString(Files.readString(p)).getAsJsonObject(); }
}
