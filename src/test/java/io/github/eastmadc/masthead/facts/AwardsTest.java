package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.collect.DeathText;
import io.github.eastmadc.masthead.content.Fixtures;
import io.github.eastmadc.masthead.edition.Lexicon;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * E1: a goofy death is opt-in, by a marked base whose line names nobody. F1, F2: advancement prices, and the titles they
 * are keyed by. Plain main(); throws on the first failure.
 */
public final class AwardsTest {
    static final LocalDate DAY = LocalDate.of(2026, 11, 10);
    static final Set<String> PLAYERS = Set.of("Kai_Ore", "Steve", "Kai", "Alex");
    static int checks = 0;

    public static void main(String[] args) throws Exception {
        goofy();
        advancements();
        titles();
        blotter();
        System.out.println("AwardsTest PASS (" + checks + " checks)");
    }

    static void goofy() throws Exception {
        Map<String, String> all = new HashMap<>();   // every listed base injected as goofy
        for (String b : Events.KNOWN.keySet()) all.put(b, "x");
        for (JsonObject f : Fixtures.each()) {
            JsonObject deaths = f.getAsJsonObject("deaths");
            for (String k : deaths.keySet()) {
                String base = DeathText.base(k), text = english(deaths.get(k).getAsString(), "Zombie");
                if (!text.startsWith("Kai_Ore ")) continue;   // message_too_long and badRespawnPoint.link are not whole lines
                boolean named = !k.substring(base.length()).replace(".message", "").isEmpty();
                String label = FactsBuilder.MARKS.get(base), got = goofy(death(text, k, ""), FactsBuilder.MARKS);
                if (label != null && !named)
                    check(got.equals("died in a goofy way (" + label + "): \"" + text + "\"") && !got.contains("death."), k + " is goofy with its label: " + got);
                else check(got.isEmpty(), k + " is not goofy: " + got);
                if (named) check(goofy(death(text, k, ""), all).isEmpty(), k + " names a mob: not goofy even when every base is marked");
            }
        }
        // named mobs: never goofy, whatever the base
        for (String[] m : new String[][]{{"death.attack.lava.player", "Zombie"}, {"death.attack.onFire.player", "Blaze"}, {"death.attack.onFire.player", "Zombie"},
                {"death.attack.inFire.player", "Blaze"}, {"death.attack.drown.player", "Drowned"}, {"death.attack.freeze.player", "Frostbite"}}) {
            String text = english(Fixtures.newest().getAsJsonObject("deaths").get(m[0]).getAsString(), m[1]);
            check(goofy(death(text, m[0], ""), all).isEmpty(), "not goofy: " + text);
        }
        // the bases a mob, a mob's effect or the body can cause, or that 1.0.3 roasted only when they named who did it
        for (String k : List.of("death.attack.outOfWorld", "death.attack.freeze", "death.attack.onFire", "death.fell.killer", "death.attack.starve",
                "death.attack.cramming", "death.fell.finish", "death.attack.lightningBolt", "death.attack.badRespawnPoint.message", "death.attack.outsideBorder",
                "death.attack.stalagmite", "death.attack.arrow")) {
            String b = DeathText.base(k);
            check(Events.KNOWN.containsKey(b) && !FactsBuilder.MARKS.containsKey(b), b + " is listed and not goofy");
            check(goofy(death(english(Fixtures.newest().getAsJsonObject("deaths").get(k).getAsString(), "Arrow"), k, ""), FactsBuilder.MARKS).isEmpty(), k + " scores nothing");
        }
        Map<String, String> hazards = Map.of("death.attack.explosion", "blew up", "death.attack.anvil", "squashed", "death.attack.lava", "swam in lava");
        // PvP onto a hazard: only the PvP pair; with no killer the hazard is goofy
        JsonObject pvp = pick(read(death("Kai_Ore blew up", "death.attack.explosion", "Steve")), hazards);
        check(pvp.getAsJsonObject("headless_chicken").get("reasons").toString().equals("[\"got taken out by their own friend Steve\"]")
                && pvp.getAsJsonObject("golden_egg").get("winner").getAsString().equals("Steve"), "PvP onto TNT: only the PvP pair: " + pvp);
        check(goofy(death("Kai_Ore was squashed by a falling anvil", "death.attack.anvil", "Steve"), hazards).isEmpty(), "PvP onto an anvil: not goofy");
        check(goofy(death("Kai_Ore blew up", "death.attack.explosion", ""), hazards).contains("(blew up)"), "TNT with no killer: goofy");
        check(goofy(death("Kai_Ore blew up", "death.attack.explosion", "") .replace(",\"v\"", ",\"self\":true,\"v\""), hazards).isEmpty(), "self: not goofy");
        check(goofy(death("Kai_Ore tried to swim in lava", "death.attack.lava", "").replace(",\"v\"", ",\"hunted\":true,\"v\""), hazards).isEmpty(), "hunted: not goofy");
        // DeathCheck (the release check's measured goofy column) gives each death its own result
        Path dc = write(death("Kai_Ore blew up", "death.attack.explosion", ""), death("Kai_Ore blew up", "death.attack.explosion", "").replace(",\"v\"", ",\"self\":true,\"v\""),
                death("Kai_Ore tried to swim in lava", "death.attack.lava", "").replace(",\"v\"", ",\"hunted\":true,\"v\""), death("Kai_Ore was slain by Steve", "death.attack.player", "Steve"));
        List<String> dcRows = DeathCheck.deaths(dc, DAY, FactsBuilder.MARKS).stream().map(r -> r[0] + ", " + r[1] + ", " + r[2]).toList();
        check(dcRows.equals(List.of("death.attack.explosion, false, blew up", "death.attack.explosion, true, no",
                "death.attack.lava, true, no", "death.attack.player, true, no")), "DeathCheck rows: " + dcRows);
        // and compares the raw killer, self and hunted with the table: a hunted line is not account 2's kill credit, and no name prints
        Path tc = write(death("Kai_Ore blew up", "death.attack.explosion", "Steve"), death("Kai_Ore blew up", "death.attack.explosion", "").replace(",\"v\"", ",\"hunted\":true,\"v\""));
        String hit = "Hit, then TNT ; all ; death\\.attack\\.explosion ; account 2 ; no";
        List<String> dcOut = DeathCheck.check(tc, List.of(hit, hit), "26.4", DAY, List.of("Kai_Ore", "Steve"), FactsBuilder.MARKS);
        check(dcOut.equals(List.of("PASS Hit, then TNT: [death.attack.explosion, account 2, no]",
                "FAIL Hit, then TNT: [death.attack.explosion, hunted, no] want [death\\.attack\\.explosion, account 2, no]")), "DeathCheck table: " + dcOut);
        // the stored line's ending is compared, a stranger's kill prints no name, and the datapack's laser death after the table is not a missing row
        String tagged = "Name-tagged mob ; all ; death\\.attack\\.mob ; none ; no ; was slain by Zombie", pvpRow = "PvP ; all ; death\\.attack\\.player ; account 2 ; no";
        Path tl = write(death("Kai_Ore was slain by Bob", "death.attack.mob", ""), death("Kai_Ore was slain by Zombie", "death.attack.mob", ""),
                death("Kai_Ore was slain by Alex", "death.attack.player", "Alex"),
                "{\"t\":100,\"k\":\"death\",\"p\":\"Kai_Ore\",\"msg\":\"death.attack.laser\",\"killer\":\"\",\"dk\":\"death.attack.laser\",\"v\":2}");
        List<String> tlOut = DeathCheck.check(tl, List.of(tagged, tagged, pvpRow), "26.4", DAY, List.of("Kai_Ore", "Steve"), FactsBuilder.MARKS);
        check(tlOut.equals(List.of("FAIL Name-tagged mob: [death.attack.mob, none, no] want [death\\.attack\\.mob, none, no, ends \"was slain by Zombie\"]",
                "PASS Name-tagged mob: [death.attack.mob, none, no]",
                "FAIL PvP: [death.attack.player, a player not in --allow, no] want [death\\.attack\\.player, account 2, no]")), "DeathCheck ending, stranger, laser: " + tlOut);
        List<String> table = Files.readAllLines(Path.of("tools/death-table.txt"));
        check(DeathCheck.check(write(), table, "1.21.8", DAY, List.of(), FactsBuilder.MARKS).equals(List.of("FAIL 0 deaths read, 0 death lines, 9 table rows for 1.21.8"))
                && DeathCheck.check(write(), table, "26.4", DAY, List.of(), FactsBuilder.MARKS).equals(List.of("FAIL 0 deaths read, 0 death lines, 10 table rows for 26.4")),
                "tools/death-table.txt: 9 rows on 1.21.8, 10 on 26.4");
        check(pick(read(death("Alex was frozen to death by Steve", "death.attack.freeze.player", "Steve")), all).getAsJsonObject("headless_chicken")
                .get("reasons").toString().equals("[\"got taken out by their own friend Steve\"]"), "a PvP freeze: only the PvP pair");
        // 1.0.3 lines carry no dk: never goofy
        for (String l : List.of("{\"t\":100,\"k\":\"death\",\"p\":\"Kai_Ore\",\"msg\":\"Kai_Ore drowned\",\"killer\":\"\"}",
                "{\"t\":100,\"k\":\"death\",\"p\":\"Kai\",\"msg\":\"Kai walked into fire while fighting Zombie\",\"killer\":\"\",\"v\":2}",
                "{\"t\":100,\"k\":\"death\",\"p\":\"Alex\",\"msg\":\"Alex was frozen to death by Steve\",\"killer\":\"Steve\"}"))
            check(goofy(l, all).isEmpty(), "no dk: not goofy: " + l);
        // a dropped line (killed by a hidden player) between two others leaves each its own result
        Events ev = Events.read(write(death("Kai_Ore drowned", "death.attack.drown", ""), death("Kai_Ore was slain by Juno", "death.attack.player", "Juno"),
                death("Kai_Ore tried to swim in lava", "death.attack.lava", "").replace(",\"v\"", ",\"hunted\":true,\"v\"")), DAY, 0, Long.MAX_VALUE, Set.of("juno"), PLAYERS);
        check(pick(ev, Map.of("death.attack.drown", "drowned", "death.attack.lava", "swam in lava")).getAsJsonObject("headless_chicken").get("reasons").toString()
                .equals("[\"died in a goofy way (drowned): \\\"Kai_Ore drowned\\\"\"]"), "around a hidden killer's line: " + pick(ev, hazards));
        // a death type no Masthead has reviewed: goofy only once a person marks it
        String hazard = death("Kai_Ore was zapped", "death.attack.newHazard", "");
        check(goofy(hazard, FactsBuilder.MARKS).isEmpty() && goofy(hazard, Map.of()).isEmpty(), "newHazard unlisted: not goofy");
        check(goofy(hazard, Map.of("death.attack.newHazard", "hazard")).contains("(hazard)"), "newHazard injected as goofy hazard: goofy");
    }

