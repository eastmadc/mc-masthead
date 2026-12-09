package io.github.eastmadc.masthead.edition;

import io.github.eastmadc.masthead.config.Settings;
import io.github.eastmadc.masthead.facts.FactsBuilder;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The golden check's dumper (tools/golden-check.sh): made-up players through the facts, the prompts of every voice, the
 * plain paper, the kinds prompt and the rendered pages, written to OUT. It must compile against 1.0.3 too, so it uses only
 * what both releases have. Usage: GoldenDump OUT CARDS_DIR (CARDS_DIR holds cards.json and new-mobs.json)
 */
public final class GoldenDump {
    static final LocalDate DAILY = LocalDate.of(2026, 11, 7), WEEKLY = LocalDate.of(2026, 11, 8);   // a Saturday and a Sunday
    static final LocalTime AT = LocalTime.of(5, 30);
    static final String[] NAMES = {"Alice_1", "Bob_22", "Cara_3", "Dee_4", "TownFounder"};
    static final List<String> BUILDER_BLOCKS = List.of("stone", "oak_planks", "cobblestone", "glass", "torch", "spruce_planks", "stone_bricks", "oak_log",
            "oak_stairs", "oak_slab", "glass_pane", "ladder", "oak_fence", "lantern", "chest", "oak_trapdoor", "bricks", "sandstone");

    public static void main(String[] a) throws Exception {
        Path out = Files.createDirectories(Path.of(a[0])), cards = Path.of(a[1]);
        Path data = Files.createTempDirectory("golden-dump");
        world(data);
        Settings s = settings(TestSettings.coop());
        FactsBuilder fb = new FactsBuilder(data, s).blockItems(Set.copyOf(BUILDER_BLOCKS)).paperBuild("test-build");
        JsonObject daily = fb.construction(data.resolve("construction/out/" + DAILY + ".json")).build(DAILY, AT);
        JsonObject weekly = new FactsBuilder(data, s).blockItems(Set.copyOf(BUILDER_BLOCKS)).paperBuild("test-build").build(WEEKLY, AT);
        write(out.resolve("facts-daily.json"), json(daily));
        write(out.resolve("facts-weekly.json"), json(weekly));
        Settings fish = settings(new Settings(new Settings.Paper("The Reef Times", "Reef", "", "a small-town paper", "friends", "Star", "Oops", "tropical_fish"),
                s.tone(), s.owner(), s.privacy(), s.schedule(), s.writer(), s.web(), s.features(), s.alerts()));
        write(out.resolve("facts-weekly-fish.json"), json(new FactsBuilder(data, fish).writeTo(null).paperBuild("test-build").build(WEEKLY, AT)));   // render reads the weekly above
        Map<String, Settings> voices = new LinkedHashMap<>();
        for (String v : Settings.VOICES) {
            Settings.Tone t = s.tone();
            voices.put(v.isEmpty() ? "default" : v, with(s, new Settings.Tone(v, t.spice(), t.language(), t.slang(), "teens", t.length(), t.bits(), List.of(), List.of())));
        }
        voices.put("default-fish", fish);
        for (var v : voices.entrySet()) {
            write(out.resolve("prompt-daily-" + v.getKey() + ".txt"), StylePrompt.prompt(v.getValue(), daily));
            write(out.resolve("prompt-weekly-" + v.getKey() + ".txt"), StylePrompt.prompt(v.getValue(), weekly));
        }
        write(out.resolve("plain-daily.html"), Fallback.edition(s, daily));
        write(out.resolve("plain-weekly.html"), Fallback.edition(s, weekly));
        write(out.resolve("kinds-cards.txt"), tool("kinds", cards.resolve("cards.json").toString()));
        write(out.resolve("kinds-new-mobs.txt"), tool("kinds", cards.resolve("new-mobs.json").toString()));
        // GoldenTool render reads STATE/data/DATE.json (the facts above) with the test paper's settings
        Path frag = write(data.resolve("frag.html"), "<h2>The Daily Cluck</h2><h3>Front page</h3><p>Alice_1 had a busy day.</p>");
        tool("render", data.toString(), WEEKLY.toString(), frag.toString(), out.resolve("render").toString());
        Files.copy(data.resolve("editions").resolve(WEEKLY + ".html"), out.resolve("render").resolve("archive.html"));
        System.out.println("golden dump written: " + out);
    }

