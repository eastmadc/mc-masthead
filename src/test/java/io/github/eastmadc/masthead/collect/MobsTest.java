package io.github.eastmadc.masthead.collect;

import io.github.eastmadc.masthead.content.Fixtures;
import io.github.eastmadc.masthead.pipeline.GameNotes;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Mob;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** Mob groups from API types and entity tags (DESIGN D0). Plain main(); throws on the first failure. */
public final class MobsTest {
    interface FakeYeti extends Mob, Enemy {}
    interface FakeCow extends Mob {}

    public static void main(String[] args) throws IOException {
        Map<String, Supplier<Class<?>>> types = Map.of("rime_walker", () -> FakeYeti.class, "cow", () -> FakeCow.class, "arrow", () -> Entity.class);
        Map<String, Set<String>> g = Mobs.read(types, t -> t.equals("zombies") ? Set.of("rime_walker") : Set.of());
        check(g.get("rime_walker").equals(Set.of("monster", "zombies")), "Mob + Enemy in #zombies: " + g);
        check(g.get("cow").isEmpty() && !g.containsKey("arrow"), "a Mob alone is no monster; a non-mob is left out: " + g);

        Map<String, Supplier<Class<?>>> broken = Map.of("yeti", () -> { throw new NoClassDefFoundError("Yeti"); });
        try {
            Mobs.read(broken, t -> Set.of());
            throw new AssertionError("a class that cannot load must stop the read");
        } catch (NoClassDefFoundError expected) { /* what stops Capture */ }
        // on a server the same throw is one note, and the mob-farm kinds fall back to their seeds
        GameNotes.clear();
        check(Mobs.fromServer(broken, t -> Set.of()) == Mobs.NONE, "a class that cannot load: Mobs.NONE");
        String st = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(st.contains("does not work on this server version: recognising new mob farms."), "status names the part as a version break: " + st);

        // a tag this server lacks (by name: null) is empty, and costs no group and no note
        GameNotes.clear();
        check(Mobs.ids(null).isEmpty(), "a missing tag has no mobs");
        Map<String, Set<String>> none = Mobs.fromServer(Map.of("rime_walker", () -> FakeYeti.class), t -> Mobs.ids(null));
        st = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(none.equals(Map.of("rime_walker", Set.of("monster"))) && st.equals("Game content: nothing held back."), "missing tags: monster only, no note: " + none + " / " + st);

        // tags by name only: a Tag.ENTITY_TYPES_* field Paper drops would fail to link on an older api-version jar
        try (Stream<Path> src = Files.walk(Path.of("src/main"))) {
            for (Path f : (Iterable<Path>) src.filter(Files::isRegularFile)::iterator)
                check(!new String(Files.readAllBytes(f), StandardCharsets.ISO_8859_1).contains("Tag.ENTITY_TYPES_"), "no Tag.ENTITY_TYPES_ field in " + f);
        }

        Set<String> newest = new HashSet<>();
        Fixtures.newest().getAsJsonArray("entity_type").forEach(e -> newest.add(e.getAsString().substring("minecraft:".length())));
        Set<String> ids = Mobs.types(EntityType.values()).keySet();
        check(!ids.isEmpty() && newest.containsAll(ids), "types skips UNKNOWN and every id is a real entity: " + ids);
        System.out.println("MobsTest PASS");
    }

    static void check(boolean ok, String what) {
        if (!ok) throw new AssertionError(what);
    }
}
