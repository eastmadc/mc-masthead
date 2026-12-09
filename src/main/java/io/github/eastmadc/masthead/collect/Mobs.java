package io.github.eastmadc.masthead.collect;

import io.github.eastmadc.masthead.pipeline.GameNotes;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.Tag;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.function.Supplier;

/**
 * What each mob is, from the server's own API types and entity tags: a mob, a monster, and whether the game's #zombies,
 * #skeletons and #raiders tags hold it. The content fixtures store the same answer (Capture), so tests see what a server sees.
 */
public final class Mobs {
    private Mobs() {}

    /** No groups: the mob-farm lines and the fold then use the seeds alone. */
    public static final Map<String, Set<String>> NONE = Map.of();

    /** The entity tags read, by name. */
    public static final List<String> TAGS = List.of("zombies", "skeletons", "raiders");

    /**
     * This server's groups, read once per start. Tags are looked up by name, never through Tag's entity tag fields: a field
     * a newer Paper dropped would fail to link, while a missing tag by name is null and reads as empty.
     */
    public static Map<String, Set<String>> fromServer() {
        return fromServer(types(EntityType.values()), name -> ids(Bukkit.getTag(Tag.REGISTRY_ENTITY_TYPES, NamespacedKey.minecraft(name), EntityType.class)));
    }

    static Map<String, Set<String>> fromServer(Map<String, Supplier<Class<?>>> types, Function<String, Set<String>> tag) {
        try { return read(types, tag); }
        catch (RuntimeException | LinkageError e) {
            GameNotes.broken("recognising new mob farms", e);
            return NONE;
        }
    }

    /** A tag's mob ids, bare like types' ("zombie"); a tag this server lacks (null) is empty. */
    public static Set<String> ids(Tag<EntityType> tag) {
        Set<String> out = new TreeSet<>();
        if (tag != null) for (EntityType t : tag.getValues()) out.add(t.getKey().getKey());
        return out;
    }

    /** Entity id ("zombie") to its API class, read later. UNKNOWN has no class, and on paper-26.4 its getKey() throws. */
    public static Map<String, Supplier<Class<?>>> types(EntityType[] all) {
        Map<String, Supplier<Class<?>>> m = new TreeMap<>();
        for (EntityType t : all) if (t.getEntityClass() != null) m.put(t.getKey().getKey(), t::getEntityClass);
        return m;
    }

    /** Mob id to its groups, sorted. No per-entry catch: a class that cannot load stops the whole read. */
    public static Map<String, Set<String>> read(Map<String, Supplier<Class<?>>> types, Function<String, Set<String>> tag) {
        Map<String, Set<String>> m = new TreeMap<>();
        for (Map.Entry<String, Supplier<Class<?>>> e : types.entrySet()) {
            Class<?> c = e.getValue().get();
            if (!Mob.class.isAssignableFrom(c)) continue;
            Set<String> g = new TreeSet<>();
            if (Enemy.class.isAssignableFrom(c)) g.add("monster");
            for (String t : TAGS) if (tag.apply(t).contains(e.getKey())) g.add(t);
            m.put(e.getKey(), g);
        }
        return m;
    }
}
