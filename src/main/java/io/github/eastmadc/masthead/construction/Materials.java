package io.github.eastmadc.masthead.construction;

import io.github.eastmadc.masthead.collect.Mobs;
import io.github.eastmadc.masthead.facts.Stats;
import io.github.eastmadc.masthead.pipeline.GameNotes;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.block.data.type.Bed;
import org.bukkit.event.entity.CreatureSpawnEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * What every block of this server's Paper version counts as, in arrays by block number, built once on the main thread the
 * first time construction news is switched on. Tags are looked up by name (a tag a newer Paper dropped is treated as
 * empty), and the four golem and wither spawn reasons by name, so a jar built against an older Paper never reads a field
 * that is gone.
 */
final class Materials {
    byte[] cls, grownAs, body, summonHeight, summonBody;
    boolean[] stacking, crafted, bed, twoPart, head, replaceable, ground;
    int[] keyAs;
    int anchorOrd = -1;
    String[] keyByOrdinal;
    String[] entityNames;   // production counts: every entity type's name, by ordinal
    Map<String, Integer> keyInfo;
    Map<String, List<String>> mobAdds = Map.of();   // immutable: the fold reads it on the edition thread

    static Materials build(Logger log) {
        Map<String, Tag<Material>> tags = new LinkedHashMap<>();
        for (String t : KeyRules.TAGS) {
            Tag<Material> tag = Bukkit.getTag(Tag.REGISTRY_BLOCKS, NamespacedKey.minecraft(t), Material.class);
            if (tag != null) tags.put(t, tag);   // a missing tag reads as empty; the anchors catch one that matters, CI checks the names
        }
        Material[] all = Material.values();
        int n = all.length;
        Materials m = new Materials();
        m.cls = new byte[n]; m.grownAs = new byte[n]; m.body = new byte[n];
        m.stacking = new boolean[n]; m.crafted = new boolean[n]; m.bed = new boolean[n]; m.twoPart = new boolean[n]; m.head = new boolean[n];
        m.replaceable = new boolean[n]; m.ground = new boolean[n];
        m.keyAs = new int[n];
        m.keyByOrdinal = new String[n];
        Map<String, Material> blocks = new LinkedHashMap<>();
        int[] beds = {0};   // bed-shaped blocks, for the start line
        for (Material x : all) {
            m.keyAs[x.ordinal()] = x.ordinal();
            if (!x.isLegacy() && x.isBlock()) blocks.put(x.getKey().getKey(), x);   // the rest stay IGNORE
        }
        Map<String, Set<String>> byKey = infos(blocks.keySet(), k -> {
            Set<String> hits = new HashSet<>();
            for (Map.Entry<String, Tag<Material>> e : tags.entrySet()) if (e.getValue().isTagged(blocks.get(k))) hits.add(e.getKey());
            return hits;
        }, k -> {
            boolean bed = blocks.get(k).createBlockData() instanceof Bed;
            if (bed) beds[0]++;
            return bed;
        }, known());
        Map<String, Integer> info = new HashMap<>(), ordOf = new HashMap<>();
        Map<String, Set<String>> groups = Mobs.fromServer();
        m.mobAdds = mobAdds(groups);
        log.info(startLine(groups, m.mobAdds, beds[0]));
        for (Map.Entry<String, Set<String>> b : byKey.entrySet()) {
            String k = b.getKey();
            Set<String> names = b.getValue();
            int o = blocks.get(k).ordinal(), i = KeyRules.info(k, names);
            info.put(k, i);
            ordOf.put(k, o);
            m.keyByOrdinal[o] = k;
            byte c = KeyRules.cls(i);
            m.cls[o] = c;
            if (c == KeyRules.GROWN) m.grownAs[o] = KeyRules.grownAs(k);
            m.stacking[o] = KeyRules.stacking(k);
            m.crafted[o] = c == KeyRules.BUILT && (i & KeyRules.GROUND) == 0;
            m.bed[o] = (i & KeyRules.BED) != 0;
            m.twoPart[o] = KeyRules.twoPart(k, names);
            m.head[o] = KeyRules.head(k);
            m.replaceable[o] = KeyRules.replaceable(k, names);
            m.ground[o] = KeyRules.groundBreak(k, i);
            m.body[o] = KeyRules.body(k);
            if (k.equals("respawn_anchor")) m.anchorOrd = o;
        }
        for (Map.Entry<String, Integer> e : ordOf.entrySet()) {
            Integer to = ordOf.get(KeyRules.keyAs(e.getKey()));
            if (to != null) m.keyAs[e.getValue()] = to;
        }
        m.keyInfo = Map.copyOf(info);
        org.bukkit.entity.EntityType[] types = org.bukkit.entity.EntityType.values();
        m.entityNames = new String[types.length];
        for (org.bukkit.entity.EntityType t : types) m.entityNames[t.ordinal()] = t.name().toLowerCase(java.util.Locale.ROOT);
        int reasons = CreatureSpawnEvent.SpawnReason.values().length;
        m.summonHeight = new byte[reasons];
        m.summonBody = new byte[reasons];
        summon(m, "BUILD_SNOWMAN", 3, 1);
        summon(m, "BUILD_IRONGOLEM", 3, 2);
        summon(m, "BUILD_WITHER", 3, 3);
        summon(m, "BUILD_COPPERGOLEM", 1, 0);   // only on newer Paper
        return m;
    }

