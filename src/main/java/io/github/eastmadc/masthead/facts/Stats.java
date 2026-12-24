package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.ToLongFunction;

/**
 * Player stats snapshots: Python load_stats(), delta(), leaders(). Each category keeps the file's raw values; the named
 * numbers are worked out from them (derive), and the day's changes are worked out in one place (delta).
 */
public final class Stats {
    private Stats() {}

    /** (key, custom stat id, multiplier). Multiplier 1 keeps the value an integer, as in Python. */
    record Stat(String key, String id, double mul) {}

    static final List<Stat> STATS = List.of(
            new Stat("play_min", "play_time", 1.0 / 1200), new Stat("deaths", "deaths", 1),
            new Stat("mob_kills", "mob_kills", 1), new Stat("player_kills", "player_kills", 1),
            new Stat("jumps", "jump", 1), new Stat("walk_m", "walk_one_cm", 0.01),
            new Stat("sprint_m", "sprint_one_cm", 0.01), new Stat("horse_m", "horse_one_cm", 0.01),
            new Stat("boat_m", "boat_one_cm", 0.01), new Stat("elytra_m", "aviate_one_cm", 0.01),
            new Stat("trades", "traded_with_villager", 1), new Stat("bred", "animals_bred", 1),
            new Stat("fish", "fish_caught", 1), new Stat("cake", "eat_cake_slice", 1),
            new Stat("damage_taken", "damage_taken", 0.1),
            new Stat("nautilus_m", "nautilus_one_cm", 0.01), new Stat("happy_ghast_m", "happy_ghast_one_cm", 0.01),
            new Stat("swim_m", "swim_one_cm", 0.01), new Stat("minecart_m", "minecart_one_cm", 0.01),
            new Stat("strider_m", "strider_one_cm", 0.01), new Stat("raids_won", "raid_win", 1),
            new Stat("raids_started", "raid_trigger", 1), new Stat("enchanted", "enchant_item", 1),
            new Stat("bells_rung", "bell_ring", 1),
            new Stat("discs_played", "play_record", 1), new Stat("villager_talks", "talked_to_villager", 1));
    static final List<String> ORES = List.of("diamond_ore", "deepslate_diamond_ore", "ancient_debris", "emerald_ore", "deepslate_emerald_ore");
    /** Eggs thrown: the union of the game's #minecraft:eggs item tag over every supported version (ContentGateTest checks it). */
    public static final List<String> EGGS = List.of("egg", "blue_egg", "brown_egg");
    /** The categories read; picked_up and dropped are noise from moving items. broken: tools and armor worn out. */
    static final List<String> MAPS = List.of("killed", "mined", "used", "crafted", "broken", "killed_by", "custom");
    static final List<String> SKIPPED = List.of("picked_up", "dropped");
    private static final List<String> CLOCKS = List.of("play_time", "total_world_time");
    private static final double MIN = 1.0 / 1200;
    private static final Comparator<Map.Entry<String, Long>> BIG = Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey());

    /** How a custom stat is printed: HELD and NEW never are. */
    public enum Unit { HELD, NEW, METRES, TENTHS, COUNT }

    record Rename(String cat, String old, String now, boolean reused) {}

    /** custom-stats.txt (reviewed lines only: a ? line is ignored) and stat-renames.txt. Tests build their own. */
    static final class Lists {
        final Map<String, List<String>> custom = new HashMap<>();   // reviewed id -> the words after it
        final List<Rename> renames = new ArrayList<>();
        final Set<String> named = new HashSet<>();                  // custom ids a named number reads: sources, old spellings, the clocks

        Lists(String customText, String renamesText) {
            for (String l : customText.split("\n")) {
                List<String> w = List.of(l.split("#", 2)[0].trim().split("\\s+"));
                if (!w.get(0).isEmpty() && !w.get(0).startsWith("?")) custom.put(w.get(0), w.subList(1, w.size()));
            }
            for (String l : renamesText.split("\n")) {
                String[] w = l.split("#", 2)[0].trim().split("\\s+");
                if (w.length >= 3) renames.add(new Rename(w[0], w[1], w[2], w.length > 3 && w[3].equals("reused")));
            }
            for (Stat s : STATS) named.addAll(spellings("custom", s.id));
            named.add("total_world_time");
        }

        /** The id and, in line order, its old spellings: every line in its category whose new id is it, except reused ones. */
        List<String> spellings(String cat, String id) {
            List<String> out = new ArrayList<>(List.of(id));
            for (Rename r : renames) if (r.cat.equals(cat) && r.now.equals(id) && !r.reused) out.add(r.old);
            return out;
        }
    }

    static final Lists LISTS = new Lists(resource("/custom-stats.txt"), resource("/stat-renames.txt"));

    /** What the today load found that Masthead does not print (K1's notes; U10's counts). */
    public static final class Seen {
        public final Set<String> stats = new TreeSet<>(), distances = new TreeSet<>(), types = new TreeSet<>();
        /** Player files in the snapshot; files no usercache.json name matched; named files with a root DataVersion and no stats object. */
        public int files, unnamed, layout;
    }

    /** One player's numbers. nums values are Long or Double (Python int or float); maps are item -> count, raw. */
    public static final class Row {
        public final LinkedHashMap<String, Number> nums = new LinkedHashMap<>();
        public final LinkedHashMap<String, LinkedHashMap<String, Long>> maps = new LinkedHashMap<>();
        /** The stats file's UUID (set by {@link #load}); not part of the facts. A name can change, this can't. */
        String uuid;
        int dv;                                             // the file's DataVersion (0 when missing), for the rebase log line
        final Set<String> rebased = new LinkedHashSet<>();  // categories rebased at load (a delta row: its older row's)
        final Set<String> unknown = new TreeSet<>();        // a delta row's named numbers left out by a rebase
        final Set<String> types = new TreeSet<>();          // stat types not read ("minecraft:tamed")
        Lists lists = LISTS;

        long num(String k) {
            Number n = nums.get(k);
            return n == null ? 0 : n.longValue();
        }

        double dbl(String k) {
            Number n = nums.get(k);
            return n == null ? 0 : n.doubleValue();
        }

        Map<String, Long> map(String k) {
            Map<String, Long> m = maps.get(k);
            return m == null ? Map.of() : m;
        }

        /** A delta row as the facts show it: 15 per category, killed_by as killed_by_mob, custom as at most 5 other_stats. */
        JsonObject toJson() {
            JsonObject o = new JsonObject();
            nums.forEach((k, v) -> o.add(k, Py.json(v)));
            maps.forEach((k, m) -> {
                if (k.equals("custom")) {
                    JsonObject x = new JsonObject();
                    for (Map.Entry<String, Long> e : m.entrySet()) {
                        Unit u = unit(e.getKey(), lists);
                        long v = Py.round(e.getValue() / (u == Unit.METRES ? 100.0 : u == Unit.TENTHS ? 10.0 : 1.0));
                        if (v != 0 && x.size() < 5) x.addProperty(key(e.getKey(), u), v);
                    }
                    if (!x.isEmpty()) o.add("other_stats", x);
                    return;
                }
                List<Map.Entry<String, Long>> top = new ArrayList<>(new ArrayList<>(m.entrySet()).subList(0, Math.min(15, m.size())));
                top.sort(BIG);   // the kept keys in largest-change order
                LinkedHashMap<String, Long> t = new LinkedHashMap<>();
                top.forEach(e -> t.put(e.getKey(), e.getValue()));
                o.add(k.equals("killed_by") ? "killed_by_mob" : k, mapJson(t));
            });
            return o;
        }
    }

    static JsonObject mapJson(Map<String, ? extends Number> m) {
        JsonObject o = new JsonObject();
        m.forEach((k, v) -> o.add(k, Py.json(v)));
        return o;
    }

    /** How a custom stat is printed, from custom-stats.txt and the name rule. */
    public static Unit unit(String id) {
        return unit(id, LISTS);
    }

    static Unit unit(String id, Lists l) {
        if (("_" + id + "_").matches(".*_(sleep|sleeping|bed|beds)_.*")) return Unit.HELD;   // the paper never says who sleeps
        List<String> w = l.custom.get(id);
        if (w == null) return id.endsWith("_one_cm") ? Unit.METRES : Unit.NEW;   // a new distance tracks from day one
        if (w.contains("hold")) return Unit.HELD;
        String u = w.stream().filter(x -> x.equals("DISTANCE") || x.equals("DIVIDE_BY_TEN") || x.equals("TIME") || x.equals("DEFAULT")).findFirst().orElse(nameRule(id));
        return switch (u) {
            case "TIME" -> Unit.HELD;
            case "DISTANCE" -> Unit.METRES;
            case "DIVIDE_BY_TEN" -> Unit.TENTHS;
            default -> Unit.COUNT;
        };
    }

    /** The game's unit by the id's name: all 78 custom stats in 26.4 follow it. */
    public static String nameRule(String id) {
        return id.endsWith("_one_cm") ? "DISTANCE" : id.startsWith("damage_") ? "DIVIDE_BY_TEN" : ("_" + id + "_").contains("_time_") ? "TIME" : "DEFAULT";
    }

    /** The facts key of a printed custom stat: fly_one_cm -> fly_m, glide_cm -> glide_cm_m. */
    static String key(String id, Unit u) {
        return u == Unit.METRES ? id.replaceFirst("_one_cm$", "") + "_m" : id;
    }

    /** Python load_stats(dir). Players come in directory order (same as Python's glob), which decides ties. */
    public static LinkedHashMap<String, Row> load(Path dir) {
        return load(dir, null);
    }

    /** Today's snapshot; seen (null: none) gets what this load found that Masthead does not print. */
    public static LinkedHashMap<String, Row> load(Path dir, Seen seen) {
        return load(dir, Map.of(), LISTS, s -> { }, seen);
    }

    /**
     * An older snapshot, read for today's rows: a stats file whose UUID is in today goes under the name it has today, so a
     * player who changed name, or whose name fell out of the name cache, is compared with their own old numbers and a
     * lifetime total never reads as one day's. A UUID that is not in today keeps the name it had then (the match by name).
     * Each row filed under a name in today then has its known renames moved and its changed categories rebased (U1).
     * A full copy left players out (StatsSnapshot.MAX_FILES): whoever of today is missing there and is not new since gets
     * today's own numbers, so someone back after a long time is not new and has no lifetime total as one day's.
     * firstPlayed: when a player (UUID) first joined, 0 when not known. Asked only for those missing in a full copy.
     */
    static LinkedHashMap<String, Row> load(Path dir, Map<String, Row> today, Consumer<String> log, ToLongFunction<String> firstPlayed) {
        Seen copy = new Seen();
        LinkedHashMap<String, Row> out = load(dir, today, LISTS, log, copy);
        if (copy.files < io.github.eastmadc.masthead.collect.StatsSnapshot.MAX_FILES) return out;
        long made = dir.toFile().lastModified();
        today.forEach((n, r) -> {
            if (out.containsKey(n)) return;
            long first = firstPlayed.applyAsLong(r.uuid);
            // more play time than fits since then: the server lost the player's data, or it came from another kind of server
            if (first <= made || r.dbl("play_min") * 60_000 > System.currentTimeMillis() - first) out.put(n, r);
        });
        return out;
    }

    static LinkedHashMap<String, Row> load(Path dir, Map<String, Row> today, Consumer<String> log) {
        return load(dir, today, log, id -> 0);
    }

    static LinkedHashMap<String, Row> load(Path dir, Map<String, Row> today, Lists lists, Consumer<String> log, Seen seen) {
        Map<String, String> nameToday = new HashMap<>();
        today.forEach((n, r) -> nameToday.put(r.uuid, n));
        Set<String> byUuid = new HashSet<>();
        Map<String, String> names = new HashMap<>();
        JsonElement cache = Py.parse(orEmpty(Py.readCapped(dir.resolve("usercache.json"), 4 << 20)));
        if (cache != null && cache.isJsonArray()) {
            for (JsonElement e : cache.getAsJsonArray()) {
                if (!e.isJsonObject()) continue;
                String uuid = str(e.getAsJsonObject().get("uuid")), name = str(e.getAsJsonObject().get("name"));
                if (uuid != null && Py.isName(name)) names.put(uuid, name);
            }
        }
        LinkedHashMap<String, Row> out = new LinkedHashMap<>();
        if (!Files.isDirectory(dir)) return out;
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(dir)) {
            for (Path f : ds) {
                String fn = f.getFileName().toString();
                if (fn.startsWith(".") || !fn.matches(".*-.*-.*-.*-.*\\.json")) continue;
                if (seen != null) seen.files++;
                String id = fn.substring(0, fn.length() - 5), name = nameToday.getOrDefault(id, names.get(id));
                if (name == null) {
                    if (seen != null) seen.unnamed++;
                    continue;
                }
                if (!nameToday.containsKey(id) && byUuid.contains(name)) continue;   // the UUID match wins over another file's old name
                JsonElement root = Py.parse(orEmpty(Py.readCapped(f, 8 << 20)));
                if (root == null || !root.isJsonObject()) continue;
                Row r = row(root.getAsJsonObject(), lists);
                if (seen != null) {
                    if (root.getAsJsonObject().has("DataVersion") && !(root.getAsJsonObject().get("stats") instanceof JsonObject)) seen.layout++;
                    seen.types.addAll(r.types);
                    for (String c : r.map("custom").keySet()) {
                        if (lists.named.contains(c) || lists.custom.containsKey(c)) continue;   // a named number reads it, or a person reviewed it
                        // unreviewed: a distance prints, anything else is held (a sleep word too) and named
                        (unit(c, lists) == Unit.METRES ? seen.distances : seen.stats).add("minecraft:" + c);
                    }
                }
                r.uuid = id;
                if (nameToday.containsKey(id)) byUuid.add(name);
                out.put(name, r);
            }
        } catch (IOException e) {
            // unreadable folder: treat as no stats
        }
        Map<String, Integer> rebased = new LinkedHashMap<>();
        int moved = 0;
        for (Map.Entry<String, Row> e : out.entrySet()) {
            Row o = e.getValue(), t = today.get(e.getKey());
            if (t != null) {
                if (move(o, t, lists)) moved++;
                for (String c : rebase(o, t, lists)) rebased.merge("rebased " + c + " " + o.dv + "→" + t.dv, 1, Integer::sum);
            }
            derive(o);
        }
        rebased.forEach((k, n) -> log.accept(k + ": " + n + " players"));
        if (moved > 0) log.accept("moved known renames: " + moved + " players");
        return out;
    }

    /** One stats file (offline /stats), or null when it is not a JSON object. */
    public static Row read(Path f) {
        return read(f, LISTS);
    }

    static Row read(Path f, Lists lists) {
        JsonElement root = Py.parse(orEmpty(Py.readCapped(f, 8 << 20)));
        if (root == null || !root.isJsonObject()) return null;
        Row r = row(root.getAsJsonObject(), lists);
        derive(r);
        return r;
    }

    private static Row row(JsonObject root, Lists lists) {
        Row r = new Row();
        r.lists = lists;
        if (Py.isNumber(root.get("DataVersion"))) r.dv = root.get("DataVersion").getAsInt();
        JsonObject s = root.get("stats") instanceof JsonObject o ? o : new JsonObject();
        for (String m : MAPS) {
            LinkedHashMap<String, Long> short_ = new LinkedHashMap<>();
            category(s, m).forEach((k, v) -> short_.put(k.substring(k.lastIndexOf(':') + 1), v));
            r.maps.put(m, short_);
        }
        for (String c : s.keySet())
            if (!MAPS.contains(c.substring(c.indexOf(':') + 1)) && !SKIPPED.contains(c.substring(c.indexOf(':') + 1))) r.types.add(c);
        return r;
    }

    /** The named numbers, from the maps: each reads its source id, else its first old spelling the file holds, else 0. */
    static void derive(Row r) {
        r.nums.clear();
        for (Stat st : STATS) {
            Long v = st.key.equals("play_min") ? clock(r) : src(r, "custom", st.id, List.of());
            long n = v == null ? 0 : v;
            r.nums.put(st.key, st.mul == 1 ? (Number) n : (Number) (n * st.mul));
        }
        long mined = 0;
        for (long v : r.map("mined").values()) mined += v;
        r.nums.put("blocks_mined", mined);
        long eggs = 0;
        for (String e : EGGS) {   // an old spelling that is itself an egg is that egg's own count, never read twice
            Long v = src(r, "used", e, EGGS);
            if (v != null) eggs += v;
        }
        r.nums.put("eggs", eggs);
        for (String o : ORES) {
            Long v = src(r, "mined", o, List.of());
            r.nums.put("mined_" + o, v == null ? 0L : v);
        }
    }

    /** The source id's value, else its first old spelling the row holds (not one in except), else null. */
    private static Long src(Row r, String cat, String id, List<String> except) {
        Map<String, Long> m = r.map(cat);
        for (String s : r.lists.spellings(cat, id)) if ((s.equals(id) || !except.contains(s)) && m.containsKey(s)) return m.get(s);
        return null;
    }

    /** Lifetime play time in ticks: play_time, else total_world_time. */
    private static Long clock(Row r) {
        Long p = src(r, "custom", "play_time", List.of());
        return p != null ? p : src(r, "custom", "total_world_time", List.of());
    }

    /**
     * U1 step 1: a key the older row has and today's lacks moves to its listed new id when today has that id and the older
     * row (after the moves so far) does not. Old ids in the order of their first line; of several targets, the last one
     * today holds. A move that would collide is not made. Returns whether anything moved.
     */
    static boolean move(Row o, Row t, Lists l) {
        boolean moved = false;
        for (Rename x : l.renames) {   // a later line for an old id already handled is a no-op
            Map<String, Long> om = o.maps.get(x.cat), tm = t.map(x.cat);
            if (om == null || !om.containsKey(x.old) || tm.containsKey(x.old)) continue;
            String y = null;
            for (Rename z : l.renames) if (z.cat.equals(x.cat) && z.old.equals(x.old) && tm.containsKey(z.now)) y = z.now;
            if (y == null || om.containsKey(y)) continue;
            om.put(y, om.remove(x.old));
            moved = true;
        }
        return moved;
    }

    /**
     * U1 steps 2 and 3: a category where an older key is missing today, or a value went down, takes today's values (custom
     * keeps the older clocks). In custom only keys that print or that a named number reads count. Returns the rebased categories.
     */
    static List<String> rebase(Row o, Row t, Lists l) {
        List<String> out = new ArrayList<>();
        for (Map.Entry<String, LinkedHashMap<String, Long>> c : o.maps.entrySet()) {
            String cat = c.getKey();
            Map<String, Long> tm = t.map(cat);
            boolean off = false;
            for (Map.Entry<String, Long> e : c.getValue().entrySet()) {
                if (cat.equals("custom") && !l.named.contains(e.getKey()) && List.of(Unit.HELD, Unit.NEW).contains(unit(e.getKey(), l))) continue;
                Long now = tm.get(e.getKey());
                off |= now == null || now < e.getValue();
            }
            if (!off) continue;
            LinkedHashMap<String, Long> m = new LinkedHashMap<>(tm);
            if (cat.equals("custom")) for (String k : CLOCKS) { if (c.getValue().containsKey(k)) m.put(k, c.getValue().get(k)); else m.remove(k); }
            c.setValue(m);
            o.rebased.add(cat);
            out.add(cat);
        }
        return out;
    }

    /** The category a named number comes from. */
    private static String source(String key) {
        return key.equals("eggs") ? "used" : key.equals("blocks_mined") || key.startsWith("mined_") ? "mined" : "custom";
    }

    /**
     * Python delta(now, before): per-player change, only players with at least one minute played. Maps keep changes above 0,
     * ordered for Row.toJson's cut: up to 5 of the player's own firsts, then the largest changes, up to 15, then the rest.
     * custom keeps the printable ids no named number reads, in the order other_stats is written. dropUsed: `used` keys left
     * out before anything is ranked, so a key that never prints never takes a first's place or one of the 15.
     */
    static LinkedHashMap<String, Row> delta(Map<String, Row> now, Map<String, Row> before, Predicate<String> dropUsed) {
        LinkedHashMap<String, Row> res = new LinkedHashMap<>();
        for (Map.Entry<String, Row> pe : now.entrySet()) {
            Row r = pe.getValue(), b = before.get(pe.getKey()), d = new Row();
            d.lists = r.lists;
            if (b != null) d.rebased.addAll(b.rebased);
            for (Map.Entry<String, Number> e : r.nums.entrySet()) {
                String k = e.getKey();
                if (!k.equals("play_min") && d.rebased.contains(source(k))) {
                    d.unknown.add(k);
                    continue;
                }
                Number v = e.getValue(), bv = b == null ? null : b.nums.get(k);
                if (bv == null) bv = 0L;
                if (v instanceof Long lv && bv instanceof Long lb) d.nums.put(k, lv - lb);
                else d.nums.put(k, Py.round1(v.doubleValue() - bv.doubleValue()));
            }
            // one clock for both rows: play_time when both have it, else total_world_time when both have it, else play_time (0 when missing)
            Row z = b == null ? new Row() : b;
            Long pn = src(r, "custom", "play_time", List.of()), pb = src(z, "custom", "play_time", List.of());
            Long tn = src(r, "custom", "total_world_time", List.of()), tb = src(z, "custom", "total_world_time", List.of());
            boolean wt = (pn == null || pb == null) && tn != null && tb != null;
            long cn = wt ? tn : pn == null ? 0 : pn, cb = wt ? tb : pb == null ? 0 : pb;
            d.nums.put("play_min", Py.round1(cn * MIN - cb * MIN));
            for (Map.Entry<String, LinkedHashMap<String, Long>> e : r.maps.entrySet()) {
                String cat = e.getKey();
                Map<String, Long> bm = b == null ? Map.of() : b.map(cat);
                List<Map.Entry<String, Long>> ch = new ArrayList<>();
                e.getValue().forEach((k, v) -> { if (v - bm.getOrDefault(k, 0L) > 0) ch.add(Map.entry(k, v - bm.getOrDefault(k, 0L))); });
                if (cat.equals("killed_by")) ch.removeIf(x -> x.getKey().equals("player"));   // PvP is told only through death lines and the Blotter
                if (cat.equals("used")) ch.removeIf(x -> dropUsed.test(x.getKey()));
                LinkedHashMap<String, Long> m = new LinkedHashMap<>();
                if (cat.equals("custom")) {
                    if (b != null) other(ch, e.getValue(), r.lists).forEach(x -> m.put(x.getKey(), x.getValue()));   // a newcomer's shares would all be 1.0
                } else {
                    ch.sort(BIG);
                    List<Map.Entry<String, Long>> kept = new ArrayList<>(ch.stream()
                            .filter(x -> !bm.containsKey(x.getKey()) && !(cat.equals("killed") && x.getKey().equals("player"))).limit(5).toList());
                    for (Map.Entry<String, Long> x : ch) if (kept.size() < 15 && !kept.contains(x)) kept.add(x);
                    kept.sort(BIG);
                    kept.forEach(x -> m.put(x.getKey(), x.getValue()));
                    ch.forEach(x -> m.putIfAbsent(x.getKey(), x.getValue()));
                }
                d.maps.put(cat, m);
            }
            if (d.dbl("play_min") >= 1) res.put(pe.getKey(), d);
        }
        return res;
    }

    /** custom changes that print and no named number reads, ranked by the share of the lifetime done today, then change, then key. */
    private static List<Map.Entry<String, Long>> other(List<Map.Entry<String, Long>> ch, Map<String, Long> life, Lists l) {
        List<Map.Entry<String, Long>> out = new ArrayList<>();
        for (Map.Entry<String, Long> x : ch) if (!l.named.contains(x.getKey()) && !List.of(Unit.HELD, Unit.NEW).contains(unit(x.getKey(), l))) out.add(x);
        Map<String, Double> share = new HashMap<>(), shown = new HashMap<>();
        for (Map.Entry<String, Long> x : out) {
            long c = x.getValue(), lt = life.get(x.getKey());
            share.put(x.getKey(), lt < c ? 1.0 : (double) c / lt);   // a lifetime below the change (only damage_dealt's totem case) counts as 1.0
            Unit u = unit(x.getKey(), l);
            shown.put(x.getKey(), c / (u == Unit.METRES ? 100.0 : u == Unit.TENTHS ? 10.0 : 1.0));
        }
        out.sort(Comparator.<Map.Entry<String, Long>>comparingDouble(x -> -share.get(x.getKey())).thenComparingDouble(x -> -shown.get(x.getKey()))
                .thenComparing(x -> key(x.getKey(), unit(x.getKey(), l))));
        return out;
    }

    /** Python leaders(rows): top 3 per numeric stat, rounded. A key any row left out (a rebase) has no board that day. */
    static JsonObject leaders(Map<String, Row> rows) {
        Set<String> keys = new TreeSet<>();
        rows.values().forEach(r -> keys.addAll(r.nums.keySet()));
        rows.values().forEach(r -> keys.removeAll(r.unknown));
        JsonObject out = new JsonObject();
        for (String k : keys) {
            List<Map.Entry<String, Number>> top = new ArrayList<>();
            rows.forEach((n, r) -> {
                Number v = r.nums.get(k);
                if (v != null && v.doubleValue() > 0) top.add(Map.entry(n, v));
            });
            if (top.isEmpty()) continue;
            top.sort((x, y) -> Double.compare(y.getValue().doubleValue(), x.getValue().doubleValue()));
            JsonArray a = new JsonArray();
            for (Map.Entry<String, Number> t : top.subList(0, Math.min(3, top.size()))) {
                JsonArray pair = new JsonArray();
                pair.add(t.getKey());
                pair.add(Py.round(t.getValue()));
                a.add(pair);
            }
            out.add(k, a);
        }
        return out;
    }

    /** A row's numbers rounded to whole numbers (season_totals, owner season). */
    static JsonObject rounded(Row r) {
        JsonObject o = new JsonObject();
        r.nums.forEach((k, v) -> o.addProperty(k, Py.round(v)));
        return o;
    }

    static JsonObject rows(Map<String, Row> rows) {
        JsonObject o = new JsonObject();
        rows.forEach((n, r) -> o.add(n, r.toJson()));
        return o;
    }

    /** Integer entries of minecraft:CAT, full keys. */
    private static LinkedHashMap<String, Long> category(JsonObject s, String cat) {
        LinkedHashMap<String, Long> out = new LinkedHashMap<>();
        JsonElement c = s.get("minecraft:" + cat);
        if (c == null || !c.isJsonObject()) return out;
        for (Map.Entry<String, JsonElement> e : c.getAsJsonObject().entrySet()) {
            if (Py.isNumber(e.getValue()) && Py.number(e.getValue().getAsJsonPrimitive()) instanceof Long l) out.put(e.getKey(), l);
        }
        return out;
    }

    /** A text file from the jar. */
    public static String resource(String name) {
        try (InputStream in = Stats.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new UncheckedIOException(e); }
    }

    private static String str(JsonElement e) {
        return e != null && e.isJsonPrimitive() && e.getAsJsonPrimitive().isString() ? e.getAsString() : null;
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