    static void advancements() throws Exception {
        check(Awards.price("Two Birds, One Arrow", "challenge", "minecraft:adventure/two_birds_one_arrow") == 50, "an unreviewed challenge: 50");
        check(Awards.price("What Goes Around Comes Around", "task", "minecraft:adventure/what_goes_around_comes_around") == 40, "the 26.4 task: its price, not 10");
        check(Awards.price("Who Needs Rockets", "task", "minecraft:adventure/who_needs_rockets") == 50, "a title without its question mark: its price");
        check(Awards.price("Hired Help", "goal", "minecraft:adventure/summon_iron_golem") == 30, "an unreviewed goal: 30");
        check(Awards.price("Free the End", "goal", "minecraft:end/kill_dragon") == 120, "Free the End: 120");
        // the upgrade day: 1.0.3's lines have no id and score as 1.0.3 did
        check(Awards.price("Return to Sender", "challenge", null) == 70, "id-less Return to Sender: 70");
        check(Awards.price("Two Birds, One Arrow", "challenge", null) == 10, "an id-less unlisted challenge: 10");
        for (String frame : List.of("challenge", "goal", "task")) check(Awards.price("Gem Hunter", frame, "somepack:gems/" + frame) == 10, "a datapack " + frame + ": 10");
        check(Awards.price("Free the End", "challenge", "somepack:foo/fake") == 10, "a datapack copying a vanilla title: 10");
        String two = adv("Kai_Ore", "Two Birds, One Arrow", "challenge", "minecraft:adventure/two_birds_one_arrow"),
                duel = adv("Alex", "Sniper Duel", "challenge", "minecraft:adventure/sniper_duel");
        check(egg(read(adv("Kai_Ore", "Gem Hunter", "challenge", "somepack:gems/a"), adv("Kai_Ore", "Big Dig", "goal", "somepack:gems/b")), ore(8), List.of())
                .equals("Alex"), "a datapack day: two datapack advancements lose to 8 diamond ore (24)");
        check(egg(read(two), ore(10), List.of()).equals("Kai_Ore"), "a vanilla day: an unreviewed challenge (50) beats 10 diamond ore (30)");
        check(egg(read(two, duel), Map.of(), List.of()).equals("Kai_Ore") && egg(read(duel, two), Map.of(), List.of()).equals("Alex"), "a tie at 50: first in the events wins");
        check(egg(read(two), Map.of(), List.of(new Awards.Extra("golden_egg", "Alex", 50, "built a first home"))).equals("Alex"),
                "a tie with construction: the construction reason wins");
        check(egg(read(adv("Kai_Ore", "What Goes Around Comes Around", "task", "minecraft:adventure/what_goes_around_comes_around")), Map.of(),
                List.of(new Awards.Extra("golden_egg", "Alex", 40, "finished their house after 5 days of building"))).equals("Alex"), "a finished 5-day build beats the new task");
    }

