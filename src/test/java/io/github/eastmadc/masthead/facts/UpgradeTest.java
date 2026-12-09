package io.github.eastmadc.masthead.facts;

import io.github.eastmadc.masthead.config.Settings;
import io.github.eastmadc.masthead.construction.KeyRules;
import io.github.eastmadc.masthead.construction.KindDeskTest;
import io.github.eastmadc.masthead.content.Fixtures;
import io.github.eastmadc.masthead.edition.Fallback;
import io.github.eastmadc.masthead.edition.Lexicon;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Stats across Minecraft updates (A1, A2, A5, U1, I3): the game's own fixer outputs, adoption pairs built from the newest
 * fixture's stat_fixes, injected lists and controls. Every facts block passes the invariant walker. Plain main(); exit 1 on a failure.
 */
public final class UpgradeTest {
    static int checks, failures;
    static final LocalDate DAY = LocalDate.of(2026, 12, 9), SUNDAY = LocalDate.of(2026, 12, 13);
    static final LocalTime AT = LocalTime.of(5, 30);
    static final Map<String, String> NAMES = Map.of("a", "fellow_kai", "b", "fellow_mia", "c", "fellow_ola", "d", "fellow_ben");
    static final String KAI = "fellow_kai", MIA = "fellow_mia";
    static Path root;
    static int dirs;

    public static void main(String[] args) throws Exception {
        root = Files.createTempDirectory("upgrade");
        customStats();
        categories();
        cutting();
        pairs();
        injected();
        fakeFixtures();
        controls();
        blockUses();
        futureContent();
        walker();
        System.out.println(failures == 0 ? "UpgradeTest PASS (" + checks + " checks)" : "UpgradeTest: " + failures + " FAILED");
        System.exit(failures == 0 ? 0 : 1);
    }

    // ------------------------------------------------------------ A1: custom stats, units, old spellings

