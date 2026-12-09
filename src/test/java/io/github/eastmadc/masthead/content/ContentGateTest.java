package io.github.eastmadc.masthead.content;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.collect.DeathText;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

/** CI gates on the committed content fixtures and the lists made from them (DESIGN.md, 'New game content and Minecraft updates'). Plain main(); throws on the first failure. */
public final class ContentGateTest {
    public static void main(String[] args) throws Exception {
        List<JsonObject> all = Fixtures.each();
        fixtures(all);
        tags(all.get(all.size() - 1));
        removals(all);
        shippedRelease();
        access(all);
        blocks(all, Files.readAllLines(Path.of("src/main/resources/known-blocks.txt")));
        worldgen(all.get(all.size() - 1));
        List<String> renames = Files.readAllLines(Path.of("src/main/resources/stat-renames.txt"));
        customStats(all, Files.readAllLines(Path.of("src/main/resources/custom-stats.txt")), renames);
        statFixes(all, renames);
        recorded(all.get(all.size() - 1));
        captured(all, Files.readAllLines(Fixtures.captured()));
        eggs(all);
        deaths(all);
        System.out.println("ContentGateTest PASS");
    }

    /** J1(c): every tag the code reads by name is in the newest fixture and not empty. */
    static void tags(JsonObject newest) {
        for (String t : io.github.eastmadc.masthead.construction.KeyRules.TAGS)
            check(newest.getAsJsonObject("block_tags").has(t) && !newest.getAsJsonObject("block_tags").getAsJsonArray(t).isEmpty(), "J1(c): block tag #" + t + " (KeyRules.TAGS) is missing or empty in the newest fixture");
        for (String t : io.github.eastmadc.masthead.collect.Mobs.TAGS)
            check(newest.getAsJsonObject("entity_tags").has(t) && !newest.getAsJsonObject("entity_tags").getAsJsonArray(t).isEmpty(), "J1(c): entity tag #" + t + " (Mobs.TAGS) is missing or empty in the newest fixture");
    }

    /**
     * J1(a): a game id the code names (a string constant or a shipped .yml value) that the newest fixture lacks stays for older
     * servers, unless the game renamed it and the code never names the new id. The kept ones are printed for the J3 reading.
     */
    static void removals(List<JsonObject> all) {
        List<String> problems = new java.util.ArrayList<>(), kept = new java.util.ArrayList<>();
        Ids.removals(all, Ids.code(), Ids.renames(), problems, kept);
        kept.forEach(System.out::println);
        check(problems.isEmpty(), String.join("\n", problems));
        // the rule itself: chain alone fails, chain beside iron_chain stays (on a copy of the fixtures, with made-up code words)
        problems.clear();
        Ids.removals(all, Set.of("chain"), Ids.renames(), problems, kept);
        check(problems.size() == 1 && problems.get(0).contains("renamed to iron_chain"), "J1(a): chain without iron_chain fails: " + problems);
        problems.clear();
        kept.clear();
        Ids.removals(all, Set.of("chain", "iron_chain"), Ids.renames(), problems, kept);
        check(problems.isEmpty() && kept.equals(List.of("chain: removed in " + Capture.serverVersion(all.get(all.size() - 1)) + ", kept for older servers")), "J1(a): chain beside iron_chain stays: " + problems + kept);
        // a mob removed outright from a copied newest, still in an older fixture and a seed: green, with its kept line
        List<JsonObject> copy = new java.util.ArrayList<>(all);
        JsonObject newest = all.get(all.size() - 1).deepCopy();
        newest.getAsJsonArray("entity_type").remove(new com.google.gson.JsonPrimitive("minecraft:husk"));
        copy.set(copy.size() - 1, newest);
        kept.clear();
        Ids.check(copy, "entity_type", List.of("zombie", "husk"), "a seed", Ids.code(), Ids.renames(), problems, kept);
        check(problems.isEmpty() && kept.equals(List.of("husk: removed in " + Capture.serverVersion(newest) + ", kept for older servers")), "J1: a mob gone from the newest stays: " + problems + kept);
        Ids.check(copy, "entity_type", List.of("hsuk"), "a seed", Ids.code(), Ids.renames(), problems, kept);
        check(problems.size() == 1 && problems.get(0).contains("hsuk"), "J1(b): a typo fails: " + problems);
    }