    /** F2: every reviewed title is one the newest game has, and no two COOL_ADV titles read alike once normalised. */
    static void titles() {
        Set<String> newest = new HashSet<>(), seen = new HashSet<>();
        for (var a : Fixtures.newest().getAsJsonObject("advancements").entrySet()) newest.add(Lexicon.norm(a.getValue().getAsJsonObject().get("title").getAsString()));
        for (String t : Awards.COOL_ADV.keySet()) {
            check(newest.contains(Lexicon.norm(t)), "COOL_ADV " + t + " is no title in the newest fixture (renamed? replace it)");
            check(seen.add(Lexicon.norm(t)), "two COOL_ADV titles read alike: " + t);
        }
        for (Lexicon.Term term : Lexicon.SHIPPED)
            for (Map<String, Object> c : term.needs())
                if (c.get("advancement") instanceof List<?> l)
                    for (Object t : l) check(newest.contains(Lexicon.norm(String.valueOf(t))), "lexicon " + term.term() + ": " + t + " is no title in the newest fixture");
    }

    /** The ride and pet reasons show an id's underscores as spaces, as the container one does. */
    static void blotter() {
        String why = Awards.pick(Map.of(), new Events(), PLAYERS, List.of(new BlotterFacts.Entry("rode_horse", "Kai_Ore", "Alex", "zombie_nautilus", false),
                new BlotterFacts.Entry("killed_pet", "Steve", "Alex", "skeleton_horse", false))).getAsJsonObject("headless_chicken").toString();
        check(why.contains("took Alex's zombie nautilus for a ride") && why.contains("killed Alex's skeleton horse") && !why.contains("_horse") && !why.contains("_nautilus"),
                "ride and pet reasons: " + why);
    }