    /**
     * G0: one block for each tag KeyRules reads, and what it must count as. A block this server lacks is skipped. straw_bed is
     * not one: its bed comes from its shape, and a failed shape read is already its own note.
     */
    static final String[][] ANCHORS = {{"grass_block", "ground"}, {"stone", "stone"}, {"netherrack", "stone"}, {"crimson_nylium", "ground"},
            {"white_terracotta", "ground"}, {"red_bed", "bed"}, {"oak_door", "door"}, {"oak_stairs", "stairs or slab"}, {"oak_slab", "stairs or slab"},
            {"oak_fence", "fence"}, {"oak_fence_gate", "fence"}, {"rail", "rail"}, {"shulker_box", "never named"}, {"oak_sapling", "ignored"},
            {"crimson_stem", "log"}, {"wheat", "crop"}, {"poppy", "plant"}, {"oak_leaves", "plant"}, {"bush", "plant"}, {"red_shrub", "plant"},
            {"icicle", "ground"}};

    /** "<block> is not <what>" for each anchor this server's tags break, in ANCHORS' order. */
    static List<String> anchorProblems(Map<String, Integer> info) {
        List<String> out = new ArrayList<>();
        for (String[] a : ANCHORS) {
            Integer i = info.get(a[0]);
            if (i != null && !is(i, a[1])) out.add(a[0] + " is not " + a[1]);
        }
        return out;
    }

    private static boolean is(int i, String what) {
        return switch (what) {
            case "ground" -> (i & KeyRules.GROUND) != 0;
            case "stone" -> KeyRules.cls(i) == KeyRules.EARTH;
            case "plant" -> KeyRules.cls(i) == KeyRules.PLANT;
            case "log" -> KeyRules.cls(i) == KeyRules.LOG;
            case "ignored" -> KeyRules.cls(i) == KeyRules.IGNORE;
            case "bed" -> (i & KeyRules.BED) != 0;
            case "door" -> (i & KeyRules.DOOR) != 0;
            case "stairs or slab" -> (i & KeyRules.STAIRSLAB) != 0;
            case "fence" -> (i & KeyRules.FENCE) != 0;
            case "rail" -> (i & KeyRules.RAIL) != 0;
            case "crop" -> (i & KeyRules.CROP) != 0;
            default -> (i & KeyRules.NEVER_NAME) != 0;   // never named
        };
    }

    static final String UNKNOWN = "Blocks Masthead does not know are counted, but breaking them is not reported as damage to a build: ";

    /**
     * The tag names KeyRules reads for one block: its tag hits, plus "beds" for a bed-shaped block (straw_bed is not in #beds),
     * plus GROUND_LINE when its known-blocks line says ground, or when it has no reviewed line and would count as built:
     * its breaks are then never blamed on anyone, while placing it still counts.
     */
    static Set<String> names(String key, Set<String> tagHits, boolean bedShaped, Map<String, String> known) {
        Set<String> n = new HashSet<>(tagHits);
        if (bedShaped) n.add("beds");
        String line = known.get(key);
        int i = KeyRules.info(key, n);
        if (line == null || line.startsWith("?") ? KeyRules.cls(i) == KeyRules.BUILT && (i & KeyRules.GROUND) == 0
                : List.of(line.split("#", 2)[0].trim().split("\\s+")).contains("ground")) n.add(KeyRules.GROUND_LINE);
        return n;
    }