    static Settings settings(Settings s) {
        return new Settings(s.paper(), s.tone(), s.owner(), s.privacy(), new Settings.Schedule(AT, "UTC"), s.writer(), s.web(),
                new Settings.Features(true, true, false, true, 3, "", true, true), s.alerts());
    }

    static Settings with(Settings s, Settings.Tone t) {
        return new Settings(s.paper(), t, s.owner(), s.privacy(), s.schedule(), s.writer(), s.web(), s.features(), s.alerts());
    }

    /** GoldenTool's output for one command. */
    static String tool(String... args) throws Exception {
        PrintStream was = System.out;
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        System.setOut(new PrintStream(b, true, StandardCharsets.UTF_8));
        try {
            GoldenTool.main(args);
        } finally {
            System.setOut(was);
        }
        return b.toString(StandardCharsets.UTF_8);
    }

    static String json(JsonObject o) {
        return new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create().toJson(o) + "\n";
    }

    static Path write(Path p, String text) throws Exception {
        Files.createDirectories(p.getParent());
        return Files.writeString(p, text, StandardCharsets.UTF_8);
    }

    // ------------------------------------------------------------ the made-up server

    /** day index (2026-11-01 = 0) -> each player's stats file; value = lifetime base + day * per-day gain. */
    static void world(Path d) throws Exception {
        String cache = "[" + String.join(",", java.util.stream.IntStream.range(0, NAMES.length)
                .mapToObj(i -> "{\"uuid\":\"" + uuid(i) + "\",\"name\":\"" + NAMES[i] + "\"}").toList()) + "]";
        Files.writeString(d.resolve("usercache.json"), cache);
        for (int day : new int[]{0, 5, 6, 7}) {
            Path dir = Files.createDirectories(d.resolve("stats").resolve(LocalDate.of(2026, 11, 1).plusDays(day).toString()));
            Files.writeString(dir.resolve("usercache.json"), cache);
            for (int i = 0; i < NAMES.length; i++) Files.writeString(dir.resolve(uuid(i) + ".json"), statsFile(i, day));
        }
        // the 2026-11-06 window (the daily paper) in 1.0.3's own line format, and the 2026-11-07 window with 1.1.0's fields too
        long n6 = noon(6), n7 = noon(7);
        events(d, LocalDate.of(2026, 11, 6), List.of(
                join(n6, "Alice_1"), join(n6, "Bob_22"), join(n6, "Cara_3"), join(n6, "Dee_4"), join(n6, "TownFounder"),
                death(n6 + 1, "Alice_1", "Alice_1 fell from a high place", "", null),
                death(n6 + 2, "Cara_3", "Cara_3 drowned", "", null),
                death(n6 + 3, "Cara_3", "Cara_3 burned to death", "", null),
                death(n6 + 4, "Bob_22", "Bob_22 was slain by Zombie", "", null),
                death(n6 + 5, "Cara_3", "Cara_3 was shot by Alice_1", "Alice_1", null),
                death(n6 + 6, "Dee_4", "Dee_4 starved to death", "", null),
                death(n6 + 7, "TownFounder", "TownFounder fell from a high place", "", null),
                death(n6 + 8, "TownFounder", "TownFounder burned to death", "", null),
                adv(n6 + 7, "Alice_1", "Diamonds!", null, null), adv(n6 + 8, "Alice_1", "The End", null, null),
                adv(n6 + 9, "Bob_22", "Stone Age", null, null), adv(n6 + 10, "Cara_3", "Monsters Hunted", null, null)));
        events(d, LocalDate.of(2026, 11, 7), List.of(
                join(n7, "Alice_1"), join(n7, "Bob_22"), join(n7, "Cara_3"), join(n7, "Dee_4"), join(n7, "TownFounder"),
                death(n7 + 1, "Dee_4", "Dee_4 hit the ground too hard", "", "death.attack.fall"),
                death(n7 + 2, "Bob_22", "Bob_22 starved to death", "", "death.attack.starve"),
                death(n7 + 3, "Cara_3", "Cara_3 was blown up by Creeper", "", "death.attack.explosion.player"),
                death(n7 + 4, "Alice_1", "Alice_1 drowned", "", "death.attack.drown"),
                death(n7 + 5, "Alice_1", "Alice_1 was slain by Bob_22", "Bob_22", "death.attack.player"),
                death(n7 + 6, "TownFounder", "TownFounder burned to death", "", "death.attack.onFire"),
                death(n7 + 7, "TownFounder", "TownFounder hit the ground too hard", "", "death.attack.fall"),
                adv(n7 + 6, "TownFounder", "What Goes Around Comes Around", "challenge", "minecraft:adventure/what_goes_around_comes_around"),
                adv(n7 + 7, "Dee_4", "Very Very Frightening", "challenge", "minecraft:adventure/very_very_frightening"),
                adv(n7 + 8, "Bob_22", "Hot Stuff", "task", "minecraft:husbandry/hot_stuff"),
                adv(n7 + 9, "Cara_3", "Isn't It Iron Pick?", "task", "minecraft:story/iron_tools"),
                adv(n7 + 10, "Alice_1", "Sky's the Limit", "goal", "minecraft:end/elytra")));
        String b6 = String.join("\n",
                blot(n6, "rode_horse", "Alice_1", "Bob_22", "skeleton_horse", 1), blot(n6, "killed_pet", "Bob_22", "Cara_3", "wolf", 1),
                blot(n6, "broke_bed", "Dee_4", "Alice_1", "", 1),
                blot(n6, "egged", "Cara_3", "Bob_22", "", 12), blot(n6, "reeled_in", "Alice_1", "Dee_4", "", 4),
                blot(n6, "broke_container", "Bob_22", "TownFounder", "trapped_chest", 1), blot(n6, "bonked", "Dee_4", "Cara_3", "snowball", 6),
                "{\"t\":" + n6 + ",\"k\":\"took_from\",\"a\":\"Bob_22\",\"b\":\"TownFounder\",\"items\":{\"golden_carrot\":29}}") + "\n";
        Files.writeString(Files.createDirectories(d.resolve("blotter")).resolve("2026-11-06.jsonl"), b6);
        Files.writeString(d.resolve("blotter").resolve("2026-11-07.jsonl"), blot(n7, "rode_horse", "Cara_3", "Alice_1", "skeleton_horse", 1) + "\n"
                + blot(n7, "killed_pet", "Alice_1", "Bob_22", "tropical_fish", 1) + "\n");
        Files.createDirectories(d.resolve("health"));
        Files.writeString(d.resolve("health").resolve("2026-11-06.jsonl"), "{\"t\":" + n6 + ",\"tps\":19.94,\"on\":4}\n{\"t\":" + (n6 + 60) + ",\"tps\":18.5,\"on\":5}\n");
        Files.writeString(d.resolve("health").resolve("2026-11-07.jsonl"), "{\"t\":" + n7 + ",\"tps\":20,\"on\":3}\n");
        // construction news for the daily paper, as the fold writes it: a permit, a ribbon and a broken build
        write(d.resolve("construction/out/" + DAILY + ".json"), "{\"version\":1,\"construction\":{\"opening\":false,\"entries\":["
                + "{\"tag\":\"permit\",\"permit\":4,\"builders\":[\"Cara_3\"],\"kind\":\"house\",\"day\":1,\"blocks_total\":90,\"angle\":\"day\"},"
                + "{\"tag\":\"ribbon\",\"permit\":2,\"builders\":[\"Bob_22\",\"Alice_1\"],\"kind\":\"castle\",\"day\":5,\"blocks_total\":2400,\"angle\":\"finished\"}]},"
                + "\"blotter\":[{\"what\":\"broke_build\",\"by\":\"Dee_4\",\"to\":\"Cara_3\",\"n\":30,\"x\":\"house\"}]}");
    }

