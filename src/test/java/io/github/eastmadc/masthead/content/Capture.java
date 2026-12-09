package io.github.eastmadc.masthead.content;

import io.github.eastmadc.masthead.facts.Stats;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import io.github.eastmadc.masthead.collect.DeathText;
import io.github.eastmadc.masthead.collect.Mobs;
import io.github.eastmadc.masthead.construction.KeyRules;
import org.bukkit.Material;
import org.bukkit.Statistic;
import org.bukkit.block.BlockType;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.EntityType;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.ParameterizedType;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * Writes one content fixture from the data generator's output and the paper-api on the classpath, then merges the
 * reviewed lists in src/main/resources (DESIGN.md, 'New game content and Minecraft updates'). Run by tools/content.sh; build.sh compiles it so CaptureTest runs in CI.
 */
public final class Capture {
    private Capture() {}

    static final String[] REGISTRIES = {"block", "item", "entity_type", "custom_stat", "stat_type", "mob_effect", "potion"};
    // village, trial chamber and preset blocks are builders' blocks, not terrain
    static final Set<String> NOT_TERRAIN = Set.of("structure", "structure_set", "template_pool", "processor_list", "world_preset",
            "flat_level_generator_preset");
    static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    /** args: version, server jar, generator folder (holds generated/ and versions/), output content.json, and the probe folder when FixProbe ran. */
    public static void main(String[] a) throws Exception {
        String ver = a[0];
        JsonObject f = capture(ver, Path.of(a[1]), Path.of(a[2]));
        if (a.length > 4) probed(f, Path.of(a[4]), Path.of(a[1]));
        Path out = Path.of(a[3]);
        Files.createDirectories(out.getParent());
        Files.writeString(out, GSON.toJson(sorted(f)) + "\n");
        List<JsonObject> all = Fixtures.each();
        Path res = Path.of("src/main/resources");
        mergeLists(all, res);
        Path cap = Fixtures.captured();
        String line = ver + " " + f.get("data_version").getAsLong() + " " + serverSha(f);
        Files.write(cap, captured(Files.exists(cap) ? Files.readAllLines(cap) : List.of(), line));
        JsonObject older = null;
        for (JsonObject o : all) if (o.get("data_version").getAsLong() < f.get("data_version").getAsLong()) older = o;
        if (older != null) report(older, f).forEach(System.out::println);
        for (String l : Files.readAllLines(res.resolve("known-deaths.txt"))) if (l.contains(" goofy ")) System.out.println("mark: " + l);
        for (String n : new String[]{"custom-stats.txt", "known-deaths.txt", "known-blocks.txt"})
            for (String l : Files.readAllLines(res.resolve(n))) if (l.startsWith("?")) System.out.println(n + ": " + l);
    }