    /** known-blocks.txt from the jar: block id -> its line ("<id> [ground|built] [# reason]"; "?<id>" is not reviewed yet). */
    static Map<String, String> known() {
        Map<String, String> out = new HashMap<>();
        for (String l : Stats.resource("/known-blocks.txt").split("\n"))
            if (!l.isBlank() && !l.startsWith("#")) out.put(l.strip().split("[\\s#]", 2)[0].replaceFirst("^\\?", ""), l.strip());
        return out;
    }

    /**
     * Every block's tag names, in the order given: the one loop the plugin, the fixtures and SiteCards share. One block whose
     * shape read throws counts as not bed-shaped; a LinkageError stops shape reading for the rest of the start.
     */
    static Map<String, Set<String>> infos(Collection<String> blocks, Function<String, Set<String>> tagHits, Predicate<String> bedShape, Map<String, String> known) {
        Map<String, Set<String>> out = new LinkedHashMap<>();
        List<String> unknown = new ArrayList<>();
        boolean shapes = true;
        for (String k : blocks) {
            boolean bed = false;
            if (shapes) {
                try { bed = bedShape.test(k); }
                catch (RuntimeException e) { GameNotes.broken("bed counting", e); }
                catch (LinkageError e) { shapes = false; GameNotes.broken("bed counting", e); }
            }
            Set<String> n = names(k, tagHits.apply(k), bed, known);
            out.put(k, n);
            String line = known.get(k);
            if ((line == null || line.startsWith("?")) && n.contains(KeyRules.GROUND_LINE)) unknown.add(k);
        }
        GameNotes.list(UNKNOWN, unknown, ".");
        return out;
    }

    /** D3: the mob-farm kinds that learn mobs, each with the entity tag it reads, in the start line's order. */
    static final String[][] LEARNED = {{"zombie_farm", "zombies"}, {"skeleton_farm", "skeletons"}, {"raid_farm", "raiders"}};

    /**
     * Kind -> the monsters this server's tag adds to its seeds, sorted, leaving out any mob a seed already claims (witch stays
     * with witch_farm, zombified_piglin with gold_farm). Mobs.NONE gives none.
     */
    static Map<String, List<String>> mobAdds(Map<String, Set<String>> groups) {
        Set<String> seeds = new HashSet<>();
        KindDesk.MOB_KIND.values().forEach(seeds::addAll);
        Map<String, List<String>> out = new HashMap<>();
        for (String[] l : LEARNED) {
            List<String> add = groups.entrySet().stream().filter(e -> e.getValue().contains("monster") && e.getValue().contains(l[1]) && !seeds.contains(e.getKey()))
                    .map(Map.Entry::getKey).sorted().toList();
            if (!add.isEmpty()) out.put(l[0], add);
        }
        return Map.copyOf(out);
    }

    /** The one start line: counts only (KindDeskTest pins which mobs are added). ConstructionTest writes it per fixture for the boots. */
    static String startLine(Map<String, Set<String>> groups, Map<String, List<String>> adds, int bedShaped) {
        List<String> a = new ArrayList<>();
        for (String[] l : LEARNED) a.add(l[0] + " " + adds.getOrDefault(l[0], List.of()).size());
        return "construction: " + groups.size() + " mobs, " + groups.values().stream().filter(g -> g.contains("monster")).count() + " monsters; mob farm adds: "
                + String.join(", ", a) + "; " + bedShaped + " bed-shaped blocks";
    }

    private static void summon(Materials m, String reason, int height, int body) {
        try {
            int r = CreatureSpawnEvent.SpawnReason.valueOf(reason).ordinal();
            m.summonHeight[r] = (byte) height;
            m.summonBody[r] = (byte) body;
        } catch (IllegalArgumentException missing) { /* not in this Paper version */ }
    }
}
