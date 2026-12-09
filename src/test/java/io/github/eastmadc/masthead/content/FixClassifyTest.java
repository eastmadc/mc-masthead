package io.github.eastmadc.masthead.content;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;

/** FixClassify on the newest jar's recorded fixer outputs and on made-up fixtures (DESIGN.md, 'New game content and Minecraft updates'). No jar. Plain main(); throws on the first failure. */
public final class FixClassifyTest {
    public static void main(String[] args) throws Exception {
        m1();
        m2();
        controls();
        accounting();
        units();
        inputs();
        System.out.println("FixClassifyTest PASS");
    }

    /** Both keys present: the fixer keeps one value, so grass onto short_grass is a merge, not a rename and a drop. */
    static void m1() throws Exception {
        List<String> got = fixes("m1");
        check(got.equals(List.of("merge mined grass short_grass", "merge used grass short_grass")), "m1: " + got);
        check(recorded("m1").getAsJsonObject("stats").getAsJsonObject("minecraft:used").toString().equals("{\"minecraft:short_grass\":40}"),
                "m1 used {short_grass:3, grass:40} -> {short_grass:40}");
    }

    /** One step renames an id and reuses it for another: kelp_top -> kelp -> kelp_plant, melon_block -> melon -> melon_slice. */
    static void m2() throws Exception {
        List<String> got = fixes("m2");
        check(got.equals(List.of("rename custom play_one_minute play_time", "rename custom swim_one_cm walk_on_water_one_cm reused",
                "rename mined kelp kelp_plant reused", "rename mined kelp_top kelp", "rename used melon melon_slice reused",
                "rename used melon_block melon")), "m2: " + got);
    }

    static void controls() throws Exception {
        Map<String, JsonObject> in = new TreeMap<>();
        for (String n : FixClassify.CONTROLS) FixClassify.add(in, n, FixClassify.read(Fixtures.fixer(n)));
        JsonObject sf = FixClassify.statFixes(in, FixClassifyTest::recorded, Fixtures.newest());
        Set<String> got = new TreeSet<>(lines(sf.getAsJsonArray("fixes")));
        check(got.equals(Set.of("rename custom play_one_minute play_time", "rename killed zombie_pigman zombified_piglin", "rename killed_by zombie_pigman zombified_piglin",
                "rename mined grass_path dirt_path", "rename used grass_path dirt_path", "rename used zombie_pigman_spawn_egg zombified_piglin_spawn_egg",
                "rename mined grass short_grass", "rename used grass short_grass", "rename used scute turtle_scute", "rename picked_up scute turtle_scute",
                "rename mined chain iron_chain", "rename used chain iron_chain")), "both controls' renames: " + got);
        check(sf.getAsJsonArray("data_versions").toString().equals("[2500,3578]"), "probed data_versions: " + sf.get("data_versions"));
        in.keySet().removeIf(n -> n.startsWith("control-2500"));
        try {
            FixClassify.statFixes(in, FixClassifyTest::recorded, Fixtures.newest());
            throw new AssertionError("a missing control rename must stop the probe");
        } catch (IllegalStateException e) {
            check(e.getMessage().contains("play_one_minute"), "the missing rename is named: " + e.getMessage());
        }
    }

    /** Every input stat needs its own run; the whole file must be the solo runs put together. */
    static void accounting() throws Exception {
        JsonObject m4 = FixClassify.read(Fixtures.fixer("m4"));
        check(FixClassify.classify("m4", m4, FixClassifyTest::recorded, Fixtures.newest()).size() == 6, "m4: all six old entity ids renamed");
        fails(n -> n.equals("m4~killed~snowman") ? null : recorded(n), "no probe output for m4~killed~snowman");
        fails(n -> n.equals("m4~killed~snowman") ? recorded("m4~killed~cod_mob") : recorded(n), "split or changed");
        fails(n -> n.equals("m4") ? recorded("m1") : recorded(n), "acts on keys together");
    }

    static void units() throws Exception {
        JsonObject u = FixClassify.units(FixClassify.read(Fixtures.recorded("units.json")));
        check(u.toString().equals("{\"minecraft:damage_dealt\":\"DIVIDE_BY_TEN\",\"minecraft:fly_one_cm\":\"DISTANCE\",\"minecraft:jump\":\"DEFAULT\",\"minecraft:play_time\":\"TIME\"}"),
                "the game's units: " + u);
    }

