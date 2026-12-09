package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.collect.DeathText;
import io.github.eastmadc.masthead.edition.Lexicon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Python sniffs(): the two daily awards. Winners are picked here by fixed rules from real data; the writer only writes the blurb.
 * "coolest" becomes golden_egg, "most_sus" becomes headless_chicken.
 */
final class Awards {
    private Awards() {}

    static final Map<String, Integer> COOL_ADV = new LinkedHashMap<>();   // keyed by title, compared by Lexicon.norm
    static final Map<String, Integer> SUS_KILLS = new LinkedHashMap<>();

    static {
        Object[] adv = {"Hero of the Village", 100, "Free the End", 120, "The End?", 70, "Sky's the Limit", 90,
                "Cover Me in Debris", 100, "Hidden in the Depths", 60, "Withering Heights", 110, "Postmortal", 80, "Sniper Duel", 50,
                "Arbalistic", 60, "How Did We Get Here?", 150, "Adventuring Time", 120, "A Complete Catalogue", 90, "Diamonds!", 35,
                "Cover Me with Diamonds", 50, "Into Fire", 30, "A Terrible Fortress", 30, "Return to Sender", 70, "Uneasy Alliance", 80,
                "Monsters Hunted", 90, "Two by Two", 60, "The Next Generation", 130, "Beaconator", 120, "Bring Home the Beacon", 70,
                "Total Beelocation", 40, "Smithing with Style", 60, "Over-Overkill", 70, "Who Needs Rockets?", 50, "What Goes Around Comes Around", 40};
        for (int i = 0; i < adv.length; i += 2) COOL_ADV.put((String) adv[i], (Integer) adv[i + 1]);
        Object[] sus = {"villager", 15, "iron_golem", 20, "cat", 25, "wolf", 25, "parrot", 25, "axolotl", 20, "horse", 15, "allay", 30,
                "fox", 10, "bee", 5, "wandering_trader", 10, "snow_golem", 10, "copper_golem", 10, "happy_ghast", 15};
        // reviewed with no weight (26.4): nautilus (hunted for conduit shells), sulfur_cube, frostbite, parched, camel_husk, zombie_nautilus
        for (int i = 0; i < sus.length; i += 2) SUS_KILLS.put((String) sus[i], (Integer) sus[i + 1]);
    }

    private record Reason(double score, String name, String text) {}

    /** An award reason from elsewhere (construction news): award is golden_egg or headless_chicken. */
    record Extra(String award, String name, double score, String text) {}

    static JsonObject pick(Map<String, Stats.Row> today, Events ev, Set<String> players, List<BlotterFacts.Entry> blotter) {
        return pick(today, ev, players, blotter, List.of(), Map.of());
    }