    static JsonObject capture(String ver, Path jar, Path gen) throws Exception {
        for (Class<?> c : new Class<?>[]{EntityType.class, Material.class, Statistic.class})
            if (!c.isEnum()) throw new IllegalStateException(c.getName() + " is no longer an enum: design that adoption first: Materials and Collector index arrays by ordinal");
        JsonObject version = version(jar);
        if (!version.get("id").getAsString().equals(ver)) throw new IllegalStateException("the server jar is " + version.get("id") + ", not " + ver);
        Path data = gen.resolve("generated/data/minecraft");
        Map<String, List<String>> reg = registries(Files.readString(gen.resolve("generated/reports/registries.json")));

        // the jar pair: this paper-api must describe exactly this server's entities and blocks
        Map<String, Supplier<Class<?>>> types = Mobs.types(EntityType.values());
        Set<String> entities = new TreeSet<>(reg.get("entity_type").stream().map(Capture::bare).toList());
        if (!types.keySet().equals(entities)) throw new IllegalStateException("paper-api does not match the server jar: entity types only in paper-api "
                + types.keySet().stream().filter(t -> !entities.contains(t)).toList() + ", only in the jar " + entities.stream().filter(t -> !types.containsKey(t)).toList());
        Map<String, Field> fields = new TreeMap<>();
        for (Field x : BlockType.class.getFields()) fields.put(x.getName(), x);
        List<String> noField = reg.get("block").stream().filter(b -> !fields.containsKey(bare(b).toUpperCase(Locale.ROOT))).toList();
        if (!noField.isEmpty()) throw new IllegalStateException("paper-api does not match the server jar: no BlockType field for " + noField);

        JsonObject f = new JsonObject();
        f.addProperty("data_version", version.get("world_version").getAsLong());
        Path api = Path.of(EntityType.class.getProtectionDomain().getCodeSource().getLocation().toURI());
        JsonObject sources = new JsonObject();
        sources.add("server", source(ver, jar));
        sources.add("paper_api", source(api.getFileName().toString().replaceFirst("^paper-api-", "").replaceFirst("\\.jar$", ""), api));
        f.add("sources", sources);
        reg.forEach((k, v) -> f.add(k, arr(v)));
        f.add("enchantment", arr(names(data.resolve("enchantment")).stream().map(n -> "minecraft:" + n).toList()));

        Map<String, List<String>> entityTags = addTags(f, data);

        List<String> beds = new ArrayList<>();
        for (Field x : fields.values())
            if (x.getGenericType() instanceof ParameterizedType p && p.getActualTypeArguments()[0] instanceof Class<?> c && Bed.class.isAssignableFrom(c))
                beds.add("minecraft:" + x.getName().toLowerCase(Locale.ROOT));
        f.add("bed_shaped", arr(beds));
        f.add("recipe_results", arr(recipeResults(data.resolve("recipe"))));
        f.add("worldgen_blocks", arr(worldgen(data.resolve("worldgen"), new HashSet<>(reg.get("block")))));

        Map<String, String> lang = new TreeMap<>();
        try (Stream<Path> s = Files.walk(gen.resolve("versions")); ZipFile z = new ZipFile(s.filter(p -> p.toString().endsWith(".jar")).findFirst().orElseThrow().toFile())) {
            JsonObject en = JsonParser.parseString(new String(z.getInputStream(z.getEntry("assets/minecraft/lang/en_us.json")).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
            en.entrySet().forEach(e -> lang.put(e.getKey(), e.getValue().getAsString()));
        }
        JsonObject adv = new JsonObject();
        for (String n : names(data.resolve("advancement"))) {
            JsonObject d = JsonParser.parseString(Files.readString(data.resolve("advancement").resolve(n + ".json"))).getAsJsonObject().getAsJsonObject("display");
            if (d == null) continue;   // recipe unlocks have no display and never show in chat
            JsonObject x = new JsonObject();
            x.addProperty("frame", d.has("frame") ? d.get("frame").getAsString() : "task");
            String key = d.getAsJsonObject("title").get("translate").getAsString();
            if (!lang.containsKey(key)) throw new IllegalStateException("no English for " + key);
            x.addProperty("title", lang.get(key));
            adv.add("minecraft:" + n, x);
        }
        f.add("advancements", adv);
        JsonObject deaths = new JsonObject();
        lang.forEach((k, v) -> { if (k.startsWith("death.")) deaths.addProperty(k, v); });
        f.add("deaths", deaths);

        JsonObject mobs = new JsonObject();
        Mobs.read(types, t -> new HashSet<>(entityTags.getOrDefault(t, List.of()).stream().map(Capture::bare).toList()))
                .forEach((k, v) -> mobs.add(k, arr(v)));
        f.add("mobs", mobs);
        return f;
    }

    /** The server jar's version.json (id, world_version). */
    static JsonObject version(Path jar) throws IOException {
        try (ZipFile z = new ZipFile(jar.toFile())) {
            return JsonParser.parseString(new String(z.getInputStream(z.getEntry("version.json")).readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        }
    }

    /**
     * Adds the probe's answers to f (stat_fixes and custom_stat_units) and rewrites recorded/ from this jar: the outputs of
     * the controls and the pairs, units.json, and sources.txt tying each to its input file and the jar (J0 step 2).
     */
    static void probed(JsonObject f, Path dir, Path jar) throws Exception {
        JsonObject in = FixClassify.read(dir.resolve("inputs.json")), out = FixClassify.read(dir.resolve("outputs.json")), units = FixClassify.read(dir.resolve("units.json"));
        Map<String, JsonObject> inputs = new TreeMap<>();
        in.entrySet().forEach(e -> inputs.put(e.getKey(), e.getValue().getAsJsonObject()));
        f.add("stat_fixes", FixClassify.statFixes(inputs, n -> out.has(n) ? out.getAsJsonObject(n) : null, f));
        f.add("custom_stat_units", FixClassify.units(units));
        Path rec = Fixtures.recorded("");   // the folder
        if (Files.isDirectory(rec)) try (Stream<Path> s = Files.list(rec)) { for (Path p : s.toList()) Files.delete(p); }
        Files.createDirectories(rec);
        List<String> sources = new ArrayList<>();
        for (String n : out.keySet()) {
            String base = n.split("~")[0];
            if (!FixClassify.CONTROLS.contains(base) && !FixClassify.PAIRS.contains(base)) continue;
            Files.writeString(rec.resolve(n + ".json"), GSON.toJson(sorted(out.get(n))) + "\n");
            sources.add(n + ".json " + sha256(Fixtures.fixer(base)));
        }
        units.getAsJsonObject("stats").keySet().retainAll(Set.of("minecraft:fly_one_cm", "minecraft:damage_dealt", "minecraft:play_time", "minecraft:jump"));
        Files.writeString(rec.resolve("units.json"), GSON.toJson(sorted(units)) + "\n");
        sources.add("units.json -");
        sources.add("jar " + sha256(jar));
        Files.write(rec.resolve("sources.txt"), sources.stream().sorted().toList());
    }

    /** The registries Capture records, from the generator's registries.json, each sorted. */
    static Map<String, List<String>> registries(String json) {
        JsonObject r = JsonParser.parseString(json).getAsJsonObject();
        Map<String, List<String>> out = new TreeMap<>();
        for (String k : REGISTRIES) out.put(k, List.copyOf(new TreeSet<>(r.getAsJsonObject("minecraft:" + k).getAsJsonObject("entries").keySet())));
        return out;
    }

    /** Adds block_tags and entity_tags (every tag file, whatever KeyRules reads) and item_tags (eggs only) from data; returns the entity tags. */
    static Map<String, List<String>> addTags(JsonObject f, Path data) throws IOException {
        Map<String, List<String>> blockTags = tags(data.resolve("tags/block")), entityTags = tags(data.resolve("tags/entity_type"));
        f.add("block_tags", map(blockTags));
        f.add("entity_tags", map(entityTags));
        JsonObject itemTags = new JsonObject();
        List<String> eggs = tags(data.resolve("tags/item")).get("eggs");
        if (eggs != null) itemTags.add("eggs", arr(eggs));
        f.add("item_tags", itemTags);
        return entityTags;
    }

    /** Every tag file under dir, by name ("mineable/pickaxe"), with every #reference resolved to its leaf ids. */
    static Map<String, List<String>> tags(Path dir) throws IOException {
        Map<String, JsonArray> raw = new TreeMap<>();
        if (Files.isDirectory(dir)) for (String n : names(dir))
            raw.put(n, JsonParser.parseString(Files.readString(dir.resolve(n + ".json"))).getAsJsonObject().getAsJsonArray("values"));
        Map<String, List<String>> out = new TreeMap<>();
        for (String n : raw.keySet()) out.put(n, List.copyOf(resolve(n, raw)));
        return out;
    }

    private static Set<String> resolve(String name, Map<String, JsonArray> raw) {
        JsonArray values = raw.get(name);
        if (values == null) throw new IllegalStateException("tag #minecraft:" + name + " has no file");
        Set<String> out = new TreeSet<>();
        for (JsonElement e : values) {
            String v = e.isJsonObject() ? e.getAsJsonObject().get("id").getAsString() : e.getAsString();
            if (v.startsWith("#")) out.addAll(resolve(bare(v.substring(1)), raw));
            else out.add(v);
        }
        return out;
    }

    /** Every item a recipe makes. */
    static Set<String> recipeResults(Path dir) throws IOException {
        Set<String> out = new TreeSet<>();
        for (String n : names(dir))
            if (JsonParser.parseString(Files.readString(dir.resolve(n + ".json"))).getAsJsonObject().get("result") instanceof JsonObject r
                    && r.get("id") instanceof JsonPrimitive id) out.add(id.getAsString());
        return out;
    }

    /** Every block id a block state or block field names in the worldgen JSON outside structures and presets. */
    static Set<String> worldgen(Path dir, Set<String> blocks) throws IOException {
        Set<String> out = new TreeSet<>();
        for (String n : names(dir))
            if (!NOT_TERRAIN.contains(n.split("/")[0]))
                states(JsonParser.parseString(Files.readString(dir.resolve(n + ".json"))), "", out);
        out.retainAll(blocks);
        return out;
    }

    private static void states(JsonElement e, String key, Set<String> out) {
        if (e.isJsonPrimitive()) {
            if (key.endsWith("state") || key.endsWith("states") || key.endsWith("block")) out.add(e.getAsString());
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) states(x, key, out);
        } else if (e.isJsonObject()) {
            JsonObject o = e.getAsJsonObject();
            for (String n : new String[]{"Name", "id"}) if (o.get(n) instanceof JsonPrimitive p) out.add(p.getAsString());
            o.entrySet().forEach(x -> states(x.getValue(), x.getKey(), out));
        }
    }

    /**
     * A block added after the oldest fixture that the review must answer: the rules make it a build block that is not ground,
     * its known-blocks line does not say ground, and worldgen places it or no recipe makes it. id is bare ("sulfur").
     */
    public static boolean needsReview(String id, JsonObject fixture, JsonObject oldest, String line) {
        String ns = "minecraft:" + id;
        if (strings(oldest, "block").contains(ns) || line != null && words(line).contains("ground")) return false;
        Set<String> tags = new HashSet<>();
        fixture.getAsJsonObject("block_tags").entrySet().forEach(t -> { if (t.getValue().getAsJsonArray().contains(new JsonPrimitive(ns))) tags.add(t.getKey()); });
        int info = KeyRules.info(id, tags);
        if (KeyRules.cls(info) != KeyRules.BUILT || (info & KeyRules.GROUND) != 0) return false;
        return strings(fixture, "worldgen_blocks").contains(ns) || !strings(fixture, "recipe_results").contains(ns);
    }

    /**
     * Adds every captured id to the reviewed lists in res, append-only: new custom stats, death bases and flagged blocks as
     * "?" lines a person must clear, other new blocks plain. A plain block line is flagged again when a fixture now flags it,
     * so the result does not depend on capture order. Also writes stat-renames.txt (every rename and merge in a fixture's
     * stat_fixes) and tested-up-to.txt. fixtures: oldest first.
     */
    public static void mergeLists(List<JsonObject> fixtures, Path res) throws IOException {
        JsonObject oldest = fixtures.get(0), newest = fixtures.get(fixtures.size() - 1);
        Map<String, List<String>> files = new TreeMap<>();
        Map<String, Map<String, String>> lines = new TreeMap<>();
        for (String n : new String[]{"custom-stats.txt", "known-deaths.txt", "known-blocks.txt"}) {
            List<String> head = new ArrayList<>();
            Map<String, String> byId = new TreeMap<>();
            Path p = res.resolve(n);
            if (Files.exists(p)) for (String l : Files.readAllLines(p)) {
                if (l.isBlank() || l.startsWith("#") || l.startsWith("marks-checked")) head.add(l);   // marks-checked is a person's line
                else byId.put(words(l).get(0).replaceFirst("^\\?", ""), l);
            }
            files.put(n, head);
            lines.put(n, byId);
        }
        Map<String, String> stats = lines.get("custom-stats.txt"), deaths = lines.get("known-deaths.txt"), blocks = lines.get("known-blocks.txt");
        JsonObject units = newest.has("custom_stat_units") ? newest.getAsJsonObject("custom_stat_units") : new JsonObject();
        for (JsonObject f : fixtures) {
            for (String s : strings(f, "custom_stat")) {
                String id = bare(s);
                stats.putIfAbsent(id, "?" + id + "  # new: private, a gauge, or a building hint? game unit "
                        + (units.has(s) ? units.get(s).getAsString() : "not probed") + ", name rule " + Stats.nameRule(id) + ", Stats.unit " + Stats.unit(id));
            }
            for (Map.Entry<String, JsonElement> d : f.getAsJsonObject("deaths").entrySet()) {
                String b = DeathText.base(d.getKey());   // keys are sorted, so a base's own English comes first
                deaths.putIfAbsent(b, "?" + b + "  # " + d.getValue().getAsString());
            }
            for (String s : strings(f, "block")) {
                String id = bare(s), line = blocks.get(id);
                if (line == null) blocks.put(id, (needsReview(id, f, oldest, null) ? "?" : "") + id);
                else if (plain(line) && needsReview(id, f, oldest, line)) blocks.put(id, "?" + line);
            }
        }
        // stat-renames.txt: every rename and merge the fixer made, kept in the order first found; reused re-checked on every line
        Path rp = res.resolve("stat-renames.txt");
        Set<String> renames = new LinkedHashSet<>();
        if (Files.exists(rp)) for (String l : Files.readAllLines(rp)) if (!l.isBlank()) renames.add(l.replaceFirst(" reused$", ""));
        for (JsonObject f : fixtures) if (f.has("stat_fixes")) for (JsonElement e : f.getAsJsonObject("stat_fixes").getAsJsonArray("fixes")) {
            JsonObject x = e.getAsJsonObject();
            if (x.has("new")) renames.add(bare(x.get("category").getAsString()) + " " + bare(x.get("old").getAsString()) + " " + bare(x.get("new").getAsString()));
        }
        List<String> renameLines = new ArrayList<>();
        for (String r : renames) {
            String[] w = r.split(" ");
            boolean reused = strings(newest, FixClassify.CATEGORIES.get(w[0])).contains("minecraft:" + w[1]);
            renameLines.add(reused ? r + " reused" : r);
            // a custom stat whose id the game now uses for something else is read again (J3(a))
            if (reused && w[0].equals("custom") && stats.get(w[1]) instanceof String l && !l.startsWith("?") && !words(l).contains("reuse-ok")) stats.put(w[1], "?" + l);
        }
        Files.write(rp, renameLines);
        for (String n : files.keySet()) {
            List<String> out = new ArrayList<>(files.get(n));
            out.addAll(lines.get(n).values());
            Files.write(res.resolve(n), out);
        }
        String ver = newest.getAsJsonObject("sources").getAsJsonObject("server").get("version").getAsString();
        Files.writeString(res.resolve("tested-up-to.txt"), ver.replaceFirst("^(\\d+\\.\\d+).*", "$1") + "\n");
    }

    /** captured.txt with this capture's line added once, sorted by data_version; existing lines are never changed. */
    static List<String> captured(List<String> lines, String line) {
        List<String> out = new ArrayList<>(lines);
        if (!out.contains(line)) out.add(line);
        out.sort(Comparator.comparingLong(l -> Long.parseLong(l.split(" ")[1])));
        return out;
    }

    /** What changed from older to newer, for the person adopting a version (J3). */
    static List<String> report(JsonObject older, JsonObject newer) {
        List<String> out = new ArrayList<>();
        List<String> keys = new ArrayList<>(Arrays.asList(REGISTRIES));
        keys.add("enchantment");
        for (String k : keys) diff(out, k, strings(older, k), strings(newer, k));
        diff(out, "block families", families(older), families(newer));
        diff(out, "#minecraft:eggs", eggs(older), eggs(newer));
        if (newer.has("stat_fixes")) for (JsonElement e : newer.getAsJsonObject("stat_fixes").getAsJsonArray("fixes")) {
            JsonObject x = e.getAsJsonObject();
            out.add("stat " + x.get("kind").getAsString() + ": " + bare(x.get("category").getAsString()) + " " + bare(x.get("old").getAsString())
                    + (x.has("new") ? " -> " + bare(x.get("new").getAsString()) : "") + (x.get("reused").getAsBoolean() ? " (old id reused)" : ""));
        }
        JsonObject oa = older.getAsJsonObject("advancements");
        newer.getAsJsonObject("advancements").entrySet().forEach(e -> {
            if (!oa.has(e.getKey())) out.add("advancement added: " + e.getKey() + " (" + e.getValue().getAsJsonObject().get("frame").getAsString() + ") " + e.getValue().getAsJsonObject().get("title").getAsString());
        });
        Set<String> oldBases = new HashSet<>();
        older.getAsJsonObject("deaths").keySet().forEach(k -> oldBases.add(DeathText.base(k)));
        newer.getAsJsonObject("deaths").entrySet().forEach(e -> {
            if (!oldBases.contains(DeathText.base(e.getKey()))) out.add("death added: " + e.getKey() + " = " + e.getValue().getAsString());
        });
        JsonObject om = older.getAsJsonObject("mobs");
        newer.getAsJsonObject("mobs").entrySet().forEach(e -> {
            if (!e.getValue().equals(om.get(e.getKey()))) out.add("mob groups: " + e.getKey() + " " + om.get(e.getKey()) + " -> " + e.getValue());
        });
        return out;
    }

    private static void diff(List<String> out, String what, Set<String> older, Set<String> newer) {
        Set<String> added = new TreeSet<>(newer), removed = new TreeSet<>(older);
        added.removeAll(older);
        removed.removeAll(newer);
        if (!added.isEmpty()) out.add(what + " added: " + String.join(", ", added));
        if (!removed.isEmpty()) out.add(what + " removed: " + String.join(", ", removed));
    }

    private static Set<String> families(JsonObject f) {
        Set<String> out = new TreeSet<>();
        strings(f, "block").forEach(b -> out.add(family(bare(b))));
        return out;
    }

    /** J3(b)'s family of a block ("polished_calcite_bricks" -> "calcite_brick"): no stripped_, colour or polished-style prefix, no shape suffix. */
    // shortcut: Families.family's key rules written again (they are private there); share them if the two drift apart
    static String family(String id) {
        String k = id.replaceFirst("^stripped_", "").replaceFirst("_(stairs|slab|wall|fence|fence_gate|door|trapdoor|button|pressure_plate"
                + "|(wall_)?(hanging_)?sign|planks|log|wood|hyphae|leaves)$", "").replaceFirst("bricks$", "brick");
        for (String was = null; !k.equals(was); ) {
            was = k;
            k = k.replaceFirst("^(light_blue|light_gray|white|orange|magenta|yellow|lime|pink|gray|cyan|purple|blue|brown|green|red|black"
                    + "|polished|smooth|chiseled|cut|waxed|weathered|exposed|oxidized)_", "");
        }
        return k;
    }

    private static Set<String> eggs(JsonObject f) {
        JsonObject t = f.getAsJsonObject("item_tags");
        return t.has("eggs") ? strings(t, "eggs") : Set.of();
    }

    /** A known-blocks line with no answer yet: not "?", and nothing but the id before any comment. */
    private static boolean plain(String line) { return !line.startsWith("?") && words(line).size() == 1; }

    static List<String> words(String line) { return Arrays.asList(line.split("#", 2)[0].trim().split("\\s+")); }

    static Set<String> strings(JsonObject o, String key) {
        Set<String> out = new HashSet<>();
        o.getAsJsonArray(key).forEach(e -> out.add(e.getAsString()));
        return out;
    }

    static String bare(String id) { return id.startsWith("minecraft:") ? id.substring(10) : id; }

    /** Every .json file under dir, as its path from dir without ".json", sorted. */
    private static List<String> names(Path dir) throws IOException {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(p -> p.toString().endsWith(".json")).map(p -> dir.relativize(p).toString().replace('\\', '/'))
                    .map(n -> n.substring(0, n.length() - 5)).sorted().toList();
        }
    }

    private static JsonObject source(String version, Path jar) throws Exception {
        JsonObject o = new JsonObject();
        o.addProperty("version", version);
        o.addProperty("sha256", sha256(jar));
        return o;
    }

    static String sha256(Path p) throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(p))); }

    static String serverVersion(JsonObject f) { return f.getAsJsonObject("sources").getAsJsonObject("server").get("version").getAsString(); }

    static String serverSha(JsonObject f) { return f.getAsJsonObject("sources").getAsJsonObject("server").get("sha256").getAsString(); }

    private static JsonArray arr(Collection<String> c) {
        JsonArray a = new JsonArray();
        new TreeSet<>(c).forEach(a::add);
        return a;
    }

    private static JsonObject map(Map<String, List<String>> m) {
        JsonObject o = new JsonObject();
        m.forEach((k, v) -> o.add(k, arr(v)));
        return o;
    }

    /** A copy with every object's keys sorted, so a re-run writes the same bytes. */
    static JsonElement sorted(JsonElement e) {
        if (e.isJsonObject()) {
            JsonObject o = new JsonObject();
            new TreeMap<>(e.getAsJsonObject().asMap()).forEach((k, v) -> o.add(k, sorted(v)));
            return o;
        }
        if (e.isJsonArray()) {
            JsonArray a = new JsonArray();
            e.getAsJsonArray().forEach(x -> a.add(sorted(x)));
            return a;
        }
        return e;
    }
}