    /** Only the newest jar probes; each older fixture at its own data_version with its own ids, never the one being replaced. */
    static void inputs() {
        JsonObject a = fixture("a", 100, "x1"), b = fixture("b", 200, "x2"), c = fixture("c", 300, "x3");
        JsonObject control = new JsonObject(), cs = new JsonObject(), mined = new JsonObject();
        mined.addProperty("minecraft:grass", 5);
        cs.add("minecraft:mined", mined);
        control.add("stats", cs);
        control.addProperty("DataVersion", 50);
        Map<String, JsonObject> fixer = Map.of("control-x", control);
        for (long jar : new long[]{300, 310}) {
            Map<String, JsonObject> in = FixClassify.inputs(List.of(a, b, c), "c", jar, fixer);
            check(in.keySet().equals(Set.of("a", "a~mined~x1", "a~used~x1", "a~killed~e1", "a~custom~s1", "a~crafted~x1", "a~broken~x1", "a~picked_up~x1",
                    "a~dropped~x1", "a~killed_by~e1", "b", "b~mined~x2", "b~used~x2", "b~killed~e1", "b~custom~s1", "b~crafted~x2", "b~broken~x2",
                    "b~picked_up~x2", "b~dropped~x2", "b~killed_by~e1", "control-x", "control-x~mined~grass")), "jar " + jar + ": a, b and the controls, each whole and solo: " + in.keySet());
            check(in.get("a").get("DataVersion").getAsLong() == 100 && in.get("b~used~x2").get("DataVersion").getAsLong() == 200
                    && in.get("control-x~mined~grass").get("DataVersion").getAsLong() == 50, "each at its own data_version");
            check(in.get("b").toString().equals("{\"stats\":{\"minecraft:mined\":{\"minecraft:x2\":1},\"minecraft:crafted\":{\"minecraft:x2\":1},"
                    + "\"minecraft:used\":{\"minecraft:x2\":1},\"minecraft:broken\":{\"minecraft:x2\":1},\"minecraft:picked_up\":{\"minecraft:x2\":1},"
                    + "\"minecraft:dropped\":{\"minecraft:x2\":1},\"minecraft:killed\":{\"minecraft:e1\":1},\"minecraft:killed_by\":{\"minecraft:e1\":1},"
                    + "\"minecraft:custom\":{\"minecraft:s1\":1}},\"DataVersion\":200}"), "b holds only its own ids: " + in.get("b"));
        }
        check(FixClassify.inputs(List.of(a, c), "b", 200, fixer).isEmpty(), "an in-between capture never probes");
        check(FixClassify.inputs(List.of(c), "c", 400, fixer).isEmpty(), "nothing older, nothing to probe");
    }

    static List<String> fixes(String name) throws Exception {
        return lines(FixClassify.classify(name, FixClassify.read(Fixtures.fixer(name)), FixClassifyTest::recorded, Fixtures.newest()));
    }

    static List<String> lines(Iterable<? extends JsonElement> fixes) {
        List<String> out = new ArrayList<>();
        for (JsonElement e : fixes) {
            JsonObject x = e.getAsJsonObject();
            out.add(x.get("kind").getAsString() + " " + Capture.bare(x.get("category").getAsString()) + " " + Capture.bare(x.get("old").getAsString())
                    + (x.has("new") ? " " + Capture.bare(x.get("new").getAsString()) : "") + (x.get("reused").getAsBoolean() ? " reused" : ""));
        }
        out.sort(null);
        return out;
    }

    static JsonObject recorded(String name) {
        try {
            return Files.exists(Fixtures.recorded(name + ".json")) ? FixClassify.read(Fixtures.recorded(name + ".json")) : null;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static void fails(Function<String, JsonObject> out, String why) throws Exception {
        try {
            FixClassify.classify("m4", FixClassify.read(Fixtures.fixer("m4")), out, Fixtures.newest());
        } catch (IllegalStateException e) {
            check(e.getMessage().contains(why), "fails with '" + why + "': " + e.getMessage());
            return;
        }
        throw new AssertionError("classify should fail: " + why);
    }

    /** A made-up fixture whose block and item is id, entity e1 and custom stat s1. */
    static JsonObject fixture(String version, long dv, String id) {
        return CaptureTest.fixture(version, dv, Map.of("block", List.of("minecraft:" + id), "item", List.of("minecraft:" + id),
                "entity_type", List.of("minecraft:e1"), "custom_stat", List.of("minecraft:s1")));
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
