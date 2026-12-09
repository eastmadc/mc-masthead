package io.github.eastmadc.masthead.content;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Capture's pure parts on small made-up generator trees and fixtures (DESIGN.md, 'New game content and Minecraft updates'). Plain main(); throws on the first failure. */
public final class CaptureTest {
    public static void main(String[] args) throws Exception {
        registries();
        families();
        captured();
        worldgen();
        recipes();
        tags();
        blockFlags();
        listsKeepAnswers();
        statLists();
        System.out.println("CaptureTest PASS");
    }

    static void registries() {
        String older = registriesJson("\"minecraft:speed\":{}"), newer = registriesJson("\"minecraft:speed\":{},\"minecraft:freezing\":{}");
        List<String> r = Capture.report(fixture("1.0", 1, Capture.registries(older)), fixture("2.0", 2, Capture.registries(newer)));
        check(r.contains("mob_effect added: minecraft:freezing"), "a new effect is reported: " + r);
        for (String k : new String[]{"mob_effect", "potion"}) {
            check(Capture.strings(Fixtures.newest(), k).contains("minecraft:freezing"), "26.4 has " + k + " freezing");
            check(!Capture.strings(Fixtures.oldest(), k).contains("minecraft:freezing"), "1.21.8 has no " + k + " freezing");
        }
    }

    /** J3(b): a new block family is named once for all its forms; a new form of an old family is not. */
    static void families() {
        JsonObject older = fixture("1.0", 1, Map.of("block", List.of("minecraft:stone", "minecraft:stone_bricks")));
        JsonObject newer = fixture("2.0", 2, Map.of("block", List.of("minecraft:stone", "minecraft:stone_bricks", "minecraft:stone_brick_wall",
                "minecraft:fancy_bricks", "minecraft:fancy_brick_stairs", "minecraft:polished_fancy_brick_slab")));
        List<String> r = Capture.report(older, newer);
        check(r.contains("block families added: fancy_brick"), "one new family, no old one: " + r);
    }

    static void captured() {
        List<String> one = Capture.captured(List.of("26.4 5136 bbb"), "1.21.8 4440 aaa");
        check(one.equals(List.of("1.21.8 4440 aaa", "26.4 5136 bbb")), "a new version's line is added, by data_version: " + one);
        check(Capture.captured(one, "1.21.8 4440 aaa").equals(one), "an existing line is left as it is, once");
    }

    static void worldgen() throws Exception {
        Path w = Files.createTempDirectory("capture-worldgen");
        write(w.resolve("feature/ore.json"), "{\"config\":{\"targets\":[{\"state\":{\"Name\":\"minecraft:stone\",\"Properties\":{}}}]}}");
        write(w.resolve("block_state_provider/podzol.json"), "{\"id\":\"minecraft:podzol\",\"properties\":{\"snowy\":\"false\"}}");
        write(w.resolve("material_rule/bands.json"), "{\"then_run\":{\"type\":\"minecraft:block\",\"result_state\":\"minecraft:cinnabar\"}}");
        write(w.resolve("feature/spike.json"), "{\"config\":{\"pointed_block\":\"minecraft:icicle\",\"potent_sulfur_state\":\"wet\"}}");
        write(w.resolve("processor_list/village.json"), "{\"processors\":[{\"output_state\":{\"Name\":\"minecraft:oak_planks\"}}]}");
        Set<String> blocks = Set.of("minecraft:stone", "minecraft:podzol", "minecraft:cinnabar", "minecraft:icicle", "minecraft:oak_planks");
        Set<String> got = Capture.worldgen(w, blocks);
        check(got.equals(Set.of("minecraft:stone", "minecraft:podzol", "minecraft:cinnabar", "minecraft:icicle")), "worldgen states, no processor list: " + got);
    }

    /** A crafted and a stonecut result count; a special recipe has no result. */
    static void recipes() throws Exception {
        Path r = Files.createTempDirectory("capture-recipes");
        write(r.resolve("oak_planks.json"), "{\"type\":\"minecraft:crafting_shapeless\",\"result\":{\"count\":4,\"id\":\"minecraft:oak_planks\"}}");
        write(r.resolve("stone_bricks_from_stonecutting.json"), "{\"type\":\"minecraft:stonecutting\",\"result\":{\"count\":1,\"id\":\"minecraft:stone_bricks\"}}");
        write(r.resolve("armor_dye.json"), "{\"type\":\"minecraft:crafting_special_armordye\"}");
        Set<String> got = Capture.recipeResults(r);
        check(got.equals(Set.of("minecraft:oak_planks", "minecraft:stone_bricks")), "recipe results: " + got);
    }