    /** J1(e2): the shipped classes stay Java 21 (class file major 65), whatever the link compile does. */
    static void shippedRelease() throws Exception {
        byte[] b = Files.readAllBytes(Path.of("build/classes/io/github/eastmadc/masthead/Masthead.class"));
        int major = (b[6] & 0xff) << 8 | b[7] & 0xff;
        check(major == 65, "J1(e2): build/classes/.../Masthead.class has class file major " + major + ", not 65 (Java 21): the link compile must write to its own folder");
        // 1.1.1: Spigot checks Masthead.class while loading it, so one Adventure or Paper type there is a stack trace instead of the "needs Paper" line
        String names = new String(b, java.nio.charset.StandardCharsets.ISO_8859_1);
        check(!names.contains("net/kyori/") && !names.contains("io/papermc/"), "Masthead.class names an Adventure or Paper type: send coloured text through Say");
    }

    /** A9: Stats.EGGS is the union of the game's #minecraft:eggs item tag over every committed fixture. */
    static void eggs(List<JsonObject> all) {
        Set<String> tag = new java.util.TreeSet<>();
        for (JsonObject f : all) for (String e : Capture.strings(f.getAsJsonObject("item_tags"), "eggs")) tag.add(Capture.bare(e));
        check(new java.util.TreeSet<>(io.github.eastmadc.masthead.facts.Stats.EGGS).equals(tag), "Stats.EGGS " + io.github.eastmadc.masthead.facts.Stats.EGGS
                + " is not the eggs tag over every fixture " + tag + ": add the new egg to Stats.EGGS (append only)");
    }

    /** Every id is vanilla; the fixtures sort by data_version; sources, effects, potions and enchantments are there. */
    static void fixtures(List<JsonObject> all) {
        long last = -1;
        for (JsonObject f : all) {
            long dv = f.get("data_version").getAsLong();
            check(dv > last, "fixtures sort by data_version: " + dv);
            last = dv;
            for (String s : List.of("server", "paper_api")) {
                JsonObject src = f.getAsJsonObject("sources").getAsJsonObject(s);
                check(src.get("version").getAsString().length() > 0 && src.get("sha256").getAsString().matches("[0-9a-f]{64}"), "sources." + s + " at " + dv);
            }
            for (String k : List.of("mob_effect", "potion", "enchantment")) check(!f.getAsJsonArray(k).isEmpty(), k + " ids at " + dv);
            for (String k : List.of("block", "item", "entity_type", "custom_stat", "stat_type", "mob_effect", "potion", "enchantment", "bed_shaped",
                    "recipe_results", "worldgen_blocks")) vanilla(f.get(k), k, dv);
            for (String k : List.of("block_tags", "entity_tags", "item_tags"))
                f.getAsJsonObject(k).entrySet().forEach(t -> vanilla(t.getValue(), k + "." + t.getKey(), dv));
            f.getAsJsonObject("advancements").keySet().forEach(id -> check(id.startsWith("minecraft:"), "advancement " + id + " at " + dv));
        }
    }