    /**
     * today = per-player deltas, players = real player names (mobs never win). marks = known-deaths.txt's goofy bases and
     * their labels (empty on a server newer than this Masthead was tested on).
     */
    static JsonObject pick(Map<String, Stats.Row> today, Events ev, Set<String> players, List<BlotterFacts.Entry> blotter, List<Extra> extra,
                           Map<String, String> marks) {
        List<Reason> cool = new ArrayList<>(), sus = new ArrayList<>();
        for (Extra x : extra) {   // a reason names exactly one player: one that names a second is dropped
            if (!players.contains(x.name()) || players.stream().anyMatch(p -> !p.equals(x.name()) && namesIn(x.text(), p))) continue;
            (x.award().equals("golden_egg") ? cool : sus).add(new Reason(x.score(), x.name(), x.text()));
        }
        for (String[] a : ev.advancements) {
            if (players.contains(a[0])) cool.add(new Reason(price(a[1], a[2], a[3]), a[0], "unlocked the achievement [" + a[1] + "]"));
        }
        LinkedHashMap<String, Integer> fights = new LinkedHashMap<>();   // "killer\tvictim" -> times
        for (String[] p : ev.pvp) {
            String victim = p[0], killer = p[1];
            if (players.contains(victim) && players.contains(killer) && !victim.equals(killer)) fights.merge(killer + "\t" + victim, 1, Integer::sum);
        }
        fights.forEach((key, times) -> {   // a pair scores once, however many kills: repeat kills of one player win nothing
            String killer = key.split("\t")[0], victim = key.split("\t")[1], x = times > 1 ? " " + Py.commas(times) + " times" : "";
            cool.add(new Reason(50, killer, "took down " + victim + " in PvP" + x));
            sus.add(new Reason(20, victim, "got taken out by their own friend " + killer + x));
        });
        // a rebase day (U1): a stat reason is skipped for everyone when its number was left out for anyone, friendly kills when killed was rebased
        Set<String> unknown = new java.util.HashSet<>();
        today.values().forEach(r -> unknown.addAll(r.unknown));
        boolean killsOk = today.values().stream().noneMatch(r -> r.rebased.contains("killed"));
        for (Map.Entry<String, Stats.Row> e : today.entrySet()) {
            String n = e.getKey();
            Stats.Row r = e.getValue();
            long dia = r.num("mined_diamond_ore") + r.num("mined_deepslate_diamond_ore");
            if (dia >= 5 && !unknown.contains("mined_diamond_ore") && !unknown.contains("mined_deepslate_diamond_ore")) cool.add(new Reason(dia * 3, n, "mined " + Py.commas(dia) + " diamond ore"));
            long debris = r.num("mined_ancient_debris");
            if (debris >= 1 && !unknown.contains("mined_ancient_debris")) cool.add(new Reason(debris * 8, n, "dug up " + Py.commas(debris) + " ancient debris"));
            if (r.dbl("mob_kills") >= 50 && !unknown.contains("mob_kills")) cool.add(new Reason(r.dbl("mob_kills") / 10, n, "killed " + Py.commas((long) r.dbl("mob_kills")) + " mobs"));
            if (r.dbl("blocks_mined") >= 2000 && !unknown.contains("blocks_mined")) cool.add(new Reason(r.dbl("blocks_mined") / 200, n, "broke " + Py.commas((long) r.dbl("blocks_mined")) + " blocks"));
            if (r.dbl("trades") >= 20 && !unknown.contains("trades")) cool.add(new Reason(r.dbl("trades"), n, "made " + Py.commas((long) r.dbl("trades")) + " villager trades"));
            if (r.dbl("elytra_m") >= 1000 && !unknown.contains("elytra_m")) cool.add(new Reason(r.dbl("elytra_m") / 200, n, "flew " + Py.commas((long) r.dbl("elytra_m")) + " m with an elytra"));
            if (r.dbl("deaths") >= 2 && !unknown.contains("deaths")) sus.add(new Reason(r.dbl("deaths") * 15, n, "died " + Py.commas((long) r.dbl("deaths")) + " times"));
            if (r.dbl("eggs") >= 100 && !unknown.contains("eggs")) sus.add(new Reason(r.dbl("eggs") / 20, n, "threw " + Py.commas((long) r.dbl("eggs")) + " eggs"));
            if (r.dbl("jumps") >= 5000 && !unknown.contains("jumps")) sus.add(new Reason(r.dbl("jumps") / 500, n, "jumped " + Py.commas((long) r.dbl("jumps")) + " times"));
            if (r.dbl("cake") >= 3 && !unknown.contains("cake")) sus.add(new Reason(r.dbl("cake") * 10, n, "ate " + Py.commas((long) r.dbl("cake")) + " slices of cake"));
            if (killsOk) for (Map.Entry<String, Integer> m : SUS_KILLS.entrySet()) {
                long kk = r.map("killed").getOrDefault(m.getKey(), 0L);
                String mob = m.getKey().replace('_', ' ');
                if (kk != 0) sus.add(new Reason(kk * m.getValue(), n, "killed " + Py.commas(kk) + " " + (kk > 1 ? io.github.eastmadc.masthead.edition.StylePrompt.plural(mob) : mob)));
            }
        }
        for (Events.Death d : ev.deaths) {   // goofy only when a marked base names nobody: no .player or .item part, no killer, self or mob
            String who = d.text().split(" ", 2)[0];
            if (!players.contains(who) || d.dk() == null || d.blocked()) continue;
            String base = DeathText.base(d.dk()), label = marks.get(base), rest = d.dk().substring(base.length());
            if (label != null && !rest.contains(".player") && !rest.contains(".item"))
                sus.add(new Reason(25, who, "died in a goofy way (" + label + "): \"" + d.text() + "\""));
        }
        for (BlotterFacts.Entry e : blotter) {   // what they did to each other
            String a = e.by, b = e.to, k = e.what, x = e.x;
            long items = e.itemTotal(), n = e.items == null ? e.n : 0;
            switch (k) {
                case "killed_pet" -> sus.add(new Reason(45, a, "killed " + b + "'s " + (x.isEmpty() ? "pet" : x).replace('_', ' ')));
                case "broke_bed" -> sus.add(new Reason(40, a, "broke " + b + "'s bed"));
                case "slept_in_bed" -> { }   // a spawn point, never an award reason ("slept in X's bed" read as innuendo)
                case "broke_container" -> sus.add(new Reason(30, a, "broke " + b + "'s " + (x.isEmpty() ? "chest" : x).replace('_', ' ')));
                case "took_from" -> {
                    if (items >= 4) sus.add(new Reason(15 + Math.min(items, 64) / 8.0, a, "took " + Py.commas(items) + " items from " + b + "'s chest"));
                }
                case "left_in" -> {
                    if (items >= 8) cool.add(new Reason(15 + Math.min(items, 64) / 8.0, a, "left " + Py.commas(items) + " items for " + b));
                }
                case "rode_horse" -> sus.add(new Reason(15, a, "took " + b + "'s " + (x.isEmpty() ? "horse" : x).replace('_', ' ') + " for a ride"));
                case "egged" -> {
                    if (n >= 10) sus.add(new Reason(10 + Math.min(n, 100) / 10.0, a, "egged " + b + " " + Py.commas(n) + " times"));
                }
                case "reeled_in" -> {
                    if (n >= 3) sus.add(new Reason(12, a, "reeled " + b + " in with a fishing rod " + Py.commas(n) + " times"));
                }
                default -> { }
            }
        }
        JsonObject out = new JsonObject();
        add(out, "golden_egg", cool);
        add(out, "headless_chicken", sus);
        return out;
    }