    static void tags() throws Exception {
        Path data = Files.createTempDirectory("capture-tags"), t = data.resolve("tags/block");
        write(t.resolve("a.json"), "{\"values\":[\"#minecraft:b\",\"minecraft:x\"]}");
        write(t.resolve("b.json"), "{\"values\":[\"#minecraft:c\"]}");
        write(t.resolve("c.json"), "{\"values\":[\"minecraft:leaf1\",{\"id\":\"minecraft:leaf2\",\"required\":false}]}");
        write(t.resolve("mineable/zz_unlisted.json"), "{\"values\":[\"minecraft:x\"]}");
        JsonObject f = new JsonObject();
        Capture.addTags(f, data);
        check(f.getAsJsonObject("block_tags").has("mineable/zz_unlisted"), "every tag file is captured, listed or not: " + f.getAsJsonObject("block_tags").keySet());
        Map<String, List<String>> got = Capture.tags(t);
        check(got.get("a").equals(List.of("minecraft:leaf1", "minecraft:leaf2", "minecraft:x")), "nested tags resolve to their leaf ids: " + got);
    }

    /** sulfur: worldgen and a recipe; fancy_brick: a recipe only; odd_plant: neither. Capture order must not matter. */
    static void blockFlags() throws Exception {
        JsonObject older = fixture("1.0", 1, Map.of("block", List.of("minecraft:stone")));
        JsonObject newer = fixture("2.0", 2, Map.of("block", List.of("minecraft:stone", "minecraft:sulfur", "minecraft:fancy_brick", "minecraft:odd_plant",
                "minecraft:mossy_ground", "minecraft:odd_sapling"), "worldgen_blocks", List.of("minecraft:stone", "minecraft:sulfur", "minecraft:mossy_ground"),
                "recipe_results", List.of("minecraft:sulfur", "minecraft:fancy_brick")));
        // a ground block worldgen places and a sapling no recipe makes: the tag rules say neither needs review
        for (String[] t : new String[][]{{"dirt", "minecraft:mossy_ground"}, {"saplings", "minecraft:odd_sapling"}}) {
            JsonArray ids = new JsonArray();
            ids.add(t[1]);
            newer.getAsJsonObject("block_tags").add(t[0], ids);
        }
        Path a = Files.createTempDirectory("capture-lists-a"), b = Files.createTempDirectory("capture-lists-b");
        Capture.mergeLists(List.of(older, newer), a);
        List<String> lines = Files.readAllLines(a.resolve("known-blocks.txt"));
        check(lines.equals(List.of("fancy_brick", "mossy_ground", "?odd_plant", "odd_sapling", "stone", "?sulfur")), "new natural or uncraftable blocks flagged: " + lines);
        Capture.mergeLists(List.of(newer), b);
        Capture.mergeLists(List.of(older, newer), b);
        check(Files.readAllLines(b.resolve("known-blocks.txt")).equals(lines), "newer captured first gives the same file");
        check(Files.readString(a.resolve("tested-up-to.txt")).equals("2.0\n"), "tested-up-to is the newest fixture's year.drop");
    }

    /** A person's lines stay byte for byte: marks-checked, a reviewed stat, a reviewed block, and a flagged block's answer or pending "?". */
    static void listsKeepAnswers() throws Exception {
        Path d = Files.createTempDirectory("capture-answers");
        Files.writeString(d.resolve("known-deaths.txt"), "marks-checked 1.21\ndeath.attack.drown goofy drowned # a trap\n");
        Files.writeString(d.resolve("custom-stats.txt"), "jump\n");
        Files.writeString(d.resolve("known-blocks.txt"), "sulfur ground # sulfur caves\nodd_rock built # a reason\n?odd_moss\n");
        // odd_rock and odd_moss: no recipe, no tag, so the merge flags them
        JsonObject f = fixture("1.21.11", 4671, Map.of("block", List.of("minecraft:sulfur", "minecraft:odd_rock", "minecraft:odd_moss"), "worldgen_blocks", List.of("minecraft:sulfur"),
                "custom_stat", List.of("minecraft:jump", "minecraft:fly_one_cm")));
        JsonObject deaths = f.getAsJsonObject("deaths");
        deaths.addProperty("death.attack.drown", "%1$s drowned");
        deaths.addProperty("death.attack.lava", "%1$s tried to swim in lava");
        deaths.addProperty("death.attack.lava.player", "%1$s tried to swim in lava to escape %2$s");
        Capture.mergeLists(List.of(fixture("1.0", 1, Map.of()), f), d);
        check(Files.readAllLines(d.resolve("known-deaths.txt")).equals(List.of("marks-checked 1.21", "death.attack.drown goofy drowned # a trap",
                "?death.attack.lava  # %1$s tried to swim in lava")), "death lines: " + Files.readAllLines(d.resolve("known-deaths.txt")));
        check(Files.readAllLines(d.resolve("custom-stats.txt")).equals(List.of(
                "?fly_one_cm  # new: private, a gauge, or a building hint? game unit not probed, name rule DISTANCE, Stats.unit METRES", "jump")), "stat lines");
        List<String> blocks = Files.readAllLines(d.resolve("known-blocks.txt"));
        check(blocks.equals(List.of("?odd_moss", "odd_rock built # a reason", "sulfur ground # sulfur caves")), "answers and a pending ? are kept: " + blocks);
        check(Files.readString(d.resolve("tested-up-to.txt")).equals("1.21\n"), "year.drop of 1.21.11");
    }