    static void customStats() throws Exception {
        Map<String, JsonObject> b = Map.of("a", f(5136, "custom.play_time", 0, "custom.total_world_time", 0));
        Map<String, JsonObject> a = Map.of("a", f(5136, "custom.play_time", 72000, "custom.total_world_time", 72000, "custom.jump", 40, "custom.walk_one_cm", 5000,
                "custom.eat_cake_slice", 4, "custom.pot_flower", 3, "custom.damage_dealt", 5000, "custom.damage_absorbed", 300, "custom.fly_one_cm", 90000,
                "custom.sleep_in_bed", 2, "custom.sleep_in_straw_bed", 3, "custom.sneak_time", 246000, "custom.leave_game", 777, "custom.time_since_death", 99999));
        Run r = run(Stats.LISTS, b, a);
        JsonObject row = r.json.getAsJsonObject(KAI);
        check(row.get("play_min").getAsDouble() == 60, "A1: play_min 60: " + row);
        check(row.getAsJsonObject("other_stats").toString().equals("{\"fly_m\":900,\"damage_dealt\":500,\"damage_absorbed\":30,\"pot_flower\":3}"), "A1: other_stats exactly: " + row);
        for (String x : List.of("246000", "205", "777", "99999")) check(!row.toString().contains(x), "A1: the row holds no " + x);
        check(r.seen.stats.isEmpty() && r.seen.distances.isEmpty(), "A1: reviewed ids, held or not, are not in the note: " + r.seen.stats + r.seen.distances);
        // rounding, half-even, of the raw change; a change that rounds to 0 is dropped
        String[][] round = {{"fly_one_cm", "40", null}, {"climb_one_cm", "49", null}, {"damage_dealt", "4", null}, {"fly_one_cm", "60", "fly_m 1"}, {"fly_one_cm", "250", "fly_m 2"}};
        for (String[] x : round) {
            Run q = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom." + x[0], 1000)), Map.of("a", f(5136, "custom.play_time", 1200, "custom." + x[0], 1000 + Long.parseLong(x[1]))));
            JsonObject o = q.json.getAsJsonObject(KAI).getAsJsonObject("other_stats");
            String got = o == null ? null : o.keySet().iterator().next() + " " + o.entrySet().iterator().next().getValue();
            check(java.util.Objects.equals(got, x[2]), "A1 rounding: " + x[0] + " +" + x[1] + " gives " + got);
        }
        Run drift = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.fly_one_cm", 9_999_950)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.fly_one_cm", 10_000_049)));
        check(drift.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"fly_m\":1}"), "A1 drift: subtracted raw: " + drift.json);
        // new and held: an injected TIME line holds; unreviewed ids are held and named in the note, a sleep word too; a TIME line is not
        Stats.Lists time = lists("frozen_duration TIME # made up");
        Run nh = run(time, Map.of("a", f(5136, "custom.play_time", 0)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.frozen_duration", 72000, "custom.glide_cm", 5000,
                "custom.join_game", 6, "custom.nap_in_hammock", 2, "custom.sleep_in_hammock", 3)));
        check(!nh.json.toString().contains("frozen") && !nh.json.toString().contains("glide") && !nh.json.toString().contains("join_game") && !nh.json.toString().contains("hammock"),
                "A1: new and held ids are not in the facts: " + nh.json);
        check(nh.seen.stats.equals(new TreeSet<>(List.of("minecraft:glide_cm", "minecraft:join_game", "minecraft:nap_in_hammock", "minecraft:sleep_in_hammock"))),
                "A1: the note names the new ids, a sleep word too, not frozen_duration: " + nh.seen.stats);
        // every hold line of the real list, at 900000 plus its line number, is nowhere in the facts
        List<String> lines = Files.readAllLines(Path.of("src/main/resources/custom-stats.txt"));
        Map<String, Integer> held = new LinkedHashMap<>();
        for (int i = 0; i < lines.size(); i++) if (lines.get(i).contains(" hold")) held.put(lines.get(i).split(" ")[0], 900_000 + i + 1);
        List<Object> kv = new ArrayList<>(List.of("custom.play_time", 1200));
        held.forEach((id, v) -> kv.addAll(List.of("custom." + id, v)));
        String hd = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0)), Map.of("a", f(5136, kv.toArray()))).json.toString();
        check(held.keySet().containsAll(List.of("drop", "leave_game")), "A1: the hold lines: " + held);
        held.forEach((id, v) -> check(!hd.contains(String.valueOf(v)) && !hd.contains("\"" + id + "\""), "A1: held " + id + " is nowhere in the facts: " + hd));
        // a new distance on the newest version prints as one, and the note says so
        int dv = Fixtures.newest().get("data_version").getAsInt();
        Run mount1 = run(Stats.LISTS, Map.of("a", f(dv, "custom.play_time", 0, "custom.horse_one_cm", 5000)), Map.of("a", f(dv + 1, "custom.play_time", 1200, "custom.mount_one_cm", 5000)));
        Run mount2 = run(Stats.LISTS, Map.of("a", f(dv + 1, "custom.play_time", 1200, "custom.mount_one_cm", 5000)), Map.of("a", f(dv + 1, "custom.play_time", 2400, "custom.mount_one_cm", 9000)));
        check(mount1.seen.distances.equals(Set.of("minecraft:mount_one_cm")) && mount1.seen.stats.isEmpty(), "A1: the note names mount_one_cm as a distance: " + mount1.seen.distances);
        check(mount2.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").get("mount_m").getAsLong() == 40, "A1: the next day mount_m is in other_stats: " + mount2.json);
        // the game's zero: a newcomer with no deaths key reads deaths 0, and backs "free kills"; no strider_one_cm reads strider_m 0
        Path d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("b", f(5136, "custom.play_time", 1200)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("b", f(5136, "custom.play_time", 2400), "a", f(5136, "custom.play_time", 72000, "custom.mob_kills", 12, "killed.zombie", 12)));
        join(d, DAY, KAI);
        JsonObject fz = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        JsonObject zt = fz.getAsJsonObject("today").getAsJsonObject(KAI);
        check(zt.has("deaths") && zt.get("deaths").getAsLong() == 0 && fz.getAsJsonObject("season_totals").getAsJsonObject(KAI).get("deaths").getAsLong() == 0
                && zt.has("strider_m") && zt.get("strider_m").getAsDouble() == 0, "A1: the game's zero: " + zt);
        check(Lexicon.palette(settings("", "chicken", false), fz).slang().stream().anyMatch(x -> x.startsWith("- free:")), "A1: deaths 0 backs free kills: " + Lexicon.palette(settings("", "chicken", false), fz).slang());
        // old spellings from the game's fixer, and derived from injected lines
        check(Py.round(read(Stats.LISTS, f(2500, "custom.play_one_minute", 72000)).nums.get("play_min")) == 60, "A1: play_one_minute reads as play time");
        Run old = run(Stats.LISTS, Map.of("a", f(2500, "custom.play_one_minute", 0)), Map.of("a", f(2500, "custom.play_one_minute", 72000)));
        check(old.seen.stats.isEmpty(), "A1: an old spelling a named number reads is not in the note: " + old.seen.stats);
        Stats.Lists jmp = lists("", "custom jmp jump");
        check(read(jmp, f(5136, "custom.jmp", 5000)).num("jumps") == 5000 && read(jmp, f(5136, "custom.jump", 7, "custom.jmp", 5000)).num("jumps") == 7, "A1: a derived old spelling");
        check(read(lists("", "custom jmp jump reused"), f(5136, "custom.jmp", 5000)).num("jumps") == 0, "A1: a reused line is not an old spelling");
        check(read(lists("", "mined jmp jump"), f(5136, "custom.jmp", 5000)).num("jumps") == 0, "A1: an old spelling is read only in its own category");
        Stats.Lists hop = lists("", "custom jmp hop", "custom jmp jump", "custom hop jump");
        check(read(hop, f(5136, "custom.jmp", 5000)).num("jumps") == 5000 && read(hop, f(5136, "custom.hop", 7)).num("jumps") == 7, "A1: several old spellings");
    }

    // ------------------------------------------------------------ A2: categories

    static void categories() throws Exception {
        Path d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 1200, "killed_by.player", 1), "b", f(5136, "custom.play_time", 1200)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 2400, "killed_by.player", 2, "killed_by.zombie", 2),
                "b", f(5136, "custom.play_time", 2400, "killed_by.frostbite", 3, "picked_up.dirt", 50, "dropped.dirt", 3, "tamed.wolf", 4)));
        JsonObject fa = facts(d, settings(MIA, "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(fa.getAsJsonObject("today").getAsJsonObject(MIA).getAsJsonObject("killed_by_mob").toString().equals("{\"frostbite\":3}")
                && fa.getAsJsonObject("owner").getAsJsonObject("season").getAsJsonObject("top_killed_by_mob").toString().equals("{\"frostbite\":3}"), "A2: killed_by reaches killed_by_mob: " + fa.get("owner"));
        JsonObject fb = facts(d, settings(KAI, "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(fb.getAsJsonObject("today").getAsJsonObject(KAI).getAsJsonObject("killed_by_mob").toString().equals("{\"zombie\":2}")
                && fb.getAsJsonObject("owner").getAsJsonObject("season").getAsJsonObject("top_killed_by_mob").toString().equals("{\"zombie\":2}"), "A2: no player in either map: " + fb.get("owner"));
        check(!fa.toString().contains("picked_up") && !fa.toString().contains("dropped") && !fa.toString().contains("tamed") && !fa.toString().contains("\"dirt\""), "A2: picked_up, dropped and a new type are not in the facts");
        Run r = run(Stats.LISTS, Map.of("b", f(5136, "custom.play_time", 0)), Map.of("b", f(5136, "custom.play_time", 1200, "picked_up.dirt", 50, "dropped.dirt", 3, "tamed.wolf", 4)));
        check(r.seen.types.equals(Set.of("minecraft:tamed")) && r.seen.stats.isEmpty(), "A2: the note names tamed once, picked_up and dropped never: " + r.seen.types);
    }

    // ------------------------------------------------------------ A5: cutting and ordering

    static void cutting() throws Exception {
        // 20 killed types, wither 1 not a first: 15 in the facts, Awards see the wither
        List<Object> b = new ArrayList<>(List.of("custom.play_time", 0, "killed.wither", 5)), a = new ArrayList<>(List.of("custom.play_time", 1200, "killed.wither", 6));
        for (int i = 1; i <= 19; i++) { b.addAll(List.of("killed.k" + i, 100)); a.addAll(List.of("killed.k" + i, 101 + i)); }
        Run r = run(Stats.LISTS, Map.of("a", f(5136, b.toArray())), Map.of("a", f(5136, a.toArray())));
        JsonObject k = r.json.getAsJsonObject(KAI).getAsJsonObject("killed");
        check(k.size() == 15 && !k.has("wither") && r.today.get(KAI).map("killed").get("wither") == 1, "A5: 15 in the facts, the whole day for Awards: " + k);
        // frostbite 1 as a first and zombie 200: frostbite kept, after zombie
        b = new ArrayList<>(List.of("custom.play_time", 0, "killed.zombie", 100));
        a = new ArrayList<>(List.of("custom.play_time", 1200, "killed.zombie", 300, "killed.frostbite", 1));
        for (int i = 1; i <= 18; i++) { b.addAll(List.of("killed.k" + i, 100)); a.addAll(List.of("killed.k" + i, 101 + i)); }
        k = run(Stats.LISTS, Map.of("a", f(5136, b.toArray())), Map.of("a", f(5136, a.toArray()))).json.getAsJsonObject(KAI).getAsJsonObject("killed");
        List<String> order = new ArrayList<>(k.keySet());
        check(k.size() == 15 && order.indexOf("frostbite") > order.indexOf("zombie") && order.get(0).equals("zombie"), "A5: a first is kept, written after bigger changes: " + order);
        // 20 firsts: the 15 largest
        a = new ArrayList<>(List.of("custom.play_time", 1200));
        for (int i = 1; i <= 20; i++) a.addAll(List.of("killed.k" + i, i));
        k = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0)), Map.of("a", f(5136, a.toArray()))).json.getAsJsonObject(KAI).getAsJsonObject("killed");
        check(k.size() == 15 && !k.has("k5") && k.has("k6"), "A5: 20 firsts keep the 15 largest: " + k);
        // player 1 as a first among 20 types at 2 or more: ranked by count, so not kept
        b = new ArrayList<>(List.of("custom.play_time", 0));
        a = new ArrayList<>(List.of("custom.play_time", 1200, "killed.player", 1));
        for (int i = 1; i <= 20; i++) { b.addAll(List.of("killed.k" + i, 100)); a.addAll(List.of("killed.k" + i, 102 + i)); }
        k = run(Stats.LISTS, Map.of("a", f(5136, b.toArray())), Map.of("a", f(5136, a.toArray()))).json.getAsJsonObject(KAI).getAsJsonObject("killed");
        check(!k.has("player"), "A5: player is never kept as a first: " + k);
        // many small firsts on update day: torch and hopper stay first and second, then the first 13 new items by key
        List<String> fresh = new ArrayList<>();
        Set<String> old = Fixtures.oldest().getAsJsonArray("item").asList().stream().map(JsonElement::getAsString).collect(java.util.stream.Collectors.toSet());
        for (JsonElement e : Fixtures.newest().getAsJsonArray("recipe_results")) if (!old.contains(e.getAsString()) && Fixtures.newest().getAsJsonArray("item").contains(e)) fresh.add(e.getAsString().substring(10));
        fresh = new ArrayList<>(new TreeSet<>(fresh));
        for (int i = 0; fresh.size() < 16; i++) fresh.add(String.format("new_item_%02d", i));
        fresh = new ArrayList<>(fresh.subList(0, 16));
        List<Object> ca = new ArrayList<>(List.of("custom.play_time", 2400, "crafted.torch", 620, "crafted.hopper", 112));
        for (int i = 15; i >= 0; i--) ca.addAll(List.of("crafted." + fresh.get(i), 1));   // built in reverse key order
        Path d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 1200, "crafted.torch", 500, "crafted.hopper", 100)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, ca.toArray())));
        JsonObject fm = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        List<String> want = new ArrayList<>(List.of("torch", "hopper"));
        want.addAll(fresh.subList(0, 13));
        check(new ArrayList<>(fm.getAsJsonObject("today").getAsJsonObject(KAI).getAsJsonObject("crafted").keySet()).equals(want), "A5: torch, hopper, then 13 firsts by key: "
                + fm.getAsJsonObject("today").getAsJsonObject(KAI).getAsJsonObject("crafted").keySet());
        List<String> reads = Lexicon.palette(settings("", "chicken", false), fm).reads();
        check(reads.stream().anyMatch(x -> x.startsWith("- spawn-proofing")) && reads.stream().anyMatch(x -> x.startsWith("- a storage or sorter day")), "A5: Lexicon still offers both reads: " + reads);
        // a busy veteran day: other_stats by the share of the lifetime done today
        List<Object> vb = new ArrayList<>(List.of("custom.play_time", 0)), va = new ArrayList<>(List.of("custom.play_time", 1200));
        Object[][] busy = {{"fly_one_cm", 150000, 9_000_000}, {"fall_one_cm", 30000, 4_000_000}, {"damage_dealt", 900, 90_000}, {"open_chest", 40, 5000}, {"pot_flower", 1, 1},
                {"target_hit", 2, 2}, {"clean_banner", 1, 1}, {"open_barrel", 3, 10}, {"interact_with_loom", 1, 4}};
        for (Object[] x : busy) { vb.addAll(List.of("custom." + x[0], (int) x[2] - (int) x[1])); va.addAll(List.of("custom." + x[0], x[2])); }
        for (String x : List.of("interact_with_anvil", "interact_with_beacon", "interact_with_blast_furnace", "interact_with_brewingstand", "interact_with_campfire",
                "interact_with_cartography_table", "interact_with_crafting_table", "interact_with_furnace", "interact_with_grindstone", "interact_with_lectern",
                "interact_with_smithing_table", "interact_with_smoker", "interact_with_stonecutter", "clean_armor")) { vb.addAll(List.of("custom." + x, 999)); va.addAll(List.of("custom." + x, 1000)); }
        check(va.size() == 2 * 24, "A5: 23 custom changes");
        r = run(Stats.LISTS, Map.of("a", f(5136, vb.toArray())), Map.of("a", f(5136, va.toArray())));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"target_hit\":2,\"clean_banner\":1,\"pot_flower\":1,\"open_barrel\":3,\"interact_with_loom\":1}"),
                "A5: a busy veteran day: " + r.json.getAsJsonObject(KAI).get("other_stats"));
        // a first climb ranks first (share 1.0) but prints as 0 m: it is dropped before the cap, so five others still show
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.clean_banner", 1, "custom.target_hit", 3, "custom.pot_flower", 3, "custom.open_barrel", 9,
                "custom.interact_with_loom", 19)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.climb_one_cm", 40, "custom.clean_banner", 2, "custom.target_hit", 5,
                "custom.pot_flower", 4, "custom.open_barrel", 10, "custom.interact_with_loom", 20)));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"clean_banner\":1,\"target_hit\":2,\"pot_flower\":1,\"open_barrel\":1,\"interact_with_loom\":1}"),
                "A5: a 0 is dropped before the cap of 5: " + r.json.getAsJsonObject(KAI).get("other_stats"));
        // firsts tie: the larger change in display units, then the key
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.ride_x_one_cm", 150000, "custom.clean_banner", 1,
                "custom.clean_shulker_box", 1, "custom.fill_cauldron", 1, "custom.interact_with_anvil", 1, "custom.open_barrel", 1)));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"ride_x_m\":1500,\"clean_banner\":1,\"clean_shulker_box\":1,\"fill_cauldron\":1,\"interact_with_anvil\":1}"),
                "A5: firsts tie: " + r.json.getAsJsonObject(KAI).get("other_stats"));
        // a newcomer: no other_stats, and in new_players
        d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("b", f(5136, "custom.play_time", 1200)));
        List<Object> nc = new ArrayList<>(List.of("custom.play_time", 2400));
        for (String x : List.of("clean_banner", "clean_armor", "fill_cauldron", "open_barrel", "open_chest", "pot_flower", "target_hit", "interact_with_anvil", "interact_with_loom",
                "interact_with_smoker", "interact_with_furnace", "interact_with_lectern")) nc.addAll(List.of("custom." + x, 1));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("b", f(5136, "custom.play_time", 2400), "a", f(5136, nc.toArray())));
        join(d, DAY, KAI);
        JsonObject fn = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(!fn.getAsJsonObject("today").getAsJsonObject(KAI).has("other_stats") && fn.getAsJsonArray("new_players").contains(new JsonPrimitive(KAI)), "A5: a newcomer gets no other_stats: " + fn.get("today"));
        // a lifetime at or below 0 (a totem pop's negative damage_dealt) never throws
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.damage_dealt", -5)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.damage_dealt", 45)));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"damage_dealt\":5}"), "A5: -5 to 45 gives 5: " + r.json);
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.damage_dealt", -5)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.damage_dealt", 0)));
        check(!r.json.getAsJsonObject(KAI).has("other_stats"), "A5: -5 to 0 rounds away: " + r.json);
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.damage_dealt", -100, "custom.fill_cauldron", 0, "custom.interact_with_anvil", 0,
                "custom.open_barrel", 0, "custom.pot_flower", 0, "custom.target_hit", 0)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.damage_dealt", -2,
                "custom.fill_cauldron", 1, "custom.interact_with_anvil", 1, "custom.open_barrel", 1, "custom.pot_flower", 1, "custom.target_hit", 1)));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("other_stats").toString().equals("{\"damage_dealt\":10,\"fill_cauldron\":1,\"interact_with_anvil\":1,\"open_barrel\":1,\"pot_flower\":1}"),
                "A5: the clamp: " + r.json.getAsJsonObject(KAI).get("other_stats"));
    }

    // ------------------------------------------------------------ U1: the game's fixer outputs (real list), with the overlay

    static void pairs() throws Exception {
        for (String n : List.of("m1", "m2", "m4", "control-3578", "control-2500")) {
            JsonObject[] p = fixerPair(n);
            Path d = dir();
            List<String> log = new ArrayList<>();
            Map<String, JsonObject> before = new LinkedHashMap<>(Map.of("a", p[0])), after = new LinkedHashMap<>(Map.of("a", p[1]));
            if (n.equals("m1")) {   // a second player who mined 40 stone
                before.put("b", f(5136, "custom.play_time", 600000));
                after.put("b", f(5136, "custom.play_time", 601200, "mined.stone", 40));
            }
            snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), before);
            snap(d.resolve("stats").resolve(DAY.toString()), after);
            Settings s = settings("", n.equals("m4") ? "snow_golem" : "chicken", false);
            JsonObject fx = facts(d, s, DAY, Set.of(), log);
            JsonObject t = fx.getAsJsonObject("today").getAsJsonObject(KAI);
            check(t != null && t.get("play_min").getAsDouble() == 1 && t.getAsJsonObject("broken").toString().equals("{\"wooden_pickaxe\":1}"), "U1 positive control, " + n + ": " + t);
            int bv = p[0].get("DataVersion").getAsInt(), av = p[1].get("DataVersion").getAsInt();
            Set<String> rebased = rebasedOf(d);
            switch (n) {
                case "m4" -> {
                    check(t.getAsJsonObject("killed").isEmpty() && t.getAsJsonObject("killed_by_mob").isEmpty() && !rebased.contains("custom"), "U1 m4: killed and killed_by_mob empty, custom not rebased: " + t + rebased);
                    check(!fx.getAsJsonObject("chicken_watch").getAsJsonObject("today").getAsJsonObject("by_player").has(KAI), "U1 m4: no snow_golem watch entry: " + fx.get("chicken_watch"));
                }
                case "m1" -> {
                    check(rebased.equals(Set.of("mined", "used")) && t.getAsJsonObject("used").isEmpty() && t.getAsJsonObject("mined").isEmpty() && !t.has("blocks_mined"), "U1 m1: the merge rebases: " + t + rebased);
                    check(log.equals(List.of("rebased mined " + bv + "→" + av + ": 1 players", "rebased used " + bv + "→" + av + ": 1 players")), "U1 m1: the log lines: " + log);
                    String html = Fallback.edition(s, fx);
                    check(highlight(html, KAI).equals("1|0|-|0") && highlight(html, MIA).equals("1|0|40|0"), "U1 m1: Highlights shows - for the rebased number: " + highlight(html, KAI) + " " + highlight(html, MIA));
                }
                case "m2" -> check(rebased.equals(Set.of("mined", "used", "custom")) && t.getAsJsonObject("mined").isEmpty(), "U1 m2: mined, used and custom rebased, no +5 on kelp: " + t + rebased);
                case "control-3578" -> {
                    check(rebased.isEmpty() && t.getAsJsonObject("mined").isEmpty() && t.getAsJsonObject("used").isEmpty() && t.getAsJsonObject("killed").isEmpty(), "U1 control-3578: moved, nothing rebased, no gains: " + t);
                    check(log.equals(List.of("moved known renames: 1 players")), "U1 control-3578: the log: " + log);
                }
                case "control-2500" -> check(rebased.isEmpty() && t.getAsJsonObject("killed").isEmpty() && t.getAsJsonObject("used").isEmpty(), "U1 control-2500: moved, no gains: " + t);
                default -> { }
            }
            if (!n.equals("m1")) continue;
            // the same pair on a Sunday, the weekly base the same snapshot: each line once plain, once with "week "
            Path w = dir();
            snap(w.resolve("stats").resolve(SUNDAY.minusDays(1).toString()), before);
            snap(w.resolve("stats").resolve(SUNDAY.toString()), after);
            List<String> wl = new ArrayList<>();
            facts(w, s, SUNDAY, Set.of(), wl);
            check(wl.equals(List.of(log.get(0), log.get(1), "week " + log.get(0), "week " + log.get(1))), "U1: the weekly load's lines start with week: " + wl);
        }
        // pre-1.17 files: play time from play_one_minute through the list, never their lifetime
        for (String n : List.of("m4", "m2")) {
            JsonObject[] p = fixerPair(n);
            Run r = run(Stats.LISTS, Map.of("a", p[0]), Map.of("a", p[1]));
            check(r.json.getAsJsonObject(KAI).get("play_min").getAsDouble() == 1, "U1 " + n + ": play_min 1, never about 500: " + r.json.getAsJsonObject(KAI).get("play_min"));
        }
        // adoption pairs, from the newest fixture's stat_fixes, one per older committed fixture
        List<Pair> ps = adoption(Fixtures.each());
        check(ps.size() == Fixtures.each().size() - 1, "U1: one adoption pair per older fixture: " + ps.size());
        for (Pair p : ps) {
            Path d = dir();
            Set<String> blocks = Set.of(p.block, "iron_chain");
            snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", p.before));
            snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", p.after));
            JsonObject fx = facts(d, settings("", "chicken", false), DAY, blocks, new ArrayList<>());
            JsonObject t = fx.getAsJsonObject("today").getAsJsonObject(KAI);
            Set<String> rebased = rebasedOf(d);
            check(p.applied > 0 || p.renamed.isEmpty() && p.lost.isEmpty(), "U1 adoption " + p.name + ": the loop ran");
            check(t.get("play_min").getAsDouble() == 1 && t.getAsJsonObject("broken").toString().equals("{\"wooden_pickaxe\":1}"), "U1 adoption " + p.name + ": positive control: " + t);
            for (String c : p.renamed) if (!p.lost.contains(c)) check(!rebased.contains(c), "U1 adoption " + p.name + ": rename-only " + c + " not rebased: " + rebased);
            for (String c : p.lost) check(rebased.contains(c) && t.getAsJsonObject(c).isEmpty(), "U1 adoption " + p.name + ": " + c + " rebased: " + t);
            if (!p.lost.contains("mined"))
                check(t.getAsJsonObject("mined").toString().equals("{\"" + p.block + "\":3}") && t.get("blocks_mined").getAsLong() == 3, "U1 adoption " + p.name + ": the new block is a first: " + t);
            JsonObject bld = fx.getAsJsonObject("building");
            check(bld != null && bld.get("blocks_today").getAsLong() == Building.MIN_BLOCKS && bld.getAsJsonArray("builders").size() == 1, "U1 adoption " + p.name + ": a Building Report entry: " + bld);
        }
    }

    // ------------------------------------------------------------ U1: injected lines and the chain variants

    static void injected() throws Exception {
        JsonObject[] m2 = fixerPair("m2");
        Run r = run(lists("", "mined kelp_top kelp", "mined kelp kelp_plant reused", "custom swim_one_cm walk_on_water_one_cm reused"), Map.of("a", m2[0]), Map.of("a", m2[1]));
        Stats.Row o = r.prev.get(KAI);
        check(o.rebased.equals(Set.of("mined", "used")), "U1 m2 injected: mined and used rebased, custom moved: " + o.rebased);
        JsonObject t = r.json.getAsJsonObject(KAI);
        check(t.get("play_min").getAsDouble() == 1 && !t.toString().contains("walk_on_water"), "U1 m2 injected: no walk_on_water_m gain, play_min 1: " + t);
        // kelp earned again: a reused id's count fell
        r = run(Stats.LISTS, Map.of("a", f(1487, "mined.kelp", 5000)), Map.of("a", f(5136, "mined.kelp_plant", 5000, "mined.kelp", 30)), true);
        check(r.prev.get(KAI).rebased.contains("mined") && r.json.getAsJsonObject(KAI).getAsJsonObject("mined").isEmpty(), "U1 kelp earned again: mined rebased, no kelp_plant gain: " + r.json);
        // swim reuse: the old id earned again
        Path d = dir();
        JsonObject sb = f(1487, "custom.swim_one_cm", 900000, "custom.mob_kills", 5, "custom.deaths", 1), sa = f(5136, "custom.walk_on_water_one_cm", 900000, "custom.swim_one_cm", 2000, "custom.mob_kills", 7, "custom.deaths", 2);
        overlay(sb, sa);
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", sb));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", sa));
        Settings s = settings("", "chicken", false);
        JsonObject fx = facts(d, s, DAY, Set.of(), new ArrayList<>());
        t = fx.getAsJsonObject("today").getAsJsonObject(KAI);
        check(rebasedOf(d).contains("custom") && !t.toString().contains("walk_on_water") && t.get("play_min").getAsDouble() == 1, "U1 swim reuse: custom rebased: " + t);
        check(highlight(Fallback.edition(s, fx), KAI).equals("1|-|0|-"), "U1 swim reuse: Highlights: " + highlight(Fallback.edition(s, fx), KAI));
        // two old ids onto one: the second move is blocked
        r = run(lists("", "mined a c", "mined b c"), Map.of("a", f(5136, "custom.play_time", 0, "mined.a", 10, "mined.b", 5)), Map.of("a", f(5136, "custom.play_time", 1200, "mined.c", 10)));
        check(r.prev.get(KAI).rebased.contains("mined") && r.json.getAsJsonObject(KAI).getAsJsonObject("mined").isEmpty(), "U1 two onto one: mined rebased, no +5: " + r.json);
        // several targets: the last one today holds
        Stats.Lists xyz = lists("", "mined x y", "mined x z");
        r = run(xyz, Map.of("a", f(5136, "custom.play_time", 0, "mined.x", 10)), Map.of("a", f(5136, "custom.play_time", 1200, "mined.z", 12)));
        check(r.prev.get(KAI).rebased.isEmpty() && r.json.getAsJsonObject(KAI).getAsJsonObject("mined").toString().equals("{\"z\":2}"), "U1 several targets: z +2: " + r.json);
        r = run(xyz, Map.of("a", f(5136, "custom.play_time", 0, "mined.x", 10)), Map.of("a", f(5136, "custom.play_time", 1200, "mined.y", 3, "mined.z", 12)));
        check(r.prev.get(KAI).rebased.isEmpty() && r.json.getAsJsonObject(KAI).getAsJsonObject("mined").toString().equals("{\"y\":3,\"z\":2}"), "U1 several targets: x to z, y a first: " + r.json);
        // a held named source still counts in the fall trigger
        r = run(lists("eat_cake_slice hold # injected"), Map.of("a", f(5136, "custom.play_time", 0, "custom.eat_cake_slice", 10)), Map.of("a", f(5136, "custom.play_time", 1200, "custom.eat_cake_slice", 4)));
        check(r.prev.get(KAI).rebased.contains("custom") && !r.json.getAsJsonObject(KAI).has("cake"), "U1 a held named source: custom rebased, cake left out: " + r.json);
        // an unknown rename with the line injected: moved, no false gain
        int dv = Fixtures.newest().get("data_version").getAsInt();
        r = run(lists("", "custom jump hop"), Map.of("a", f(dv, "custom.play_time", 0, "custom.jump", 500)), Map.of("a", f(dv + 1, "custom.play_time", 1200, "custom.hop", 520)));
        check(r.prev.get(KAI).rebased.isEmpty() && r.json.getAsJsonObject(KAI).get("jumps").getAsLong() == 0 && !r.json.toString().contains("\"hop"), "U1 jump -> hop on the list: " + r.json);
    }

    // ------------------------------------------------------------ U1: the pair builder on made-up fixtures

    static void fakeFixtures() throws Exception {
        JsonObject f100 = fake(100, "minecraft:x", "minecraft:y"), f200 = fake(200, "minecraft:x"), f250 = fake(250, "minecraft:x"), f300 = fake(300, "minecraft:y");
        f300.add("stat_fixes", JsonParser.parseString("{\"data_versions\":[100,200],\"fixes\":[{\"category\":\"minecraft:mined\",\"old\":\"minecraft:x\",\"new\":\"minecraft:y\",\"kind\":\"merge\",\"reused\":false},"
                + "{\"category\":\"minecraft:used\",\"old\":\"minecraft:w\",\"new\":\"minecraft:v\",\"kind\":\"rename\",\"reused\":true}]}"));
        List<Pair> one = adoption(List.of(f100, f300));
        check(one.size() == 1 && one.get(0).before.get("DataVersion").getAsInt() == 100, "U1 fakes: 200 probed and deleted: the 100 pair only");
        List<Pair> two = adoption(List.of(f100, f250, f300));
        check(two.size() == 2 && two.get(1).before.get("DataVersion").getAsInt() == 250, "U1 fakes: 200 re-captured at 250: pairs for 100 and 250");
        Pair m = one.get(0);
        JsonObject bm = m.before.getAsJsonObject("stats").getAsJsonObject("minecraft:mined");
        check(bm.has("minecraft:x") && bm.has("minecraft:y") && m.lost.equals(Set.of("mined")), "U1 fakes: a merge holds both ids before: " + m.before);
        check(m.applied == 1, "U1 fakes: a reused entry is not applied");
        Path d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", m.before, "b", f(5136, "custom.play_time", 0, "mined.stone", 10)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", m.after, "b", f(5136, "custom.play_time", 1200, "mined.stone", 210)));
        Settings s = settings("", "chicken", false);
        JsonObject fx = facts(d, s, DAY, Set.of(), new ArrayList<>());
        check(rebasedOf(d).contains("mined") && !fx.getAsJsonObject("today").getAsJsonObject(KAI).has("blocks_mined") && !fx.getAsJsonObject("leaders_today").has("blocks_mined")
                && fx.getAsJsonObject("today").getAsJsonObject(MIA).get("blocks_mined").getAsLong() == 200, "U1 fakes: the merge: mined rebased, no board: " + fx.get("leaders_today"));
        check(highlight(Fallback.edition(s, fx), KAI).equals("1|0|-|0"), "U1 fakes: Highlights shows -: " + highlight(Fallback.edition(s, fx), KAI));
        Pair none = adoption(List.of(fake(100, "minecraft:q"), f300)).get(0);
        check(none.applied == 0 && none.lost.isEmpty() && none.renamed.isEmpty(), "U1 fakes: nothing to apply: the loop may run zero times");
    }

    // ------------------------------------------------------------ U1: controls

    static void controls() throws Exception {
        // negative control: the two gauges reset, deaths +1, 3 stone: no rebase
        Run r = run(Stats.LISTS, Map.of("a", f(5136, "custom.play_time", 0, "custom.time_since_death", 5000, "custom.time_since_rest", 900, "custom.deaths", 4, "mined.stone", 10)),
                Map.of("a", f(5136, "custom.play_time", 1200, "custom.time_since_death", 0, "custom.time_since_rest", 0, "custom.deaths", 5, "mined.stone", 13)));
        check(r.prev.get(KAI).rebased.isEmpty() && r.json.getAsJsonObject(KAI).get("deaths").getAsLong() == 1 && r.json.getAsJsonObject(KAI).get("blocks_mined").getAsLong() == 3, "U1 negative control: " + r.json);
        // a clock that went down: custom rebased, the player not in today, no UUID in the log
        Path d = dir();
        List<String> log = new ArrayList<>();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 5000 * 1200, "custom.deaths", 3)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 2400, "custom.deaths", 1)));
        JsonObject fx = facts(d, settings("", "chicken", false), DAY, Set.of(), log);
        check(rebasedOf(d).contains("custom") && !fx.getAsJsonObject("today").has(KAI) && log.stream().noneMatch(l -> l.matches(".*[0-9a-f]{8}-.*")), "U1 clock went down: " + fx.get("today") + log);
        // the first named stat: no raid_win, then 1
        d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 0)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 1200, "custom.raid_win", 1)));
        fx = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(fx.getAsJsonObject("today").getAsJsonObject(KAI).get("raids_won").getAsLong() == 1 && fx.getAsJsonObject("leaders_today").has("raids_won"), "U1 a first raid win prints: " + fx.get("leaders_today"));
        // kicked before the first tick
        r = run(Stats.LISTS, Map.of("a", f(5136, "custom.leave_game", 1)), Map.of("a", f(5136, "custom.play_time", 48000, "custom.total_world_time", 48000, "custom.leave_game", 2)));
        check(r.json.getAsJsonObject(KAI).get("play_min").getAsDouble() == 40, "U1 kicked before the first tick: " + r.json);
        // an unknown rename on the newest version: no jumps that day, hop nowhere; the next day hop held and named
        int dv = Fixtures.newest().get("data_version").getAsInt();
        d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(dv, "custom.play_time", 0, "custom.jump", 500), "b", f(dv, "custom.play_time", 0, "custom.jump", 100)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(dv + 1, "custom.play_time", 1200, "custom.hop", 520), "b", f(dv + 1, "custom.play_time", 1200, "custom.jump", 300)));
        fx = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(fx.getAsJsonObject("today").has(KAI) && !fx.getAsJsonObject("today").getAsJsonObject(KAI).has("jumps") && !fx.getAsJsonObject("leaders_today").has("jumps")
                && !fx.toString().contains("\"hop"), "U1 unknown rename: no jumps board that day: " + fx.get("leaders_today"));
        // eggs come from used: Kai's used is rebased (gone_item vanished), so nobody's eggs count that day, Mia's 120 neither
        Path e = dir();
        snap(e.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 0, "used.egg", 10, "used.gone_item", 5), "b", f(5136, "custom.play_time", 0)));
        snap(e.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 1200, "used.egg", 210), "b", f(5136, "custom.play_time", 1200, "used.egg", 120)));
        JsonObject ex = facts(e, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(rebasedOf(e).contains("used") && !ex.getAsJsonObject("today").getAsJsonObject(KAI).has("eggs") && !ex.getAsJsonObject("leaders_today").has("eggs")
                && !ex.toString().contains("threw"), "U1 a rebased used: no eggs that day: " + ex.get("leaders_today"));
        snap(d.resolve("stats").resolve(DAY.plusDays(1).toString()), Map.of("a", f(dv + 1, "custom.play_time", 2400, "custom.hop", 530), "b", f(dv + 1, "custom.play_time", 2400, "custom.jump", 310)));
        FactsBuilder next = new FactsBuilder(d, settings("", "chicken", false)).writeTo(null);
        fx = next.build(DAY.plusDays(1), AT);
        walk(fx);
        check(next.seen().stats.contains("minecraft:hop") && fx.getAsJsonObject("today").getAsJsonObject(KAI).get("jumps").getAsLong() == 0 && !fx.toString().contains("\"hop"), "U1 unknown rename, the next day: " + fx.get("today"));
        // play_time renamed, total_world_time in both: the right minutes both days, and the card renders
        d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(dv, "custom.play_time", 72000, "custom.total_world_time", 90000)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(dv + 1, "custom.play_ticks", 72000 + 36000, "custom.total_world_time", 90000 + 36000)));
        snap(d.resolve("stats").resolve(DAY.plusDays(1).toString()), Map.of("a", f(dv + 1, "custom.play_ticks", 72000 + 72000, "custom.total_world_time", 90000 + 72000)));
        JsonObject t1 = new FactsBuilder(d, settings("", "chicken", false)).writeTo(null).build(DAY, AT).getAsJsonObject("today"),
                t2 = new FactsBuilder(d, settings("", "chicken", false)).writeTo(null).build(DAY.plusDays(1), AT).getAsJsonObject("today");
        walk(t1);
        walk(t2);
        check(t1.has(KAI) && t1.getAsJsonObject(KAI).get("play_min").getAsDouble() == 30 && t2.has(KAI) && t2.getAsJsonObject(KAI).get("play_min").getAsDouble() == 30,
                "U1 play_time -> play_ticks: 30 minutes both days: " + t1 + t2);
        var cards = io.github.eastmadc.masthead.edition.StatsReader.load(d.resolve("stats").resolve(DAY.plusDays(1).toString()));
        check(io.github.eastmadc.masthead.edition.Pages.players(Settings.defaults(), cards, DAY).contains(KAI), "U1 play_ticks: the card renders");
        // Sunday: a rename on Wednesday gives no fake week gain
        d = dir();
        snap(d.resolve("stats").resolve(SUNDAY.minusDays(7).toString()), Map.of("a", f(4440, "custom.play_time", 0, "mined.chain", 50, "crafted.chain", 9)));
        snap(d.resolve("stats").resolve(SUNDAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 1200, "mined.iron_chain", 50, "crafted.iron_chain", 9)));
        snap(d.resolve("stats").resolve(SUNDAY.toString()), Map.of("a", f(5136, "custom.play_time", 2400, "mined.iron_chain", 50, "crafted.iron_chain", 9)));
        fx = facts(d, settings("", "chicken", false), SUNDAY, Set.of(), new ArrayList<>());
        check(SUNDAY.getDayOfWeek() == DayOfWeek.SUNDAY && fx.getAsJsonObject("week").getAsJsonObject(KAI).getAsJsonObject("mined").isEmpty()
                && fx.getAsJsonObject("week").getAsJsonObject(KAI).getAsJsonObject("crafted").isEmpty(), "U1 Sunday: no fake week gain: " + fx.get("week"));
        // Awards on a rebase day: a stat reason is skipped for everyone when its number was left out for anyone
        String pet = "copper_golem";   // a friendly kill since D1
        d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, "custom.play_time", 0, "mined.diamond_ore", 100, "mined.stone", 50, "killed." + pet, 5, "killed.zombie", 3),
                "b", f(5136, "custom.play_time", 0, "custom.deaths", 1)));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 1200, "mined.diamond_ore", 130, "killed." + pet, 15),
                "b", f(5136, "custom.play_time", 1200, "custom.deaths", 3, "mined.diamond_ore", 5, "killed." + pet, 2)));
        String aw = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>()).get("awards").toString();
        check(!aw.contains("diamond ore") && !aw.contains("killed 2") && !aw.contains("killed 10") && aw.contains("died 2 times"), "U1 Awards on a rebase day: " + aw);
        // matched by name: an older file of another UUID filed under today's name
        d = dir();
        Path old = Files.createDirectories(d.resolve("stats").resolve(DAY.minusDays(1).toString()));
        Files.writeString(old.resolve("usercache.json"), "[{\"uuid\":\"" + uuid("c") + "\",\"name\":\"" + KAI + "\"}]");
        Files.writeString(old.resolve(uuid("c") + ".json"), f(4440, "custom.play_time", 1200, "custom.deaths", 50, "mined.chain", 50).toString());
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, "custom.play_time", 2400, "custom.deaths", 2, "mined.iron_chain", 50)));
        fx = facts(d, settings("", "chicken", false), DAY, Set.of(), new ArrayList<>());
        check(fx.getAsJsonObject("today").has(KAI) && !fx.getAsJsonObject("today").getAsJsonObject(KAI).has("deaths")
                && fx.getAsJsonObject("today").getAsJsonObject(KAI).has("blocks_mined"), "U1 matched by name: deaths left out, chain moved: " + fx.get("today"));
        // the oldest fixture's DataVersion to the newest's with a new frostbite kill: it prints
        r = run(Stats.LISTS, Map.of("a", f(Fixtures.oldest().get("data_version").getAsInt(), "custom.play_time", 0, "killed.zombie", 3)),
                Map.of("a", f(Fixtures.newest().get("data_version").getAsInt(), "custom.play_time", 1200, "killed.zombie", 3, "killed.frostbite", 1)));
        check(r.json.getAsJsonObject(KAI).getAsJsonObject("killed").toString().equals("{\"frostbite\":1}"), "U1 a new frostbite kill on update day prints: " + r.json);
    }

    // ------------------------------------------------------------ I3

    static void blockUses() throws Exception {
        List<Object> b = new ArrayList<>(List.of("custom.play_time", 1200, "used.ice_ball", 0, "crafted.torch", 500, "crafted.hopper", 100));
        List<Object> a = new ArrayList<>(List.of("custom.play_time", 2400, "used.ice_ball", 30, "crafted.torch", 620, "crafted.hopper", 112));
        Set<String> blocks = new HashSet<>();
        for (int i = 0; i < 20; i++) { blocks.add("block_" + i); b.addAll(List.of("used.block_" + i, 0)); a.addAll(List.of("used.block_" + i, 64)); }
        Path d = dir();
        snap(d.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, b.toArray())));
        snap(d.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, a.toArray())));
        Settings s = settings(KAI, "chicken", true);
        JsonObject fx = facts(d, s, DAY, blocks, new ArrayList<>());
        JsonObject t = fx.getAsJsonObject("today").getAsJsonObject(KAI);
        check(t.getAsJsonObject("used").toString().equals("{\"ice_ball\":30}") && fx.getAsJsonObject("owner").getAsJsonObject("today").getAsJsonObject("used").toString().equals("{\"ice_ball\":30}"),
                "I3: a non-block use is not pushed out by blocks: " + t.get("used"));
        check(t.getAsJsonObject("crafted").toString().equals("{\"torch\":120,\"hopper\":12}"), "I3: crafted stays: " + t.get("crafted"));
        List<String> reads = Lexicon.palette(s, fx).reads();
        check(reads.stream().anyMatch(x -> x.startsWith("- spawn-proofing")) && reads.stream().anyMatch(x -> x.startsWith("- a storage or sorter day")), "I3: both reads still offered: " + reads);
        fx = facts(d, s, DAY, Set.of(), new ArrayList<>());
        t = fx.getAsJsonObject("today").getAsJsonObject(KAI);
        check(t.getAsJsonObject("used").isEmpty() && t.getAsJsonObject("crafted").toString().equals("{\"torch\":120,\"hopper\":12}"), "I3: no block list: used empty, crafted unchanged: " + t);
        // the firsts too: 6 new block types (64 each) never take a first's place from a first ice_ball beside 15 larger uses
        List<Object> b1 = new ArrayList<>(List.of("custom.play_time", 1200)), a1 = new ArrayList<>(List.of("custom.play_time", 2400, "used.ice_ball", 3));
        for (int i = 0; i < 15; i++) { b1.addAll(List.of("used.tool_" + i, 1)); a1.addAll(List.of("used.tool_" + i, 301 + 50 * i)); }
        for (int i = 0; i < 6; i++) a1.addAll(List.of("used.block_" + i, 64));
        Path d1 = dir();
        snap(d1.resolve("stats").resolve(DAY.minusDays(1).toString()), Map.of("a", f(5136, b1.toArray())));
        snap(d1.resolve("stats").resolve(DAY.toString()), Map.of("a", f(5136, a1.toArray())));
        fx = facts(d1, s, DAY, blocks, new ArrayList<>());
        JsonObject u = fx.getAsJsonObject("today").getAsJsonObject(KAI).getAsJsonObject("used"), ou = fx.getAsJsonObject("owner").getAsJsonObject("today").getAsJsonObject("used");
        check(u.has("ice_ball") && u.size() == 15 && !u.has("block_0") && ou.equals(u), "I3: a first non-block use keeps its place when block firsts are left out: " + u + " owner " + ou);
        // the week rows have their own drop: on a Sunday whose week base is Saturday's snapshot, week.used is today's
        Path w = dir();
        snap(w.resolve("stats").resolve(SUNDAY.minusDays(1).toString()), Map.of("a", f(5136, b.toArray())));
        snap(w.resolve("stats").resolve(SUNDAY.toString()), Map.of("a", f(5136, a.toArray())));
        JsonObject wx = facts(w, s, SUNDAY, blocks, new ArrayList<>());
        check(wx.getAsJsonObject("week").getAsJsonObject(KAI).getAsJsonObject("used").toString().equals("{\"ice_ball\":30}"), "I3: the week rows drop block uses too: " + wx.get("week"));
    }

    // ------------------------------------------------------------ J2: made-up future content, with no code naming it

    /**
     * The newest fixture plus mobs, blocks, stats, advancements and deaths no Masthead knows, on a server newer than it was
     * tested on, through the real job. Writes build/update-day-facts.json (construction news on) and
     * build/update-day-facts-construction-off.json for the release reading, with the cases it reads.
     */
    static void futureContent() throws Exception {
        JsonObject f = Fixtures.newest().deepCopy();
        f.getAsJsonObject("mobs").add("glacier_yeti", new JsonArray());
        f.getAsJsonObject("mobs").add("rime_walker", JsonParser.parseString("[\"monster\",\"zombies\"]"));
        for (String[] b : new String[][]{{"frozen_soil", "substrate_overworld"}, {"rime_moss", "replaceable_by_trees"}, {"rime_crystal", null}}) {
            f.getAsJsonArray("block").add("minecraft:" + b[0]);
            if (b[1] != null) f.getAsJsonObject("block_tags").getAsJsonArray(b[1]).add("minecraft:" + b[0]);
        }
        Map<String, String> known = Map.of("frozen_soil", "frozen_soil");   // injected as known, so its ground comes from the tag alone
        KindDeskTest.Future c = KindDeskTest.future(f, groups(f), known);
        check(c.walkerFarm() && c.zombieLine().contains("rime walker"), "J2: rime_walker x300 fits zombie_farm, and the line names it: " + c);
        check(c.soilGround() && c.mossPlant(), "J2: frozen_soil is ground, rime_moss a plant: " + c);
        check(c.crystalBreaks().isEmpty(), "J2: rime_crystal dug under a build is never broke_build: " + c.crystalBreaks());
        // the same four from the catalog alone: with no mob groups and the plain newest tags each must fail
        KindDeskTest.Future none = KindDeskTest.future(Fixtures.newest(), io.github.eastmadc.masthead.collect.Mobs.NONE, known);
        check(!none.walkerFarm() && !none.zombieLine().contains("rime walker") && !none.soilGround() && !none.mossPlant(), "J2: without the catalog all four fail: " + none);

        int dv = f.get("data_version").getAsInt() + 1;   // the newer server's files
        long noon = java.time.LocalDateTime.of(io.github.eastmadc.masthead.pipeline.PipelineTest.DAY.minusDays(1), LocalTime.NOON).toEpochSecond(java.time.ZoneOffset.UTC);
        java.util.function.Function<net.kyori.adventure.text.Component, String> plain = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()::serialize;
        String newThing = io.github.eastmadc.masthead.collect.DeathText.title(net.kyori.adventure.text.Component.translatable("advancements.adventure.new_thing.title"),
                "minecraft:adventure/new_thing", plain);
        StringBuilder ev = new StringBuilder();
        for (String p : List.of("Alice_1", "Bob_22", "Cara_3", "Dee_4")) ev.append("{\"t\":").append(noon).append(",\"k\":\"join\",\"p\":\"").append(p).append("\"}\n");
        for (String[] a : new String[][]{{newThing, "minecraft:adventure/new_thing"}, {"Foo Bar", "somepack:foo/bar"}})
            ev.append("{\"t\":").append(noon).append(",\"k\":\"adv\",\"p\":\"Alice_1\",\"title\":\"").append(a[0]).append("\",\"frame\":\"challenge\",\"id\":\"").append(a[1]).append("\"}\n");
        for (String[] d : new String[][]{{"Alice_1", "Alice_1 was zapped", "death.attack.newHazard"}, {"Alice_1", "Alice_1 drowned", "death.attack.drown"},
                {"Alice_1", "death.attack.laser", "death.attack.laser"}, {"Bob_22", "death.attack.laser.player", "death.attack.laser.player"},
                {"Dee_4", "Dee_4 fell from a high place", "death.fell.accident.generic"}})
            ev.append("{\"t\":").append(noon).append(",\"k\":\"death\",\"p\":\"").append(d[0]).append("\",\"msg\":\"").append(d[1])
                    .append("\",\"killer\":\"\",\"dk\":\"").append(d[2]).append("\",\"v\":2}\n");
        // Bob_22: killed by drowned and frostbite with no death line he can be named in; Cara_3: a veteran whose first frostbite
        // kill sits among bigger numbers, with two 1-count other_stats (the filler read); Dee_4: a backup restore rebases his row (deaths, blocks_mined left out) beside his death line
        Map<String, String> prev = Map.of("a", f(dv, "custom.play_time", 72000, "custom.total_world_time", 72000, "custom.deaths", 1).toString(),
                "b", f(dv, "custom.play_time", 36000, "custom.total_world_time", 36000, "custom.deaths", 1).toString(),
                "c", f(dv, "custom.play_time", 3600000, "custom.total_world_time", 3600000, "custom.deaths", 10, "custom.damage_dealt", 50000, "custom.open_barrel", 6, "custom.interact_with_loom", 4,
                        "custom.mob_kills", 940, "killed.zombie", 400, "killed.skeleton", 300, "killed.spider", 150, "killed.creeper", 90).toString(),
                "d", f(dv, "custom.play_time", 36000, "custom.total_world_time", 36000, "custom.deaths", 6, "mined.stone", 300).toString());
        Map<String, String> live = Map.of("a", f(dv, "custom.play_time", 108000, "custom.total_world_time", 108000, "custom.deaths", 4, "custom.mob_kills", 302, "killed.rime_walker", 300,
                        "killed.glacier_yeti", 2, "killed_by.rime_walker", 1, "custom.ride_glacier_yeti_one_cm", 50000, "custom.polish_icicle", 3, "mined.frost_brick", 40,
                        "tamed.wolf", 1).toString(),
                "b", f(dv, "custom.play_time", 72000, "custom.total_world_time", 72000, "custom.deaths", 4, "custom.mob_kills", 16, "killed_by.drowned", 2, "killed_by.frostbite", 1,
                        "killed.parched", 12, "killed.bogged", 4).toString(),
                "c", f(dv, "custom.play_time", 3672000, "custom.total_world_time", 3672000, "custom.deaths", 10, "custom.damage_dealt", 52000, "custom.open_barrel", 7, "custom.interact_with_loom", 5,
                        "custom.mob_kills", 1021, "killed.zombie", 440, "killed.skeleton", 325, "killed.spider", 160, "killed.creeper", 95, "killed.frostbite", 1).toString(),
                "d", f(dv, "custom.play_time", 72000, "custom.total_world_time", 72000, "custom.deaths", 2, "mined.stone", 160).toString());
        String blotter = "{\"t\":" + noon + ",\"k\":\"rode_horse\",\"a\":\"Alice_1\",\"b\":\"Bob_22\",\"n\":1,\"x\":\"nautilus\"}\n";
        String fold = "{\"version\":1,\"construction\":{\"opening\":false,\"entries\":[{\"tag\":\"permit\",\"permit\":4,\"builders\":[\"Cara_3\"],\"kind\":\"house\","
                + "\"day\":1,\"blocks_total\":90,\"angle\":\"day\"}]},\"blotter\":[{\"what\":\"broke_build\",\"by\":\"Bob_22\",\"to\":\"Cara_3\",\"n\":30,\"x\":\"house\"}]}";
        String[] tested = io.github.eastmadc.masthead.pipeline.GameNotes.TESTED.split("\\.");
        String version = tested[0] + "." + (Integer.parseInt(tested[1]) + 1);   // the next drop
        Map<String, String> marks = Map.of("death.attack.drown", "drowned");
        List<String> out = io.github.eastmadc.masthead.pipeline.PipelineTest.paper(dir(), prev, live, ev.toString(), blotter, fold, marks, version);
        JsonObject fx = JsonParser.parseString(out.get(0)).getAsJsonObject(),
                off = JsonParser.parseString(io.github.eastmadc.masthead.pipeline.PipelineTest.paper(dir(), prev, live, ev.toString(), blotter, null, marks, version).get(0)).getAsJsonObject();
        List<String> notes = List.of(out.get(1).split("\n"));
        String status = out.get(2), all = fx.toString();
        walk(fx);
        walk(off);
        Files.createDirectories(Path.of("build"));
        Files.writeString(Path.of("build/update-day-facts.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(fx) + "\n");
        Files.writeString(Path.of("build/update-day-facts-construction-off.json"), new com.google.gson.GsonBuilder().setPrettyPrinting().create().toJson(off) + "\n");
        // what the update-day reading reads, so the files cannot lose it
        JsonObject bob = fx.getAsJsonObject("today").getAsJsonObject("Bob_22"), cara = fx.getAsJsonObject("today").getAsJsonObject("Cara_3"),
                dee = fx.getAsJsonObject("today").getAsJsonObject("Dee_4");
        String deaths = fx.get("deaths").toString();
        for (var r : fx.getAsJsonObject("today").entrySet()) {   // the game counts every kill in mob_kills too, so the reading sees a real day
            JsonObject row = r.getValue().getAsJsonObject();
            int sum = row.getAsJsonObject("killed").entrySet().stream().mapToInt(e -> e.getValue().getAsInt()).sum();
            check(!row.has("mob_kills") || row.get("mob_kills").getAsInt() >= sum, "update day: " + r.getKey() + "'s mob_kills covers its killed: " + row);
        }
        check(bob.getAsJsonObject("killed_by_mob").toString().equals("{\"drowned\":2,\"frostbite\":1}") && !deaths.contains("Bob_22")
                && bob.getAsJsonObject("killed").toString().equals("{\"parched\":12,\"bogged\":4}"), "update day: Bob_22's mobs and no death line: " + bob + " " + deaths);
        check(cara.getAsJsonObject("killed").toString().equals("{\"zombie\":40,\"skeleton\":25,\"spider\":10,\"creeper\":5,\"frostbite\":1}")
                && cara.getAsJsonObject("other_stats").toString().equals("{\"interact_with_loom\":1,\"open_barrel\":1,\"damage_dealt\":200}"),
                "update day: the veteran's kills with her first frostbite, two 1-count other_stats and damage_dealt: " + cara);
        check(!dee.has("deaths") && !dee.has("blocks_mined") && deaths.contains("Dee_4 fell from a high place"), "update day: the rebased row and its death line: " + dee + " " + deaths);
        String ride = "{\"what\":\"rode_horse\",\"by\":\"Alice_1\",\"to\":\"Bob_22\",\"n\":1,\"x\":\"nautilus\"}",
                broke = "{\"what\":\"broke_build\",\"by\":\"Bob_22\",\"to\":\"Cara_3\",\"n\":30,\"x\":\"house\"}";
        check(fx.get("police_blotter").toString().contains(ride) && fx.get("police_blotter").toString().contains(broke) && fx.has("construction"),
                "update day, construction on: the nautilus ride and the broken build: " + fx.get("police_blotter"));
        check(off.get("police_blotter").toString().contains(ride) && !off.get("police_blotter").toString().contains("broke_build") && !off.has("construction"),
                "update day, construction off: the ride only: " + off.get("police_blotter"));

        JsonObject alice = fx.getAsJsonObject("today").getAsJsonObject("Alice_1");
        check(alice.getAsJsonObject("other_stats").has("ride_glacier_yeti_m") && alice.getAsJsonObject("other_stats").get("ride_glacier_yeti_m").getAsLong() == 500
                && status.contains("printed as distances: minecraft:ride_glacier_yeti_one_cm"), "J2: ride_glacier_yeti_m 500, noted as a distance: " + alice + " | " + status);
        check(!all.contains("polish_icicle") && status.contains("not printed: minecraft:polish_icicle"), "J2: polish_icicle held, with its note: " + status);
        check(alice.getAsJsonObject("killed").has("rime_walker") && alice.getAsJsonObject("killed").has("glacier_yeti") && alice.getAsJsonObject("mined").has("frost_brick")
                && alice.getAsJsonObject("killed_by_mob").toString().equals("{\"rime_walker\":1}"), "J2: killed, mined and killed_by_mob: " + alice);
        check(!fx.get("awards").toString().contains("yeti"), "J2: glacier_yeti x2 gives no friendly-kill reason: " + fx.get("awards"));
        check(fx.get("awards").toString().contains("unlocked the achievement [New Thing]") && Awards.price(newThing, "challenge", "minecraft:adventure/new_thing") == 50
                && Awards.price("Foo Bar", "challenge", "somepack:foo/bar") == 10, "J2: new_thing scores 50 as New Thing, somepack:foo/bar 10: " + fx.get("awards"));
        check(!fx.get("awards").toString().contains("goofy") && status.contains("Goofy deaths are not scored on this server"), "J2: no goofy death, and the pause note: " + fx.get("awards"));
        check(status.contains("death.attack.newHazard") && status.contains("death.attack.laser") && !all.contains("laser"),
                "J2: the death-types note names newHazard and laser; no laser death line or key in the facts: " + fx.get("deaths") + " | " + status);
        check(!all.contains("tamed") && status.contains("Stat types Masthead does not know are not printed: minecraft:tamed"), "J2: tamed not in the facts, its note is: " + status);
        String vl = "This Masthead was tested up to Minecraft " + io.github.eastmadc.masthead.pipeline.GameNotes.TESTED + "; this server runs " + version + ".";
        check(notes.size() > 1 && notes.stream().filter(n -> n.contains(vl)).count() == 1 && notes.get(notes.size() - 1).startsWith(vl), "J2: the version line once, after the notes: " + notes);
        check(status.split(java.util.regex.Pattern.quote(vl), -1).length == 2 && status.endsWith("A newer Masthead on Hangar may handle it."), "J2: the status version line once, last: " + status);
        check(!status.contains("nothing held back"), "J2: status does not say nothing held back: " + status);
    }

    /** A fixture's mob groups, as the server gives them. */
    static Map<String, Set<String>> groups(JsonObject f) {
        Map<String, Set<String>> out = new java.util.HashMap<>();
        f.getAsJsonObject("mobs").entrySet().forEach(e -> out.put(e.getKey(), new HashSet<>(e.getValue().getAsJsonArray().asList().stream().map(JsonElement::getAsString).toList())));
        return out;
    }

    // ------------------------------------------------------------ the walker's own controls

    static void walker() {
        JsonObject ok = JsonParser.parseString("{\"today\":{\"fellow_kai\":{\"crafted\":{\"red_bed\":1},\"other_stats\":{\"fly_m\":3,\"pot_flower\":1}}},"
                + "\"construction\":{\"entries\":[{\"tag\":\"incident\",\"incident\":{\"cause\":\"creeper\",\"blocks\":41,\"self\":false}}]},\"deaths\":[\"fellow_kai fell\"]}").getAsJsonObject();
        check(walkProblems(ok).isEmpty(), "walker: crafted red_bed and an explosion incident pass: " + walkProblems(ok));
        String[] bad = {"{\"a\":-1}", "{\"custom\":{}}", "{\"x\":{\"sneak_time\":1}}", "{\"other_stats\":{\"foo\":4}}", "{\"today\":{\"p\":{\"killed_by_mob\":{\"player\":1}}}}",
                "{\"owner\":{\"season\":{\"top_killed_by_mob\":{\"player\":1}}}}", "{\"deaths\":[{\"text\":\"x\"}]}", "{\"x\":\"death.attack.fall\"}", "{\"x\":{\"dk\":\"\"}}",
                "{\"x\":{\"hunted\":true}}", "{\"x\":[{\"blocked\":1}]}"};
        for (String x : bad) check(!walkProblems(JsonParser.parseString(x)).isEmpty(), "walker catches " + x);
    }

    // ------------------------------------------------------------ the invariant walker (UpgradeTest and SmokeTest)

    /** Fails the test on any invariant the facts break (U1's walker). */
    static void walk(JsonElement facts) {
        List<String> p = walkProblems(facts);
        check(p.isEmpty(), "walker: " + p);
    }

    static List<String> walkProblems(JsonElement facts) {
        Set<String> held = new HashSet<>(), printed = new HashSet<>();
        try {
            for (String l : Files.readAllLines(Path.of("src/main/resources/custom-stats.txt"))) {
                String id = l.split("[ #]")[0];
                if (id.isEmpty() || id.startsWith("?")) continue;
                Stats.Unit u = Stats.unit(id);
                if (u == Stats.Unit.HELD) held.add(id);
                else if (u != Stats.Unit.NEW) printed.add(Stats.key(id, u));
            }
        } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        List<String> out = new ArrayList<>();
        if (facts.isJsonObject() && facts.getAsJsonObject().get("deaths") instanceof JsonArray ds)
            for (JsonElement e : ds) if (!(e.isJsonPrimitive() && e.getAsJsonPrimitive().isString())) out.add("6: a deaths entry that is not a plain string: " + e);
        walk(facts, "", out, held, printed);
        return out;
    }

    private static void walk(JsonElement e, String path, List<String> out, Set<String> held, Set<String> printed) {
        if (e.isJsonObject()) {
            for (Map.Entry<String, JsonElement> x : e.getAsJsonObject().entrySet()) {
                String k = x.getKey(), p = path + "." + k;
                if (k.equals("custom")) out.add("2: a key named custom at " + p);
                if (held.contains(k)) out.add("3: a held stat " + p);
                if (path.endsWith(".other_stats") && !printed.contains(k) && !k.endsWith("_m")) out.add("4: an other_stats key no printable id makes: " + p);
                if (k.equals("player") && (path.endsWith(".killed_by_mob") || path.endsWith(".top_killed_by_mob"))) out.add("5: player under " + p);
                if (List.of("dk", "hunted", "blocked").contains(k)) out.add("6: a death record key " + p);
                walk(x.getValue(), p, out, held, printed);
            }
        } else if (e.isJsonArray()) {
            for (JsonElement x : e.getAsJsonArray()) walk(x, path + "[]", out, held, printed);
        } else if (e.isJsonPrimitive()) {
            if (e.getAsJsonPrimitive().isNumber() && e.getAsDouble() < 0) out.add("1: negative " + path + " " + e);
            if (e.getAsJsonPrimitive().isString() && e.getAsString().startsWith("death.")) out.add("6: a raw death key at " + path);
        }
    }

    // ------------------------------------------------------------ the adoption pair builder

    record Pair(String name, JsonObject before, JsonObject after, String block, int applied, Set<String> renamed, Set<String> lost) {}

    /** The fixture list's id list a stat category keys by. */
    static final Map<String, String> IDS = Map.of("mined", "block", "used", "item", "crafted", "item", "broken", "item", "killed", "entity_type", "killed_by", "entity_type", "custom", "custom_stat");

    /**
     * One pair per committed fixture other than the newest (never per probed data_version): the newest stat_fixes entries
     * whose old id that fixture holds, skipping reused ones and broken, picked_up and dropped, at its data_version. A rename's
     * before file holds the old id, a merge's both; the after file adds a new block (mined +3, used MIN_BLOCKS so the Building
     * Report lists it, crafted +40) and a new item (used and crafted +40). The overlay goes on last.
     */
    static List<Pair> adoption(List<JsonObject> fixtures) {
        JsonObject newest = fixtures.get(fixtures.size() - 1);
        List<Pair> out = new ArrayList<>();
        Set<String> targets = new HashSet<>();
        for (JsonElement e : newest.getAsJsonObject("stat_fixes").getAsJsonArray("fixes")) if (e.getAsJsonObject().has("new")) targets.add(e.getAsJsonObject().get("new").getAsString());
        for (JsonObject fx : fixtures.subList(0, fixtures.size() - 1)) {
            int dv = fx.get("data_version").getAsInt();
            JsonObject before = f(dv), after = f(newest.get("data_version").getAsInt());
            int applied = 0;
            Set<String> renamed = new TreeSet<>(), lost = new TreeSet<>();
            for (JsonElement e : newest.getAsJsonObject("stat_fixes").getAsJsonArray("fixes")) {
                JsonObject x = e.getAsJsonObject();
                String c = x.get("category").getAsString().substring(10), old = x.get("old").getAsString(), kind = x.get("kind").getAsString();
                if (x.get("reused").getAsBoolean() || !IDS.containsKey(c) || c.equals("broken") || !fx.getAsJsonArray(IDS.get(c)).contains(x.get("old"))) continue;
                applied++;
                long v = 50 + applied;
                cat(before, c).addProperty(old, v);
                if (kind.equals("merge")) cat(before, c).addProperty(x.get("new").getAsString(), 7);
                if (kind.equals("rename")) { cat(after, c).addProperty(x.get("new").getAsString(), v); renamed.add(c); }
                if (kind.equals("merge")) { cat(after, c).addProperty(x.get("new").getAsString(), v + 7); lost.add(c); }
                if (kind.equals("drop")) lost.add(c);
            }
            Set<String> has = new HashSet<>(), items = new HashSet<>();
            fx.getAsJsonArray("block").forEach(b -> has.add(b.getAsString()));
            fx.getAsJsonArray("item").forEach(b -> items.add(b.getAsString()));
            String block = null, item = null;
            for (String b : new TreeSet<>(newest.getAsJsonArray("block").asList().stream().map(JsonElement::getAsString).toList())) {
                if (has.contains(b) || targets.contains(b) || !newest.getAsJsonArray("recipe_results").contains(new JsonPrimitive(b))) continue;
                Set<String> tags = new HashSet<>();
                newest.getAsJsonObject("block_tags").entrySet().forEach(t -> { if (t.getValue().getAsJsonArray().contains(new JsonPrimitive(b))) tags.add(t.getKey()); });
                if (KeyRules.cls(KeyRules.info(b.substring(10), tags)) == KeyRules.BUILT) { block = b; break; }
            }
            for (String i : new TreeSet<>(newest.getAsJsonArray("item").asList().stream().map(JsonElement::getAsString).toList()))
                if (!items.contains(i) && !targets.contains(i) && !i.equals(block)) { item = i; break; }
            cat(after, "mined").addProperty(block, 3);
            cat(after, "used").addProperty(block, Building.MIN_BLOCKS);
            cat(after, "crafted").addProperty(block, 40);
            cat(after, "used").addProperty(item, 40);
            cat(after, "crafted").addProperty(item, 40);
            overlay(before, after);
            out.add(new Pair(dv + "->" + newest.get("data_version"), before, after, block.substring(10), applied, renamed, lost));
        }
        return out;
    }

    /** A made-up fixture holding these blocks and items; the made-up newest (300) adds a new block and a new item. */
    static JsonObject fake(int dv, String... ids) {
        JsonObject o = new JsonObject();
        o.addProperty("data_version", dv);
        JsonArray bl = new JsonArray();
        for (String i : ids) bl.add(i);
        if (dv == 300) bl.add("minecraft:new_bricks");
        JsonArray it = bl.deepCopy();
        if (dv == 300) it.add("minecraft:new_gadget");
        o.add("block", bl);
        o.add("item", it);
        for (String k : List.of("entity_type", "custom_stat")) o.add(k, new JsonArray());
        JsonArray rr = new JsonArray();
        rr.add("minecraft:new_bricks");
        o.add("recipe_results", rr);
        o.add("block_tags", new JsonObject());
        return o;
    }

    // ------------------------------------------------------------ helpers

    /** The game's fixer pair: the committed before file and the newest jar's recorded output, with the overlay. */
    static JsonObject[] fixerPair(String name) throws Exception {
        JsonObject b = JsonParser.parseString(Files.readString(Fixtures.fixer(name))).getAsJsonObject(), a = JsonParser.parseString(Files.readString(Fixtures.recorded(name + ".json"))).getAsJsonObject();
        overlay(b, a);
        return new JsonObject[]{b, a};
    }

    /**
     * Only shapes the game writes: before gets play_one_minute 600000 below DataVersion 2710 (unless it has one), else both
     * clocks at 600000; after gets play_time = the before clock + 1200, total_world_time 1200 below 2710 else the before
     * clock + 1200, and one more worn-out wooden pickaxe.
     */
    static void overlay(JsonObject before, JsonObject after) {
        JsonObject bc = cat(before, "custom");
        boolean old = before.get("DataVersion").getAsInt() < 2710;
        if (old && !bc.has("minecraft:play_one_minute")) bc.addProperty("minecraft:play_one_minute", 600000);
        if (!old) { bc.addProperty("minecraft:play_time", 600000); bc.addProperty("minecraft:total_world_time", 600000); }
        long clock = bc.get(old ? "minecraft:play_one_minute" : "minecraft:play_time").getAsLong();
        cat(after, "custom").addProperty("minecraft:play_time", clock + 1200);
        cat(after, "custom").addProperty("minecraft:total_world_time", old ? 1200 : clock + 1200);
        JsonObject bb = cat(before, "broken");
        cat(after, "broken").addProperty("minecraft:wooden_pickaxe", (bb.has("minecraft:wooden_pickaxe") ? bb.get("minecraft:wooden_pickaxe").getAsLong() : 0) + 1);
    }

    static JsonObject cat(JsonObject file, String c) {
        JsonObject s = file.getAsJsonObject("stats");
        if (!s.has("minecraft:" + c)) s.add("minecraft:" + c, new JsonObject());
        return s.getAsJsonObject("minecraft:" + c);
    }

    /** A stats file at a DataVersion: "cat.id", value, ... */
    static JsonObject f(int dv, Object... kv) {
        JsonObject o = new JsonObject();
        o.add("stats", new JsonObject());
        o.addProperty("DataVersion", dv);
        for (int i = 0; i < kv.length; i += 2) {
            String[] k = ((String) kv[i]).split("\\.", 2);
            cat(o, k[0]).addProperty("minecraft:" + k[1], ((Number) kv[i + 1]).longValue());
        }
        return o;
    }

    static Stats.Lists lists(String customExtra, String... renames) throws Exception {
        return new Stats.Lists(Files.readString(Path.of("src/main/resources/custom-stats.txt")) + "\n" + customExtra,
                Files.readString(Path.of("src/main/resources/stat-renames.txt")) + "\n" + String.join("\n", renames));
    }

    static Stats.Row read(Stats.Lists l, JsonObject file) throws Exception {
        Path p = dir().resolve("x.json");
        Files.writeString(p, file.toString());
        return Stats.read(p, l);
    }

    static Path dir() throws Exception {
        return Files.createDirectories(root.resolve("d" + dirs++));
    }

    static String uuid(String u) {
        return "00000000-0000-0000-0000-00000000000" + u;
    }

    /** A snapshot folder: each file under its letter's UUID, every one named in usercache.json. */
    static Path snap(Path dir, Map<String, JsonObject> files) throws Exception {
        Files.createDirectories(dir);
        StringBuilder cache = new StringBuilder("[");
        for (Map.Entry<String, JsonObject> e : new TreeMap<>(files).entrySet()) {
            cache.append(cache.length() > 1 ? "," : "").append("{\"uuid\":\"").append(uuid(e.getKey())).append("\",\"name\":\"").append(NAMES.get(e.getKey())).append("\"}");
            Files.writeString(dir.resolve(uuid(e.getKey()) + ".json"), e.getValue().toString());
        }
        Files.writeString(dir.resolve("usercache.json"), cache.append(']').toString());
        return dir;
    }

    static void join(Path data, LocalDate day, String name) throws Exception {
        long noon = java.time.LocalDateTime.of(day.minusDays(1), LocalTime.NOON).toEpochSecond(java.time.ZoneOffset.UTC);
        Files.writeString(Files.createDirectories(data.resolve("events")).resolve(day.minusDays(1) + ".jsonl"), "{\"t\":" + noon + ",\"k\":\"join\",\"p\":\"" + name + "\"}\n");
    }

    record Run(Map<String, Stats.Row> now, Map<String, Stats.Row> prev, Map<String, Stats.Row> today, JsonObject json, List<String> log, Stats.Seen seen) {}

    static Run run(Stats.Lists l, Map<String, JsonObject> before, Map<String, JsonObject> after) throws Exception {
        return run(l, before, after, false);
    }

    /** Stats straight, with these lists: today's load (Seen), the older load against it, the delta and its JSON. overlay: add the clocks first. */
    static Run run(Stats.Lists l, Map<String, JsonObject> before, Map<String, JsonObject> after, boolean overlay) throws Exception {
        if (overlay) for (String k : before.keySet()) overlay(before.get(k), after.get(k));
        Path d = dir();
        Path bd = snap(d.resolve("before"), before), ad = snap(d.resolve("after"), after);
        List<String> log = new ArrayList<>();
        Stats.Seen seen = new Stats.Seen();
        var now = Stats.load(ad, Map.of(), l, log::add, seen);
        var prev = Stats.load(bd, now, l, log::add, null);
        var today = Stats.delta(now, prev, k -> false);
        JsonObject json = Stats.rows(today);
        walk(json);
        return new Run(now, prev, today, json, log, seen);
    }

    /** The categories the older snapshot's rows were rebased in, read again the way FactsBuilder reads it. */
    static Set<String> rebasedOf(Path data) {
        var now = Stats.load(data.resolve("stats").resolve(DAY.toString()));
        Set<String> out = new TreeSet<>();
        Stats.load(data.resolve("stats").resolve(DAY.minusDays(1).toString()), now, l -> { }).forEach((n, r) -> { if (n.equals(KAI)) out.addAll(r.rebased); });
        return out;
    }

    static JsonObject facts(Path data, Settings s, LocalDate day, Set<String> blocks, List<String> log) throws Exception {
        JsonObject fx = new FactsBuilder(data, s).writeTo(null).blockItems(blocks).log(log::add).build(day, AT);
        walk(fx);
        return fx;
    }

    static Settings settings(String owner, String animal, boolean construction) {
        Settings d = Settings.defaults();
        Settings.Paper p = d.paper();
        Settings.Tone t = d.tone();
        Settings s = new Settings(new Settings.Paper(p.name(), p.serverName(), p.tagline(), p.theme(), p.readers(), p.goodAward(), p.badAward(), animal, p.language()),
                new Settings.Tone(t.voice(), t.spice(), t.language(), t.slang(), t.audience(), t.length(), List.of("animal-watch"), t.lexiconAdd(), t.lexiconRemove()),
                new Settings.Owner(owner, d.owner().deskTitle(), List.of(), true), new Settings.Privacy(List.of(), List.of()), new Settings.Schedule(AT, "UTC"),
                d.writer(), d.web(), new Settings.Features(true, true, false, true, 3, "", true), d.alerts());
        return construction ? ConstructionFactsTest.with(s, true, true) : s;
    }

    /** A player's Highlights cells in the plain edition: minutes|mob kills|blocks mined|deaths. */
    static String highlight(String html, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<tr><td>" + name + "</td><td>([^<]*)</td><td>([^<]*)</td><td>([^<]*)</td><td>([^<]*)</td></tr>").matcher(html);
        return m.find() ? m.group(1) + "|" + m.group(2) + "|" + m.group(3) + "|" + m.group(4) : "(no row)";
    }

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("  FAIL  " + what);
        }
    }
}