    /**
     * E1, J3(d): known-deaths.txt lists every fixture's death bases, with no "?" line; a goofy line has a label and a reason,
     * and its plain key names nobody; the marks were checked for the version Masthead is tested on. Extra lines stay: the list
     * is append-only, so a base a deleted fixture had keeps its reviewed line for servers still on that version.
     */
    static void deaths(List<JsonObject> all) throws Exception {
        List<String> lines = Files.readAllLines(Path.of("src/main/resources/known-deaths.txt"));
        String tested = Files.readString(Path.of("src/main/resources/tested-up-to.txt")).strip();
        check(lines.get(0).equals("marks-checked " + tested), "known-deaths.txt starts '" + lines.get(0) + "', not 'marks-checked " + tested
                + "': answer J3(d) for every goofy mark (the content.sh report lists the added effects, potions and mobs), then write that line");
        Set<String> listed = new HashSet<>(), marks = new HashSet<>();
        for (String l : lines.subList(1, lines.size())) {
            if (l.isBlank()) continue;
            check(!l.startsWith("?"), "known-deaths.txt: review this line (J3(d)): " + l);
            String[] w = l.split("#", 2)[0].strip().split("\\s+", 3);
            listed.add(w[0]);
            if (w.length == 1) continue;
            check(w[1].equals("goofy") && w.length == 3 && l.contains("#") && !l.split("#", 2)[1].isBlank(), "a goofy line needs a label and a # reason: " + l);
            marks.add(w[0]);
        }
        for (JsonObject f : all) {
            JsonObject deaths = f.getAsJsonObject("deaths");
            long dv = f.get("data_version").getAsLong();
            for (String k : deaths.keySet())
                check(listed.contains(DeathText.base(k)), "death key " + k + " at " + dv + " has no known-deaths.txt line (run tools/content.sh)");
            for (String b : marks)   // a death with an entity uses the bare key and names it as %2$s: never goofy
                check(!deaths.has(b) || !deaths.get(b).getAsString().contains("%2$s"), "goofy " + b + " names someone at " + dv + ": " + deaths.get(b));
        }
    }

    static void vanilla(JsonElement ids, String where, long dv) {
        for (JsonElement e : ids.getAsJsonArray()) check(e.getAsString().startsWith("minecraft:"), where + " holds " + e + " at " + dv);
    }

    /** Only Fixtures.java names the fixture folder or a fixture file, so deleting an in-between fixture breaks no test. */
    static void access(List<JsonObject> all) throws Exception {
        List<String> banned = new java.util.ArrayList<>(List.of("src/test/" + "content"));
        for (JsonObject f : all) {
            String v = f.getAsJsonObject("sources").getAsJsonObject("server").get("version").getAsString();
            banned.add("content" + "/" + v + "/");
            banned.add(v + "/content" + ".json");
        }
        try (Stream<Path> s = Files.walk(Path.of("src/test/java"))) {
            for (Path p : s.filter(x -> x.toString().endsWith(".java") && !x.getFileName().toString().equals("Fixtures.java")).toList()) {
                String text = Files.readString(p);
                for (String b : banned) check(!text.contains(b), p + " names " + b + "; reach fixtures through Fixtures");
            }
        }
    }

    /**
     * known-blocks.txt (G10, J0): every fixture block has a line, none waits for review, a ground or built answer gives its reason,
     * and every block the review rule flags in the newest fixture (Capture.needsReview against the oldest) is answered built, or
     * left out by a ground line. fixtures: oldest first.
     */
    static void blocks(List<JsonObject> all, List<String> lines) {
        Map<String, String> known = new HashMap<>();
        for (String l : lines) if (!l.isBlank() && !l.startsWith("#")) known.put(words(l).get(0).replaceFirst("^\\?", ""), l);
        for (JsonObject f : all) for (String b : Capture.strings(f, "block")) check(known.containsKey(Capture.bare(b)), "known-blocks.txt lists " + b);
        for (String l : known.values()) {
            check(!l.startsWith("?"), "known-blocks.txt: answer the review: " + l);
            if (words(l).contains("ground") || words(l).contains("built")) check(l.contains("#") && !l.split("#", 2)[1].isBlank(), "known-blocks.txt: give the reason: " + l);
        }
        check(words(known.getOrDefault("exposed_copper_chest", "")).contains("built"), "known-blocks.txt: exposed_copper_chest is answered built");
        JsonObject oldest = all.get(0), newest = all.get(all.size() - 1);
        for (String b : Capture.strings(newest, "block")) {
            String id = Capture.bare(b), line = known.get(id);
            if (Capture.needsReview(id, newest, oldest, line))
                check(words(line).contains("built"), "new-blocks gate: " + id + " is new, counts as built and grows in the world or has no recipe: answer it ground or built, with a reason");
        }
    }