    static String uuid(int i) {
        return "00000000-0000-0000-0000-00000000000" + "abcde".charAt(i);
    }

    static long noon(int novDay) {
        return LocalDateTime.of(LocalDate.of(2026, 11, novDay), LocalTime.NOON).toEpochSecond(ZoneOffset.UTC);
    }

    /** id -> {lifetime base, per-day gain}; "custom.x" is minecraft:custom's minecraft:x. Dee's mined goes down on the 8th (a restore). */
    static String statsFile(int p, int day) {
        Map<String, long[]> m = new LinkedHashMap<>();
        java.util.function.BiConsumer<String, long[]> s = m::put;
        s.accept("custom.play_time", new long[]{720000, new long[]{144000, 72000, 96000, 36000, 60000}[p]});
        s.accept("custom.total_world_time", new long[]{720000, new long[]{144000, 72000, 96000, 36000, 60000}[p]});
        switch (p) {
            case 0 -> {   // Alice: a fighter with 20 kinds of kills, friendly kills, three egg colours and stats past the named ones
                String[] mobs = {"zombie", "skeleton", "creeper", "spider", "enderman", "witch", "slime", "drowned", "husk", "stray", "pillager", "phantom",
                        "blaze", "ghast", "magma_cube", "piglin", "hoglin", "wolf", "fox", "copper_golem", "happy_ghast", "cave_spider"};
                long[] per = {30, 20, 10, 8, 5, 4, 3, 3, 2, 2, 2, 2, 1, 1, 1, 1, 1, 2, 3, 1, 1, 1};
                long all = 0;
                for (int i = 0; i < mobs.length; i++) { s.accept("killed." + mobs[i], new long[]{per[i] * 9, per[i]}); all += per[i]; }
                s.accept("custom.mob_kills", new long[]{all * 9, all});
                s.accept("killed_by.zombie", new long[]{4, 1});
                s.accept("killed_by.skeleton", new long[]{3, 1});
                s.accept("custom.deaths", new long[]{20, 2});
                s.accept("mined.diamond_ore", new long[]{30, 3});
                s.accept("mined.deepslate_diamond_ore", new long[]{40, 4});
                s.accept("mined.stone", new long[]{9000, 400});
                s.accept("used.egg", new long[]{500, 60});
                s.accept("used.blue_egg", new long[]{200, 30});
                s.accept("used.brown_egg", new long[]{100, 20});
                s.accept("used.diamond_pickaxe", new long[]{4000, 400});
                s.accept("crafted.torch", new long[]{900, 64});
                s.accept("custom.jump", new long[]{30000, 300});
                s.accept("custom.walk_one_cm", new long[]{9000000, 500000});
                s.accept("custom.damage_dealt", new long[]{90000, 2000});
                s.accept("custom.open_chest", new long[]{900, 20});
                s.accept("custom.pot_flower", new long[]{5, 2});
                s.accept("custom.aviate_one_cm", new long[]{5000000, 150000});
            }
            case 1 -> {   // Bob: a builder with 18 kinds of block placed and a few item uses
                long k = 1000;
                for (String b : BUILDER_BLOCKS) { s.accept("used." + b, new long[]{k * 10, k}); k -= 50; }
                s.accept("used.ender_pearl", new long[]{400, 40});
                s.accept("used.bow", new long[]{300, 30});
                s.accept("used.fishing_rod", new long[]{200, 20});
                s.accept("mined.stone", new long[]{9000, 900});
                s.accept("mined.dirt", new long[]{3000, 300});
                s.accept("crafted.oak_planks", new long[]{4000, 400});
                s.accept("custom.jump", new long[]{60000, 6000});
                s.accept("custom.deaths", new long[]{8, 1});
                s.accept("custom.mob_kills", new long[]{33 + (day >= 6 ? 9 : 0), 2});
                s.accept("killed.zombie", new long[]{30, 2});
                s.accept("killed.happy_ghast", new long[]{2 + (day >= 6 ? 4 : 0), 0});   // friendly kills on the daily paper's day only
                s.accept("killed.copper_golem", new long[]{1 + (day >= 6 ? 5 : 0), 0});
                s.accept("custom.sprint_one_cm", new long[]{2000000, 80000});
            }
            case 2 -> {   // Cara: eggs, chickens, cake, trades and a first breeze on the 8th
                s.accept("used.egg", new long[]{3000, 150});
                s.accept("killed.chicken", new long[]{200, 12});
                s.accept("custom.mob_kills", new long[]{200 + (day >= 7 ? 1 : 0), 12});
                if (day >= 7) s.accept("killed.breeze", new long[]{1, 0});
                s.accept("killed_by.creeper", new long[]{5, 1});
                s.accept("custom.deaths", new long[]{40, 3});
                s.accept("custom.eat_cake_slice", new long[]{30, 4});
                s.accept("custom.traded_with_villager", new long[]{500, 25});
                s.accept("custom.animals_bred", new long[]{90, 4});
                s.accept("custom.fish_caught", new long[]{40, 3});
                s.accept("custom.horse_one_cm", new long[]{300000, 50000});
                s.accept("custom.bell_ring", new long[]{3, 1});
                s.accept("crafted.iron_pickaxe", new long[]{3, 1});   // with her Isn't It Iron Pick? on the 7th: a tech-tree read (F2)
            }
            case 3 -> {   // Dee: a quiet miner whose stone count goes down on the 8th (a backup restore)
                s.accept("mined.stone", new long[]{3000, 100});
                s.accept("mined.coal_ore", new long[]{300, 10});
                s.accept("custom.walk_one_cm", new long[]{3000000, 100000});
                s.accept("custom.deaths", new long[]{6, 1});
            }
            default -> {   // TownFounder, the owner: a kill feed with joke rows and others, diamond tools
                s.accept("killed.zombie", new long[]{500, 5});
                s.accept("killed.silverfish", new long[]{900, 20});
                s.accept("killed.rabbit", new long[]{20, 2});
                s.accept("killed.iron_golem", new long[]{40, 6});
                s.accept("custom.mob_kills", new long[]{1460, 33});
                s.accept("used.diamond_pickaxe", new long[]{9000, 300});
                s.accept("used.diamond_sword", new long[]{900, 30});
                s.accept("used.diamond_spear", new long[]{50, 5});
                s.accept("mined.stone", new long[]{40000, 1800});
                s.accept("crafted.hopper", new long[]{200, 28});
                s.accept("custom.deaths", new long[]{3, 0});
            }
        }
        Map<String, Map<String, Long>> cats = new LinkedHashMap<>();
        for (var e : m.entrySet()) {
            String[] k = e.getKey().split("\\.");
            long v = e.getValue()[0] + day * e.getValue()[1];
            if (p == 3 && k[0].equals("mined") && day == 7) v -= 800;   // the restore
            if (v > 0) cats.computeIfAbsent(k[0], x -> new LinkedHashMap<>()).put(k[1], v);
        }
        StringBuilder b = new StringBuilder("{\"stats\":{");
        int i = 0;
        for (var c : cats.entrySet()) {
            b.append(i++ > 0 ? "," : "").append("\"minecraft:").append(c.getKey()).append("\":{");
            int j = 0;
            for (var v : c.getValue().entrySet()) b.append(j++ > 0 ? "," : "").append("\"minecraft:").append(v.getKey()).append("\":").append(v.getValue());
            b.append("}");
        }
        return b.append("},\"DataVersion\":4440}").toString();
    }

