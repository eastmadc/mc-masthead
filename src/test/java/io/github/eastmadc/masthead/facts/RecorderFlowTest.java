package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.eastmadc.masthead.collect.Recorder;
import io.github.eastmadc.masthead.pipeline.GameNotes;
import io.papermc.paper.advancement.AdvancementDisplay;
import net.kyori.adventure.text.Component;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.advancement.Advancement;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerAdvancementDoneEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * E1: a death from the lethal hit to the award. The Recorder is made without its constructor (RecorderLockTest's way);
 * the server objects are interface proxies, the events are real. Its lines go through Events.read and Awards.pick.
 */
public final class RecorderFlowTest {
    static final UUID KAI = UUID.randomUUID();
    static final DamageSource SRC = fake(DamageSource.class, Map.of());
    static final Map<String, String> DROWN = Map.of("death.attack.drown", "drowned"), TNT = Map.of("death.attack.explosion", "blew up");
    static Recorder r;
    static double health;                  // the victim's health; a mob drops its target once it is 0, as Paper does
    static int scans;
    static List<Mob> mobs = List.of();
    static boolean readBreaks;
    static Player killer;
    static int checks;
    static final List<String> LOG = new ArrayList<>();
    static final Logger GAME_NOTES_LOG = Logger.getLogger(GameNotes.class.getName());   // held, so GameNotes logs to this one

    public static void main(String[] args) throws Exception {
        GAME_NOTES_LOG.addHandler(new Handler() {
            @Override public void publish(LogRecord x) { LOG.add(x.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        EventHandler h = Recorder.class.getMethod("onDamage", EntityDamageEvent.class).getAnnotation(EventHandler.class);
        check(h != null && h.priority() == EventPriority.MONITOR && h.ignoreCancelled(), "the damage handler is MONITOR, ignoreCancelled: " + h);
        Player kai = player("Kai_Ore", KAI);
        Component drown = Component.translatable("death.attack.drown", "Kai_Ore drowned", Component.text("Kai_Ore"));

        fresh();
        die(kai, 1000, drown);
        JsonObject line = deathLine();
        check(line.get("dk").getAsString().equals("death.attack.drown") && !line.has("hunted") && !line.has("self"), "a plain drown: " + line);
        check(goofy(DROWN).equals("died in a goofy way (drowned): \"Kai_Ore drowned\""), "positive control: the drown is goofy");

        fresh();
        mobs = List.of(mob(KAI));
        die(kai, 1000, drown);
        check(deathLine().has("hunted") && goofy(DROWN).isEmpty(), "a mob targeting the kid at the lethal hit: hunted, not goofy");
        fresh();
        mobs = List.of(mob(UUID.randomUUID()));
        die(kai, 1000, drown);
        check(!deathLine().has("hunted") && !goofy(DROWN).isEmpty(), "a mob targeting someone else: goofy");

        // the lethal edge, compared in float as the game applies it
        for (double dmg : new double[]{4.0, 3.9999999}) {
            fresh();
            mobs = List.of(mob(KAI));
            health = 4.0;
            die(kai, dmg, drown);
            check(deathLine().has("hunted") && scans == 1, dmg + " against 4.0: hunted, one scan (" + scans + ")");
        }
        fresh();
        mobs = List.of(mob(KAI));
        health = 4.0;
        r.onDamage(new EntityDamageEvent(kai, EntityDamageEvent.DamageCause.CUSTOM, SRC, 3.5));
        check(scans == 0 && hunted().isEmpty(), "3.5 against 4.0: no scan, no entry");
        death(kai, drown);
        check(!deathLine().has("hunted"), "a drown with no damage event after a survived hit: no hunted");

        fresh();
        mobs = List.of(mob(KAI));
        LivingEntity cow = fake(LivingEntity.class, Map.of("getHealth", a -> 1.0, "getWorld", a -> world(), "getUniqueId", a -> UUID.randomUUID()));
        r.onDamage(new EntityDamageEvent(cow, EntityDamageEvent.DamageCause.CUSTOM, SRC, 1000));
        check(scans == 0 && hunted().isEmpty(), "a lethal hit on a mob: no scan, no entry");

        fresh();
        mobs = List.of(mob(KAI));
        r.onDamage(new EntityDamageEvent(kai, EntityDamageEvent.DamageCause.CUSTOM, SRC, 1000));
        health = 0;
        r.onDeath(new PlayerDeathEvent(kai, SRC, new ArrayList<>(), 0, (Component) null, false));
        check(lines().isEmpty(), "no death message: no line");
        death(kai, drown);
        check(!deathLine().has("hunted"), "a death with no message clears the entry first");
        // a totem saves Kai from a lethal hit while a mob hunts him (no death); later, alone, he drowns: that scan clears it
        fresh();
        mobs = List.of(mob(KAI));
        r.onDamage(new EntityDamageEvent(kai, EntityDamageEvent.DamageCause.CUSTOM, SRC, 1000));
        mobs = List.of();
        die(kai, 1000, drown);
        check(!deathLine().has("hunted") && !goofy(DROWN).isEmpty(), "a totem-saved hunted hit, then a lethal drown alone: goofy");

        fresh();
        mobs = List.of(mob(KAI));
        readBreaks = true;
        die(kai, 1000, drown);
        check(deathLine().has("hunted") && goofy(DROWN).isEmpty(), "the scan breaks: hunted, the safe side");
        check(GameNotes.statusLine(null, true, List.of(), "26.4").contains("does not work on this server version: goofy-death scoring"), "status names the part");

        fresh();
        LOG.clear();
        for (int i = 0; i < 2; i++) r.onDamage(new BrokenDamage(kai));   // nothing escapes the handler
        health = 0;
        death(kai, drown);
        check(deathLine().has("hunted"), "the compare breaks: the next death is hunted");
        check(GameNotes.statusLine(null, true, List.of(), "26.4").contains("does not work on this server version: goofy-death scoring"), "status names the part");
        check(LOG.stream().filter(l -> l.contains("goofy-death scoring")).count() == 1, "one log line over two broken hits: " + LOG);

        // unowned TNT: the kid's own kill credit is self; a player's credit leaves only the PvP pair
        Component tnt = Component.translatable("death.attack.explosion", "Kai_Ore blew up", Component.text("Kai_Ore"));
        fresh();
        killer = kai;
        die(kai, 1000, tnt);
        line = deathLine();
        check(line.has("self") && line.get("killer").getAsString().isEmpty() && goofy(TNT).isEmpty(), "killer the victim: self, not goofy: " + line);
        fresh();
        killer = player("Steve", UUID.randomUUID());
        die(kai, 1000, tnt);
        JsonObject aw = pick(read(Set.of(), Set.of("Kai_Ore", "Steve")), TNT);
        check(aw.getAsJsonObject("headless_chicken").get("reasons").toString().equals("[\"got taken out by their own friend Steve\"]")
                && aw.getAsJsonObject("golden_egg").get("reasons").toString().equals("[\"took down Kai_Ore in PvP\"]"), "killer Steve: only the PvP pair: " + aw);

        fresh();
        die(kai, 1000, Component.text("Kai_Ore drowned near 120, 64, -300"));
        Events ev = read(Set.of(), Set.of("Kai_Ore"));
        check(deathLine().get("dk").getAsString().isEmpty() && ev.pluginDeaths && goofy(DROWN).isEmpty(), "another plugin's text: dk empty, flagged, not goofy");
        fresh();
        die(kai, 1000, Component.translatable("someplugin.drown", "Kai_Ore drowned", Component.text("Kai_Ore")));
        ev = read(Set.of(), Set.of("Kai_Ore"));
        check(deathLine().get("dk").getAsString().isEmpty() && ev.pluginDeaths && goofy(DROWN).isEmpty(), "another plugin's own key: dk empty, flagged, not goofy");

        fresh();
        die(kai, 1000, Component.translatable("death.attack.Kai_Ore at 120 64 -300", "Kai_Ore died at 120 64 -300", Component.text("Kai_Ore")));
        check(read(Set.of(), Set.of("Kai_Ore")).deathTypes.isEmpty() && goofy(DROWN).isEmpty(), "an odd key: not listed, not goofy");
        check(types("death.attack.base 1200 -340", Set.of(), Set.of("Kai_Ore")).isEmpty(), "a key with spaces and no name: not listed");

        // a key that holds a player's name is never listed; the fixed sentence says some were left out
        for (String k : List.of("death.custom.trap_by_kai_ore", "death.custom.trap_by_kaiore")) {
            fresh();
            die(kai, 1000, Component.translatable(k, "Kai_Ore was trapped", Component.text("Kai_Ore")));
            ev = read(Set.of(), Set.of("Kai_Ore"));
            check(ev.deathTypes.isEmpty() && ev.deathNamesSkipped && goofy(FactsBuilder.MARKS).isEmpty(), k + ": not listed, skipped, not goofy");
        }
        check(types("death.custom.trap_by_juno", Set.of("juno"), Set.of("Kai_Ore")).isEmpty() && skipped, "Juno hidden: not listed, skipped");
        check(types("death.attack.laser", Set.of(), Set.of("Kai_Ore", "Las")).isEmpty() && skipped, "player Las and death.attack.laser: not listed, skipped");
        check(types("death.attack.laser", Set.of(), Set.of("Kai_Ore", "___")).equals(Set.of("death.attack.laser")) && !skipped, "player ___: ignored");
        check(types("death.attack.laser", Set.of(), Set.of("Kai_Ore", "Death")).equals(Set.of("death.attack.laser")), "player Death: the fixed prefix is not a name");

        // lines the Kill feed drops: a hidden message, a name left out, an untranslated datapack key
        fresh();
        killer = player("Steve", UUID.randomUUID());
        die(kai, 1000, Component.empty());
        ev = read(Set.of(), Set.of("Kai_Ore", "Steve"));
        check(ev.deaths.isEmpty() && ev.pvp.isEmpty(), "an empty message, killer Steve: no Kill feed line, no PvP pair");
        for (String victim : List.of("Player", "player")) {
            fresh();
            die(player(victim, UUID.randomUUID()), 1000, Component.translatable("death.attack.generic", "A player died", Component.text("A player")));
            check(read(Set.of(), Set.of(victim)).deaths.isEmpty(), "'A player died' for " + victim + ": no Kill feed line");
        }
        fresh();
        die(kai, 1000, Component.translatable("death.attack.player", "A player was slain by Someone", Component.text("A player"), Component.text("Someone")));
        check(read(Set.of(), Set.of("Kai_Ore")).deaths.isEmpty(), "'A player'/'Someone': no Kill feed line");
        fresh();
        killer = player("Steve", UUID.randomUUID());
        die(kai, 1000, Component.translatable("death.attack.laser.player", Component.text("Kai_Ore"), Component.text("Steve")));
        line = deathLine();
        ev = read(Set.of(), Set.of("Kai_Ore", "Steve"));
        check(line.get("msg").getAsString().equals("death.attack.laser.player") && line.get("dk").getAsString().equals("death.attack.laser.player")
                && ev.deathTypes.equals(Set.of("death.attack.laser")) && ev.deaths.isEmpty() && ev.pvp.isEmpty(), "an untranslated datapack death: " + line);

        fresh();
        AdvancementDisplay d = fake(AdvancementDisplay.class, Map.of("doesAnnounceToChat", a -> true, "frame", a -> AdvancementDisplay.Frame.CHALLENGE,
                "title", a -> Component.text("Two Birds, One Arrow")));
        Advancement adv = fake(Advancement.class, Map.of("getDisplay", a -> d, "getKey", a -> NamespacedKey.minecraft("adventure/two_birds_one_arrow")));
        r.onAdvancement(new PlayerAdvancementDoneEvent(kai, adv, null));
        ev = read(Set.of(), Set.of("Kai_Ore"));
        check(JsonParser.parseString(lines().get(0)).getAsJsonObject().get("id").getAsString().equals("minecraft:adventure/two_birds_one_arrow")
                && List.of(ev.advancements.get(0)).equals(List.of("Kai_Ore", "Two Birds, One Arrow", "challenge", "minecraft:adventure/two_birds_one_arrow")),
                "the advancement line carries its id, and Events reads it");
        System.out.println("RecorderFlowTest PASS (" + checks + " checks)");
    }

    /** A hit whose damage cannot be read: getFinalDamage sums getDamage(modifier), so this makes it throw. */
    @SuppressWarnings("deprecation")
    static final class BrokenDamage extends EntityDamageEvent {
        BrokenDamage(Entity e) { super(e, DamageCause.CUSTOM, SRC, 1000); }
        @Override public double getDamage(DamageModifier m) { throw new NoSuchMethodError("getFinalDamage"); }
    }

    static boolean skipped;

    /** The death-types set one lethal death with key k gives, with these hidden names and players; sets skipped. */
    static Set<String> types(String k, Set<String> hidden, Set<String> players) throws Exception {
        fresh();
        die(player("Kai_Ore", KAI), 1000, Component.translatable(k, "Kai_Ore was zapped", Component.text("Kai_Ore")));
        Events ev = read(hidden, players);
        skipped = ev.deathNamesSkipped;
        return ev.deathTypes;
    }

    static void fresh() throws Exception {
        GameNotes.clear();
        if (r == null) {
            Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            uf.setAccessible(true);
            Object unsafe = uf.get(null);
            r = (Recorder) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, Recorder.class);
        }
        set("pending", new ArrayList<String[]>());
        set("inflight", new ArrayList<List<String[]>>());
        set("hunted", new HashSet<UUID>());
        health = 20;
        scans = 0;
        mobs = List.of();
        readBreaks = false;
        killer = null;
    }

    /** The lethal hit, then the death, as Paper fires them. */
    static void die(Player p, double dmg, Component msg) {
        r.onDamage(new EntityDamageEvent(p, EntityDamageEvent.DamageCause.CUSTOM, SRC, dmg));
        death(p, msg);
    }

    static void death(Player p, Component msg) {
        health = 0;
        r.onDeath(new PlayerDeathEvent(p, SRC, new ArrayList<>(), 0, msg, false));
    }

    @SuppressWarnings("unchecked")
    static List<String> lines() throws Exception {
        Field f = Recorder.class.getDeclaredField("pending");
        f.setAccessible(true);
        return ((List<String[]>) f.get(r)).stream().filter(x -> x[0].equals("events")).map(x -> x[1]).toList();
    }

    static JsonObject deathLine() throws Exception {
        List<String> l = lines();
        return JsonParser.parseString(l.get(l.size() - 1)).getAsJsonObject();
    }

    @SuppressWarnings("unchecked")
    static Set<UUID> hunted() throws Exception {
        Field f = Recorder.class.getDeclaredField("hunted");
        f.setAccessible(true);
        return (Set<UUID>) f.get(r);
    }

    static Events read(Set<String> hidden, Set<String> players) throws Exception {
        Path d = Files.createTempDirectory("mh-flow");
        Files.createDirectories(d.resolve("events"));
        Files.writeString(d.resolve("events").resolve(LocalDate.now() + ".jsonl"), String.join("\n", lines()) + "\n");
        return Events.read(d, LocalDate.now(), 0, Long.MAX_VALUE, hidden, players);
    }

    static JsonObject pick(Events ev, Map<String, String> marks) {
        return Awards.pick(Map.of(), ev, Set.of("Kai_Ore", "Steve"), List.of(), List.of(), marks);
    }

    /** The goofy reason the recorded lines give, or "". */
    static String goofy(Map<String, String> marks) throws Exception {
        JsonObject hc = pick(read(Set.of(), Set.of("Kai_Ore", "Steve")), marks).getAsJsonObject("headless_chicken");
        if (hc != null) for (var x : hc.getAsJsonArray("reasons")) if (x.getAsString().startsWith("died in a goofy way")) return x.getAsString();
        return "";
    }

    static Player player(String name, UUID id) {
        return fake(Player.class, Map.of("getName", a -> name, "getUniqueId", a -> id, "getHealth", a -> health, "getWorld", a -> world(),
                "getKiller", a -> killer));
    }

    static World world() {
        return fake(World.class, Map.of("getEntitiesByClass", a -> {
            scans++;
            if (readBreaks) throw new NoSuchMethodError("getEntitiesByClass");
            return mobs;
        }));
    }

    /** A mob whose target carries this UUID (a separate proxy, so only the UUID can match), dropped once the victim's health is 0. */
    static Mob mob(UUID target) {
        LivingEntity t = fake(LivingEntity.class, Map.of("getUniqueId", a -> target));
        return fake(Mob.class, Map.of("getTarget", a -> health > 0 ? t : null));
    }

    static void set(String field, Object v) throws Exception {
        Field f = Recorder.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(r, v);
    }

    @SuppressWarnings("unchecked")
    static <T> T fake(Class<T> c, Map<String, Function<Object[], Object>> m) {
        return (T) Proxy.newProxyInstance(RecorderFlowTest.class.getClassLoader(), new Class<?>[]{c}, (p, meth, a) -> {
            Function<Object[], Object> f = m.get(meth.getName());
            if (f != null) return f.apply(a);
            if (meth.getName().equals("equals")) return p == a[0];
            if (meth.getName().equals("hashCode")) return System.identityHashCode(p);
            Class<?> rt = meth.getReturnType();
            if (!rt.isPrimitive() || rt == void.class) return null;
            if (rt == boolean.class) return false;
            if (rt == double.class) return 0.0;
            if (rt == float.class) return 0f;
            if (rt == long.class) return 0L;
            return 0;
        });
    }

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
