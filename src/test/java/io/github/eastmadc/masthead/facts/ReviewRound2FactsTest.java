package io.github.eastmadc.masthead.facts;

import io.github.eastmadc.masthead.config.Settings;
import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Set;

/** PRIV-R2-3: with construction news on, the stats never hand the writer a player's placed blocks. */
public final class ReviewRound2FactsTest {
    static void t(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    /** A9: eggs thrown counts every egg in Stats.EGGS, and an old spelling that is itself an egg is never read twice. */
    static void eggs() throws Exception {
        Settings d = Settings.defaults();
        Settings.Tone tn = d.tone();
        Settings s = new Settings(d.paper(), new Settings.Tone(tn.voice(), tn.spice(), tn.language(), tn.slang(), tn.audience(), tn.length(), List.of("animal-watch"), tn.lexiconAdd(),
                tn.lexiconRemove()), d.owner(), d.privacy(), d.schedule(), d.writer(), d.web(), d.features(), d.alerts());
        JsonObject f = eggDay(s, "\"minecraft:egg\":3,\"minecraft:blue_egg\":5,\"minecraft:brown_egg\":2");
        t(f.getAsJsonObject("today").getAsJsonObject("fellow_kai").get("eggs").getAsLong() == 10 && f.getAsJsonObject("season_totals").getAsJsonObject("fellow_kai").get("eggs").getAsLong() == 10,
                "A9: egg 3 + blue 5 + brown 2: " + f.get("today"));
        JsonObject w = f.getAsJsonObject("chicken_watch");
        t(w.getAsJsonObject("today").get("eggs_thrown").getAsLong() == 10 && w.getAsJsonObject("season").get("top_egg_thrower").getAsString().equals("fellow_kai"), "A9: Chicken Watch counts every egg: " + w);
        t(eggDay(s, "\"minecraft:egg\":40,\"minecraft:blue_egg\":60").getAsJsonObject("awards").toString().contains("threw 100 eggs"), "A9: 60 blue and 40 white eggs: threw 100 eggs");
        Path dir = Files.createTempDirectory("r2-eggs");
        Stats.Lists l = new Stats.Lists(Files.readString(Path.of("src/main/resources/custom-stats.txt")), Files.readString(Path.of("src/main/resources/stat-renames.txt")) + "\nused egg blue_egg\n");
        Path stale = dir.resolve("stale.json"), up = dir.resolve("up.json");
        Files.writeString(stale, "{\"stats\":{\"minecraft:used\":{\"minecraft:egg\":100}}}");
        Files.writeString(up, "{\"stats\":{\"minecraft:used\":{\"minecraft:blue_egg\":100}}}");
        t(Stats.read(stale, l).num("eggs") == 100 && Stats.read(up, l).num("eggs") == 100, "A9: an egg renamed to another egg is read once: "
                + Stats.read(stale, l).num("eggs") + " " + Stats.read(up, l).num("eggs"));
    }

    /** facts for one player whose used map gains these eggs today (from none). */
    static JsonObject eggDay(Settings s, String used) throws Exception {
        Path dir = Files.createTempDirectory("r2-eggs");
        LocalDate day = LocalDate.of(2026, 11, 3);
        for (int i = 0; i < 2; i++) {
            Path st = Files.createDirectories(dir.resolve("stats").resolve(day.minusDays(1 - i).toString()));
            Files.writeString(st.resolve("usercache.json"), "[{\"uuid\":\"00000000-0000-0000-0000-00000000000a\",\"name\":\"fellow_kai\"}]");
            Files.writeString(st.resolve("00000000-0000-0000-0000-00000000000a.json"), "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_time\":" + 1200 * (60 + 60 * i)
                    + "},\"minecraft:used\":{" + (i == 0 ? "" : used) + "}}}");
        }
        return new FactsBuilder(dir, s).writeTo(null).build(day, LocalTime.of(5, 30));
    }

    /** D1: the reviewed new mobs score as friendly kills; the others are only counted. */
    static void newMobs() {
        Stats.Row r = new Stats.Row();
        r.maps.put("killed", new java.util.LinkedHashMap<>(java.util.Map.of("copper_golem", 2L, "happy_ghast", 2L, "nautilus", 8L, "sulfur_cube", 8L)));
        String why = Awards.pick(java.util.Map.of("Kai_Ore", r), new Events(), Set.of("Kai_Ore"), List.of()).getAsJsonObject("headless_chicken").get("reasons").toString();
        t(why.contains("killed 2 copper golems") && why.contains("killed 2 happy ghasts") && !why.contains("nautilus") && !why.contains("sulfur"), "D1 reasons: " + why);
        t(Awards.SUS_KILLS.get("copper_golem") == 10 && Awards.SUS_KILLS.get("happy_ghast") == 15 && !Awards.SUS_KILLS.containsKey("nautilus")
                && !Awards.SUS_KILLS.containsKey("sulfur_cube"), "D1 weights: copper_golem 10, happy_ghast 15, nautilus and sulfur_cube none");
        String mobs = io.github.eastmadc.masthead.content.Fixtures.newest().getAsJsonArray("entity_type").toString();
        for (String m : List.of("copper_golem", "happy_ghast", "nautilus", "sulfur_cube")) t(mobs.contains("\"minecraft:" + m + "\""), "D1: " + m + " is in the newest game");
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("r2-facts");
        LocalDate day = LocalDate.of(2026, 11, 3);
        for (int i = 0; i < 2; i++) {
            Path s = Files.createDirectories(dir.resolve("stats").resolve(day.minusDays(1 - i).toString()));
            Files.writeString(s.resolve("usercache.json"), "[{\"uuid\":\"00000000-0000-0000-0000-00000000000a\",\"name\":\"PrivateAlex\"}]");
            int n = 100 * (1 + 9 * i);
            Files.writeString(s.resolve("00000000-0000-0000-0000-00000000000a.json"), "{\"stats\":{\"minecraft:custom\":{\"minecraft:play_time\":" + (1200 * (60 + 60 * i))
                    + ",\"minecraft:nautilus_one_cm\":" + (250000 * i) + ",\"minecraft:happy_ghast_one_cm\":" + (90000 * i)
                    + ",\"minecraft:raid_win\":" + i + ",\"minecraft:bell_ring\":" + (2 * i) + ",\"minecraft:sleep_in_bed\":" + (3 * i)
                    + "},\"minecraft:used\":{\"minecraft:cobbled_deepslate\":" + n + ",\"minecraft:pale_moss_block\":" + n + ",\"minecraft:ender_pearl\":" + (i + 1) * 3
                    + "},\"minecraft:mined\":{\"minecraft:stone\":" + n + "},\"minecraft:broken\":{\"minecraft:iron_pickaxe\":" + (i + 1) + "}}}");
        }
        Set<String> blocks = Set.of("cobbled_deepslate", "pale_moss_block", "stone");
        Settings d = Settings.defaults();
        Settings.Owner o = d.owner();
        Settings owned = new Settings(d.paper(), d.tone(), new Settings.Owner("PrivateAlex", o.deskTitle(), o.lore(), o.hoursOk()), d.privacy(), d.schedule(),
                d.writer(), d.web(), d.features(), d.alerts(), d.construction());
        for (boolean print : List.of(false, true)) {
            Settings on = ConstructionFactsTest.with(owned, true, print);
            JsonObject f = new FactsBuilder(dir, on).writeTo(null).blockItems(blocks).build(day, LocalTime.of(5, 30));
            String today = f.getAsJsonObject("today").toString(), owner = f.getAsJsonObject("owner").toString();
            t(!today.contains("cobbled_deepslate") && !today.contains("pale_moss") && today.contains("ender_pearl"), "PRIV-R2-3 (print " + print + "): today " + today);
            t(!owner.contains("cobbled_deepslate") && !owner.contains("pale_moss") && owner.contains("ender_pearl"), "PRIV-R2-3 (print " + print + "): owner " + owner);
            JsonObject none = new FactsBuilder(dir, on).writeTo(null).blockItems(Set.of()).build(day, LocalTime.of(5, 30));
            String all = none.getAsJsonObject("today").toString() + none.getAsJsonObject("owner").getAsJsonObject("today");
            t(all.contains("\"used\":{}") && !all.contains("ender_pearl") && !all.contains("cobbled_deepslate"), "PRIV-R2-3: no block list from the server: every used map is emptied: " + all);
            t(!none.getAsJsonObject("owner").getAsJsonObject("season").toString().contains("cobbled_deepslate"), "PRIV-R2-3: no block list: top_used empty");
        }
        // the new mounts (nautilus, happy ghast) reach the writer (they were never read before); a bed count never does (beds are only broken beds)
        String rode = new FactsBuilder(dir, owned).writeTo(null).build(day, LocalTime.of(5, 30)).getAsJsonObject("today").toString();
        t(rode.contains("nautilus_m") && rode.contains("happy_ghast_m"), "mounts in today: " + rode);
        t(rode.contains("\"raids_won\":1") && rode.contains("\"bells_rung\":2") && rode.contains("\"broken\":{\"iron_pickaxe\":1}") && !rode.contains("sleep"),
                "raids, bells and worn-out tools in today, no sleep count: " + rode);
        JsonObject off = new FactsBuilder(dir, owned).writeTo(null).blockItems(blocks).build(day, LocalTime.of(5, 30));
        t(off.getAsJsonObject("today").toString().contains("pale_moss_block"), "construction off: the stats are unchanged");
        // owner.name in another case than the in-game name still drops the owner's hours (owner.hours-ok: false)
        Settings lower = new Settings(d.paper(), d.tone(), new Settings.Owner("privatealex", o.deskTitle(), o.lore(), false), d.privacy(), d.schedule(),
                d.writer(), d.web(), d.features(), d.alerts(), d.construction());
        JsonObject lf = new FactsBuilder(dir, lower).writeTo(null).build(day, LocalTime.of(5, 30));
        t(lf.has("owner") && !lf.toString().replace("\"play_min\":[]", "").contains("play_min"), "owner.name case: hours stay: " + lf);
        eggs();
        newMobs();
        // award reasons use the paper's one plural: young readers spot "wolfs" and "foxs"
        Stats.Row pets = new Stats.Row();
        pets.maps.put("killed", new java.util.LinkedHashMap<>(java.util.Map.of("wolf", 2L, "fox", 3L, "cat", 1L)));
        JsonObject aw = Awards.pick(java.util.Map.of("PrivateAlex", pets), ConstructionFactsTest.emptyEvents(), Set.of("PrivateAlex"), List.of());
        t(aw.getAsJsonObject("headless_chicken").get("reasons").toString().equals("[\"killed 2 wolves\",\"killed 3 foxes\",\"killed 1 cat\"]"), "award reasons in plural: " + aw);
        System.out.println("ReviewRound2FactsTest: ok");
    }
}