    static void events(Path d, LocalDate day, List<String> lines) throws Exception {
        Files.writeString(Files.createDirectories(d.resolve("events")).resolve(day + ".jsonl"), String.join("\n", lines) + "\n");
    }

    static String join(long t, String p) {
        return "{\"t\":" + t + ",\"k\":\"join\",\"p\":\"" + p + "\"}";
    }

    /** dk null: a 1.0.3 line (no dk, no "v"); otherwise a 1.1.0 line. */
    static String death(long t, String p, String msg, String killer, String dk) {
        return "{\"t\":" + t + ",\"k\":\"death\",\"p\":\"" + p + "\",\"msg\":\"" + msg + "\",\"killer\":\"" + killer + "\""
                + (dk == null ? "" : ",\"dk\":\"" + dk + "\",\"v\":2") + "}";
    }

    static String adv(long t, String p, String title, String frame, String id) {
        return "{\"t\":" + t + ",\"k\":\"adv\",\"p\":\"" + p + "\",\"title\":\"" + title.replace("\"", "\\\"") + "\""
                + (frame == null ? "" : ",\"frame\":\"" + frame + "\",\"id\":\"" + id + "\"") + "}";
    }

    static String blot(long t, String k, String a, String b, String x, int n) {
        return "{\"t\":" + t + ",\"k\":\"" + k + "\",\"a\":\"" + a + "\",\"b\":\"" + b + "\",\"x\":\"" + x + "\",\"n\":" + n + "}";
    }
}