    /** Positive control: the newest fixture's worldgen_blocks still sees natural blocks and not builders' ones, so the review rule checks something. */
    static void worldgen(JsonObject newest) {
        Set<String> wg = Capture.strings(newest, "worldgen_blocks"), blocks = Capture.strings(newest, "block");
        for (String b : List.of("stone", "grass_block", "cinnabar", "sulfur", "potent_sulfur", "brittle_ice", "ice_crystal", "icicle", "sulfur_spike"))
            check(!blocks.contains("minecraft:" + b) || wg.contains("minecraft:" + b), "worldgen_blocks holds " + b);
        check(wg.contains("minecraft:stone") && wg.contains("minecraft:grass_block") && !wg.contains("minecraft:oak_planks"), "worldgen_blocks: stone and grass_block, not oak_planks");
    }

    private static List<String> words(String line) { return List.of(line.split("#", 2)[0].trim().split("\\s+")); }

    /** A3: every custom stat a fixture holds has a reviewed line, and each line reads it in the game's unit or holds it. */
    static void customStats(List<JsonObject> all, List<String> file, List<String> renames) {
        Map<String, String> lines = new TreeMap<>();
        for (String l : file) lines.put(Capture.words(l).get(0).replaceFirst("^\\?", ""), l);
        for (JsonObject f : all) for (String s : Capture.strings(f, "custom_stat"))
            check(lines.containsKey(Capture.bare(s)), s + " (Minecraft " + Capture.serverVersion(f) + ") has no line in custom-stats.txt: run tools/content.sh, then clear its ? (J3(a))");
        check(all.get(all.size() - 1).has("custom_stat_units"), "the newest fixture has no custom_stat_units: run tools/content.sh on it with an older fixture committed, so the fixer probe records the game's units");
        Set<String> reused = new HashSet<>();
        for (String r : renames) if (r.startsWith("custom ") && r.endsWith(" reused")) reused.add(r.split(" ")[1]);
        lines.forEach((id, l) -> {
            List<String> w = Capture.words(l);
            boolean reason = l.contains("#") && !l.split("#", 2)[1].isBlank();
            check(!l.startsWith("?"), "custom-stats.txt: " + id + " is not reviewed. J3(a): does it say anything about real-world time, logins or sessions; sleeping, beds or spawn"
                    + " points; what someone built or placed; or anything the paper never says? Is it a gauge? If yes, write hold and a reason. If the game's unit differs from"
                    + " the name rule, write the unit or hold, with a reason. Then take off the ?");
            check(reason || !w.contains("hold") && unit(w) == null, "custom-stats.txt: " + id + " says hold or a unit with no # reason");
            check(!reused.contains(id) || w.contains("reuse-ok") && reason, "custom-stats.txt: the game now uses the id " + id + " for something else (stat-renames.txt):"
                    + " read its new meaning, then write reuse-ok and a reason");
        });
        for (JsonObject f : all) if (f.has("custom_stat_units")) f.getAsJsonObject("custom_stat_units").entrySet().forEach(e -> {
            String id = Capture.bare(e.getKey()), game = e.getValue().getAsString();
            List<String> w = Capture.words(lines.get(id));
            String mine = unit(w) != null ? unit(w) : io.github.eastmadc.masthead.facts.Stats.nameRule(id);
            check(w.contains("hold") || mine.equals(game), "custom-stats.txt: Minecraft " + Capture.serverVersion(f) + " prints " + id + " as " + game + ", but its line reads it as "
                    + mine + ": write the game's unit, or hold, with a reason");
        });
    }