    static String adv(String p, String title, String frame, String id) {
        return "{\"t\":100,\"k\":\"adv\",\"p\":\"" + p + "\",\"title\":\"" + title + "\",\"frame\":\"" + frame + "\",\"id\":\"" + id + "\"}";
    }

    /** Alex mined this much diamond ore today. */
    static Map<String, Stats.Row> ore(long n) {
        Stats.Row r = new Stats.Row();
        r.nums.put("mined_diamond_ore", n);
        return Map.of("Alex", r);
    }

    static String egg(Events ev, Map<String, Stats.Row> today, List<Awards.Extra> extra) {
        return Awards.pick(today, ev, PLAYERS, List.of(), extra, Map.of()).getAsJsonObject("golden_egg").get("winner").getAsString();
    }

    /** The game's English for a death key: the victim is Kai_Ore, the attacker the given mob. */
    static String english(String template, String mob) {
        return template.replace("%1$s", "Kai_Ore").replace("%2$s", mob).replace("%3$s", "[Sword]");
    }

    static String death(String msg, String dk, String killer) {
        String p = msg.split(" ", 2)[0];
        return "{\"t\":100,\"k\":\"death\",\"p\":\"" + p + "\",\"msg\":\"" + msg + "\",\"killer\":\"" + killer + "\",\"dk\":\"" + dk + "\",\"v\":2}";
    }

    static Path write(String... lines) throws Exception {
        Path d = Files.createTempDirectory("mh-awards");
        Files.createDirectories(d.resolve("events"));
        Files.writeString(d.resolve("events").resolve(DAY + ".jsonl"), String.join("\n", lines) + "\n");
        return d;
    }

    static Events read(String... lines) throws Exception {
        return Events.read(write(lines), DAY, 0, Long.MAX_VALUE, Set.of(), PLAYERS);
    }

    static JsonObject pick(Events ev, Map<String, String> marks) {
        return Awards.pick(Map.of(), ev, PLAYERS, List.of(), List.of(), marks);
    }

    /** The goofy reason one death line gives, or "". */
    static String goofy(String line, Map<String, String> marks) throws Exception {
        JsonObject hc = pick(read(line), marks).getAsJsonObject("headless_chicken");
        if (hc == null) return "";
        for (var r : hc.getAsJsonArray("reasons")) if (r.getAsString().startsWith("died in a goofy way")) return r.getAsString();
        return "";
    }

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