    /** F1: a datapack's own advancement 10; a reviewed title its price; another vanilla one by frame; a 1.0.3 line (no id) 10. */
    static int price(String title, String frame, String id) {
        if (id != null && !id.startsWith("minecraft:")) return 10;   // a datapack can copy no vanilla price and cannot flood the Golden Egg
        for (Map.Entry<String, Integer> c : COOL_ADV.entrySet()) if (Lexicon.norm(c.getKey()).equals(Lexicon.norm(title))) return c.getValue();
        if (id == null) return 10;
        return switch (String.valueOf(frame)) { case "challenge" -> 50; case "goal" -> 30; default -> 10; };
    }

    private static boolean namesIn(String text, String name) {
        return java.util.regex.Pattern.compile("(?i)(?<![A-Za-z0-9_])" + java.util.regex.Pattern.quote(name) + "(?![A-Za-z0-9_])").matcher(text).find();
    }

    private static void add(JsonObject out, String label, List<Reason> xs) {
        if (xs.isEmpty()) return;
        xs.sort((p, q) -> p.score < q.score ? 1 : p.score > q.score ? -1 : 0);   // stable, highest first
        String w = xs.get(0).name;
        LinkedHashSet<String> reasons = new LinkedHashSet<>();
        JsonArray runners = new JsonArray();
        for (Reason r : xs) {
            if (r.name.equals(w)) reasons.add(r.text);
            else if (runners.size() < 3) {
                JsonArray pair = new JsonArray();
                pair.add(r.name);
                pair.add(r.text);
                runners.add(pair);
            }
        }
        JsonObject o = new JsonObject();
        o.addProperty("winner", w);
        JsonArray ra = new JsonArray();
        reasons.stream().limit(3).forEach(ra::add);
        o.add("reasons", ra);
        o.add("runners_up", runners);
        out.add(label, o);
    }
}