    private static String unit(List<String> words) { return words.stream().filter(FixClassify.UNITS::contains).findFirst().orElse(null); }

    /** J0: the newest fixture's stat_fixes cover every older fixture, and stat-renames.txt holds each rename and merge, reused where the old id is back. */
    static void statFixes(List<JsonObject> all, List<String> renames) {
        JsonObject newest = all.get(all.size() - 1), sf = newest.getAsJsonObject("stat_fixes");
        for (JsonObject f : all.subList(0, all.size() - 1))
            check(sf != null && sf.getAsJsonArray("data_versions").contains(f.get("data_version")), "Minecraft " + Capture.serverVersion(f)
                    + " was never run through the newest jar's stats fixer: run tools/content.sh on the newest version while it is committed");
        Set<String> listed = new HashSet<>(), chain = new HashSet<>();
        for (String r : renames) listed.add(r.replaceFirst(" reused$", ""));
        if (sf != null) for (JsonElement e : sf.getAsJsonArray("fixes")) {
            JsonObject x = e.getAsJsonObject();
            if (!x.has("new")) continue;   // a drop has no line
            String c = Capture.bare(x.get("category").getAsString()), line = c + " " + Capture.bare(x.get("old").getAsString()) + " " + Capture.bare(x.get("new").getAsString());
            check(listed.contains(line), "stat-renames.txt lacks the fixer's '" + line + "': run tools/content.sh");
            if (line.endsWith(" chain iron_chain")) chain.add(c);
        }
        for (String r : renames) {
            String[] w = r.split(" ");
            boolean back = Capture.strings(newest, FixClassify.CATEGORIES.get(w[0])).contains("minecraft:" + w[1]);
            check(back == r.endsWith(" reused"), "stat-renames.txt: '" + r + "' must " + (back ? "" : "not ") + "say reused: the newest version "
                    + (back ? "has " : "has no ") + w[1] + ". Run tools/content.sh");
        }
        if (all.get(0).get("data_version").getAsLong() < 4541)
            check(chain.containsAll(Set.of("mined", "used", "crafted")), "stat_fixes lacks chain -> iron_chain in mined, used and crafted: only " + chain);
    }

    /** J0: every recorded fixer output is tied by sources.txt to the committed input it came from, and to the newest server jar. */
    static void recorded(JsonObject newest) throws Exception {
        Path dir = Fixtures.recorded("");   // the folder
        Map<String, String> src = new HashMap<>();
        for (String l : Files.readAllLines(dir.resolve("sources.txt"))) src.put(l.split(" ")[0], l.split(" ")[1]);
        check(Capture.serverSha(newest).equals(src.get("jar")), "recorded/ comes from another server jar than the newest fixture's: run tools/content.sh on the newest version");
        try (Stream<Path> s = Files.list(dir)) {
            for (Path p : s.toList()) {
                String n = p.getFileName().toString(), base = n.replaceFirst("(~.*)?\\.json$", "");
                if (n.equals("sources.txt")) continue;
                check(src.containsKey(n), "recorded/" + n + " is not in sources.txt");
                if (!n.equals("units.json")) check(src.get(n).equals(Capture.sha256(Fixtures.fixer(base))),
                        "recorded/" + n + " was made from another " + base + ".json than the committed one: run tools/content.sh on the newest version");
            }
        }
    }

    /** J0: every committed fixture has its captured.txt line, so deleting one leaves a record of it. */
    static void captured(List<JsonObject> all, List<String> lines) {
        for (JsonObject f : all) {
            String line = Capture.serverVersion(f) + " " + f.get("data_version").getAsLong() + " " + Capture.serverSha(f);
            check(lines.contains(line), "captured.txt lacks '" + line + "'");
        }
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