    /**
     * stat-renames.txt keeps its lines in order, gains the fixer's renames and merges (never a drop) and has reused re-checked
     * on every line; a reviewed custom stat whose id is reused goes back to "?" unless it says reuse-ok; a new stat's "?" line
     * names the game's unit; the report names each rename, merge and drop.
     */
    static void statLists() throws Exception {
        Path d = Files.createTempDirectory("capture-stats");
        Files.writeString(d.resolve("stat-renames.txt"), "mined old_rock rock reused\ncustom swim_one_cm walk_on_water_one_cm\n");
        Files.writeString(d.resolve("custom-stats.txt"), "jump reuse-ok # a reason\nswim_one_cm\n");
        JsonObject f = fixture("2.0", 2, Map.of("block", List.of("minecraft:rock"), "custom_stat", List.of("minecraft:fly_one_cm", "minecraft:jump", "minecraft:swim_one_cm")));
        f.add("custom_stat_units", JsonParser.parseString("{\"minecraft:fly_one_cm\":\"DISTANCE\"}"));
        f.add("stat_fixes", JsonParser.parseString("{\"data_versions\":[1],\"fixes\":["
                + "{\"category\":\"minecraft:custom\",\"old\":\"minecraft:jump\",\"new\":\"minecraft:hop\",\"kind\":\"rename\",\"reused\":true},"
                + "{\"category\":\"minecraft:killed\",\"old\":\"minecraft:z\",\"kind\":\"drop\",\"reused\":false},"
                + "{\"category\":\"minecraft:mined\",\"old\":\"minecraft:a\",\"new\":\"minecraft:b\",\"kind\":\"rename\",\"reused\":false},"
                + "{\"category\":\"minecraft:used\",\"old\":\"minecraft:x\",\"new\":\"minecraft:y\",\"kind\":\"merge\",\"reused\":false}]}"));
        Capture.mergeLists(List.of(f), d);
        List<String> renames = Files.readAllLines(d.resolve("stat-renames.txt"));
        check(renames.equals(List.of("mined old_rock rock", "custom swim_one_cm walk_on_water_one_cm reused", "custom jump hop reused", "mined a b", "used x y")),
                "renames kept, appended and re-checked: " + renames);
        List<String> stats = Files.readAllLines(d.resolve("custom-stats.txt"));
        check(stats.equals(List.of("?fly_one_cm  # new: private, a gauge, or a building hint? game unit DISTANCE, name rule DISTANCE, Stats.unit METRES", "jump reuse-ok # a reason", "?swim_one_cm")),
                "a reused id goes back to ? without reuse-ok; a new one names the game's unit: " + stats);
        List<String> r = Capture.report(fixture("1.0", 1, Map.of()), f);
        check(r.containsAll(List.of("stat rename: custom jump -> hop (old id reused)", "stat drop: killed z", "stat rename: mined a -> b", "stat merge: used x -> y")), "report: " + r);
    }

    /** A small registries.json: every registry Capture reads, empty but for the given mob effects. */
    static String registriesJson(String effects) {
        StringBuilder b = new StringBuilder("{\"minecraft:mob_effect\":{\"entries\":{" + effects + "}}");
        for (String k : Capture.REGISTRIES) if (!k.equals("mob_effect")) b.append(",\"minecraft:").append(k).append("\":{\"entries\":{}}");
        return b.append("}").toString();
    }

    /** A fixture with every field Capture reads, empty unless given. */
    static JsonObject fixture(String version, long dataVersion, Map<String, List<String>> lists) {
        JsonObject f = new JsonObject();
        f.addProperty("data_version", dataVersion);
        JsonObject server = new JsonObject();
        server.addProperty("version", version);
        JsonObject sources = new JsonObject();
        sources.add("server", server);
        f.add("sources", sources);
        for (String k : List.of("block", "item", "entity_type", "custom_stat", "stat_type", "mob_effect", "potion", "enchantment", "worldgen_blocks", "recipe_results")) {
            JsonArray a = new JsonArray();
            lists.getOrDefault(k, List.of()).forEach(a::add);
            f.add(k, a);
        }
        for (String k : List.of("block_tags", "item_tags", "advancements", "deaths", "mobs")) f.add(k, new JsonObject());
        return f;
    }

    static void write(Path p, String s) throws Exception {
        Files.createDirectories(p.getParent());
        Files.writeString(p, s);
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
