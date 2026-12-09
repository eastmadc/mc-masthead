package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.content.Fixtures;
import io.github.eastmadc.masthead.content.Ids;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/** Stats.unit: how a custom stat prints, from an injected custom-stats.txt (A1); the ids Stats and Awards name (J1). Plain main(); exit 1 on the first failure. */
public final class StatsUnitTest {
    public static void main(String[] args) throws Exception {
        Stats.Lists l = new Stats.Lists(Files.readString(Path.of("src/main/resources/custom-stats.txt"))
                + "\nfrozen_duration TIME # a made-up time stat\n?mystery_stat\nglide_cm DISTANCE # a made-up distance with no _one_cm\n", "");
        check(Stats.unit("damage_absorbed", l) == Stats.Unit.TENTHS, "damage_absorbed: tenths");
        check(Stats.unit("sleep_in_straw_bed", l) == Stats.Unit.HELD, "sleep_in_straw_bed: held (a sleep word)");
        check(Stats.unit("use_stick", new Stats.Lists("use_stick\n", "")) == Stats.Unit.COUNT, "use_stick: a count");
        check(Stats.unit("frozen_duration", l) == Stats.Unit.HELD, "frozen_duration TIME: held");
        check(Stats.unit("leave_game", l) == Stats.Unit.HELD, "leave_game hold: held");
        check(Stats.unit("mystery_stat", l) == Stats.Unit.NEW, "a ? line: new");
        check(Stats.unit("ride_x_one_cm", l) == Stats.Unit.METRES, "unreviewed ride_x_one_cm: metres");
        check(Stats.unit("foo", l) == Stats.Unit.NEW, "unreviewed foo: new");
        check(Stats.unit("glide_cm", l) == Stats.Unit.METRES && Stats.key("glide_cm", Stats.Unit.METRES).equals("glide_cm_m"), "glide_cm DISTANCE: metres, key glide_cm_m");
        check(Stats.key("fly_one_cm", Stats.Unit.METRES).equals("fly_m"), "fly_one_cm: key fly_m");
        ids();
        System.out.println("StatsUnitTest PASS");
    }

    /** J1(b): the hand sets of game ids here are in some committed fixture. J1(g): the tripwires on the newest. */
    static void ids() {
        List<String> p = new ArrayList<>(Ids.check("entity_type", Awards.SUS_KILLS.keySet(), "Awards.SUS_KILLS"));
        p.addAll(Ids.check("custom_stat", Stats.STATS.stream().map(Stats.Stat::id).toList(), "Stats.STATS"));
        p.addAll(Ids.check("block", Stats.ORES, "Stats.ORES"));
        check(p.isEmpty(), String.join("\n", p));
        JsonObject newest = Fixtures.newest();
        for (JsonElement t : newest.getAsJsonArray("stat_type")) {
            String c = t.getAsString().substring(10);
            check(Stats.MAPS.contains(c) || Stats.SKIPPED.contains(c), "J1(g): the game has a new stat type " + t + ": read it in Stats.MAPS or skip it in Stats.SKIPPED (A2)");
        }
        for (String tag : List.of("diamond_ores", "emerald_ores"))
            for (JsonElement b : newest.getAsJsonObject("block_tags").getAsJsonArray(tag))
                check(Stats.ORES.contains(b.getAsString().substring(10)), "J1(g): #" + tag + " holds " + b + ", which Stats.ORES does not count (G9)");
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
