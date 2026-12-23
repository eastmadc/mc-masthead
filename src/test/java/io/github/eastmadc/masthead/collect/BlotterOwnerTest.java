package io.github.eastmadc.masthead.collect;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.Chest;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent.DamageCause;
import org.bukkit.event.entity.EntityDamageEvent.DamageModifier;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.DoubleChestInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitScheduler;

import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/**
 * Being near someone's spawn point does not make a place theirs (two players can share a house and its beds). A container with no placed_by stamp gives no owner-named line, and nor does building or
 * mining near a spawn point. A stamped container still does (the control: the instrument sees a known-good case).
 * The Blotter is made without its constructor (which needs a running server); the event objects are interface proxies.
 */
public final class BlotterOwnerTest {
    static int fails;
    static void t(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what); }

    @SuppressWarnings("unchecked")
    static <T> T fake(Class<T> c, Map<String, Function<Object[], Object>> m, Class<?>... also) {
        Class<?>[] types = java.util.stream.Stream.concat(java.util.stream.Stream.of(c), java.util.stream.Stream.of(also)).toArray(Class<?>[]::new);
        return (T) Proxy.newProxyInstance(BlotterOwnerTest.class.getClassLoader(), types, (p, meth, a) -> {
            Function<Object[], Object> f = m.get(meth.getName());
            if (f != null) return f.apply(a);
            if (meth.getName().equals("equals")) return p == a[0];
            if (meth.getName().equals("hashCode")) return System.identityHashCode(p);
            Class<?> r = meth.getReturnType();
            if (!r.isPrimitive() || r == void.class) return null;   // (no ?: chain here: it would unbox the null)
            if (r == boolean.class) return false;
            if (r == long.class) return 0L;
            if (r == double.class) return 0.0;
            if (r == float.class) return 0f;
            return 0;
        });
    }

    static Player player(String name, UUID id) {
        return player(name, id, new HashMap<>(), new HashMap<>());
    }

    static Player player(String name, UUID id, Map<Material, Integer> has, Map<Material, Integer> cursor) {
        PlayerInventory inv = fake(PlayerInventory.class, Map.of("getContents", a -> stacks(has)));
        return fake(Player.class, Map.of("getName", a -> name, "getUniqueId", a -> id, "getInventory", a -> inv,
                "getItemOnCursor", a -> stacks(cursor)[0]));
    }

    /** An item without a server behind it. */
    static final class Stack extends ItemStack {
        final Material type;
        final int amount;
        Stack(Material type, int amount) { this.type = type; this.amount = amount; }
        @Override public Material getType() { return type; }
        @Override public int getAmount() { return amount; }
        @Override public ItemStack clone() { return this; }   // the drag event hands out a copy
        @Override public org.bukkit.inventory.meta.ItemMeta getItemMeta() {
            return type == Material.BUNDLE ? fake(org.bukkit.inventory.meta.BundleMeta.class, Map.of("getItems", a -> java.util.Arrays.asList(stacks(inBundle)))) : null;
        }
    }

    static final Map<Material, Integer> inBundle = new HashMap<>();   // the one bundle of these tests

    static ItemStack[] stacks(Map<Material, Integer> m) {
        List<ItemStack> out = new ArrayList<>();
        out.add(null);   // an empty slot
        m.forEach((k, n) -> { if (n > 0) out.add(new Stack(k, n)); });
        if (out.size() > 1) out.removeFirst();
        return out.toArray(ItemStack[]::new);
    }

    public static void main(String[] args) throws Exception {
        List<String> logged = new ArrayList<>();
        Logger log = Logger.getAnonymousLogger();
        log.setUseParentHandlers(false);
        log.setLevel(Level.ALL);
        log.addHandler(new Handler() {
            @Override public void publish(LogRecord r) { logged.add(r.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        Plugin plugin = fake(Plugin.class, Map.of("getLogger", a -> log));

        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        Object unsafe = uf.get(null);
        Blotter b = (Blotter) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, Blotter.class);
        set(b, "plugin", plugin);
        set(b, "ownerKey", new NamespacedKey("masthead", "placed_by"));
        Map<String, Long> counts = new java.util.LinkedHashMap<>();
        Map<UUID, Location> homes = new java.util.LinkedHashMap<>();
        Map<UUID, String> names = new HashMap<>();
        set(b, "counts", counts);
        set(b, "homes", homes);
        set(b, "names", names);
        set(b, "open", new HashMap<>());

        World w = fake(World.class, Map.of());
        UUID aId = UUID.randomUUID(), bId = UUID.randomUUID();
        names.put(aId, "Player_A");
        names.put(bId, "Player_B");
        homes.put(aId, new Location(w, 100, 64, 100));   // A's spawn is in the pb's house (he slept in the pb's bed)
        Player pb = player("Player_B", bId);
        Location here = new Location(w, 103, 64, 102);     // three blocks from A's spawn

        // an unstamped chest in the pb's house, near A's spawn
        PersistentDataContainer noStamp = fake(PersistentDataContainer.class, Map.of());
        Chest chest = fake(Chest.class, Map.of("getPersistentDataContainer", a -> noStamp, "getLocation", a -> here,
                "getType", a -> Material.CHEST));
        Inventory inv1 = fake(Inventory.class, Map.of("getContents", a -> new ItemStack[0], "getHolder", a -> chest));
        InventoryView view1 = fake(InventoryView.class, Map.of("getPlayer", a -> pb, "getTopInventory", a -> inv1));
        b.onOpen(new InventoryOpenEvent(view1));
        b.onClose(new InventoryCloseEvent(view1));
        t(counts.isEmpty(), "unstamped chest near another player's spawn: no line " + counts);

        // building and mining near A's spawn: no "A's place" line
        Block blk = fake(Block.class, Map.of("getLocation", a -> here, "getWorld", a -> w, "getType", a -> Material.STONE));
        b.onPlace(new BlockPlaceEvent(blk, null, blk, null, pb, true, org.bukkit.inventory.EquipmentSlot.HAND));
        b.onBreak(new BlockBreakEvent(blk, pb));
        t(counts.isEmpty(), "building and mining near another player's spawn: no line " + counts);

        // control: the same chest stamped by A is A's, and the line says so
        PersistentDataContainer stamp = fake(PersistentDataContainer.class, Map.of("get", a -> aId.toString()));
        Chest stamped = fake(Chest.class, Map.of("getPersistentDataContainer", a -> stamp, "getLocation", a -> here,
                "getType", a -> Material.CHEST));
        Inventory inv2 = fake(Inventory.class, Map.of("getContents", a -> new ItemStack[0], "getHolder", a -> stamped));
        InventoryView view2 = fake(InventoryView.class, Map.of("getPlayer", a -> pb, "getTopInventory", a -> inv2));
        b.onOpen(new InventoryOpenEvent(view2));
        t(counts.keySet().equals(java.util.Set.of("opened_container\tPlayer_B\tPlayer_A\tchest")), "stamped chest: owner named " + counts);
        // a stamped chest a hopper feeds is a farm's output; taking from it is using the farm, not news
        counts.clear();
        org.bukkit.block.data.type.Hopper down = fake(org.bukkit.block.data.type.Hopper.class, Map.of("getFacing", a -> org.bukkit.block.BlockFace.DOWN));
        Block hopper = fake(Block.class, Map.of("getType", a -> Material.HOPPER, "getBlockData", a -> down));
        Block air = fake(Block.class, Map.of("getType", a -> Material.AIR));
        Block fed = fake(Block.class, Map.of("getType", a -> Material.CHEST, "getRelative", a -> a[0] == org.bukkit.block.BlockFace.UP ? hopper : air));
        Chest farmChest = fake(Chest.class, Map.of("getPersistentDataContainer", a -> stamp, "getLocation", a -> here,
                "getType", a -> Material.CHEST, "getBlock", a -> fed));
        Inventory inv3 = fake(Inventory.class, Map.of("getContents", a -> new ItemStack[0], "getHolder", a -> farmChest));
        b.onOpen(new InventoryOpenEvent(fake(InventoryView.class, Map.of("getPlayer", a -> pb, "getTopInventory", a -> inv3))));
        t(counts.isEmpty(), "hopper-fed chest (farm output): no line " + counts);
        Block sideways = fake(Block.class, Map.of("getType", a -> Material.CHEST, "getRelative", a -> a[0] == org.bukkit.block.BlockFace.NORTH ? hopper : air));
        Chest plain = fake(Chest.class, Map.of("getPersistentDataContainer", a -> stamp, "getLocation", a -> here,
                "getType", a -> Material.CHEST, "getBlock", a -> sideways));
        Inventory inv4 = fake(Inventory.class, Map.of("getContents", a -> new ItemStack[0], "getHolder", a -> plain));
        b.onOpen(new InventoryOpenEvent(fake(InventoryView.class, Map.of("getPlayer", a -> pb, "getTopInventory", a -> inv4))));
        t(counts.size() == 1, "a hopper beside it pointing down (not into it) does not make it a farm chest: " + counts);
        counts.clear();
        // someone else's hopper aimed into the owner's chest does not hide what is taken from it
        PersistentDataContainer otherStamp = fake(PersistentDataContainer.class, Map.of("get", a -> bId.toString()));
        org.bukkit.block.Hopper hopState = fake(org.bukkit.block.Hopper.class, Map.of("getPersistentDataContainer", a -> otherStamp));
        Block theirHopper = fake(Block.class, Map.of("getType", a -> Material.HOPPER, "getBlockData", a -> down, "getState", a -> hopState));
        Block fedByThem = fake(Block.class, Map.of("getType", a -> Material.CHEST, "getRelative", a -> a[0] == org.bukkit.block.BlockFace.UP ? theirHopper : air));
        Chest victim = fake(Chest.class, Map.of("getPersistentDataContainer", a -> stamp, "getLocation", a -> here,
                "getType", a -> Material.CHEST, "getBlock", a -> fedByThem));
        Inventory inv5 = fake(Inventory.class, Map.of("getContents", a -> new ItemStack[0], "getHolder", a -> victim));
        b.onOpen(new InventoryOpenEvent(fake(InventoryView.class, Map.of("getPlayer", a -> pb, "getTopInventory", a -> inv5))));
        t(counts.size() == 1, "a hopper placed by someone else does not make the owner's chest a farm chest: " + counts);
        counts.clear();
        Player pa = player("Player_A", aId);
        // Finish the file read immediately, but let the test choose when its main-thread callback runs.
        List<Player> online = new ArrayList<>();
        List<OfflinePlayer> saved = new ArrayList<>();
        List<Runnable> pending = new ArrayList<>();
        BukkitScheduler scheduler = fake(BukkitScheduler.class, Map.of(
                "runTaskAsynchronously", a -> { ((Runnable) a[1]).run(); return null; },
                "runTask", a -> { pending.add((Runnable) a[1]); return null; }));
        Field server = Bukkit.class.getDeclaredField("server");
        server.setAccessible(true);
        Object original = server.get(null);
        server.set(null, fake(Server.class, Map.of("getOnlinePlayers", a -> online, "getScheduler", a -> scheduler,
                "getOfflinePlayers", a -> saved.toArray(OfflinePlayer[]::new),
                "getPlayer", a -> online.stream().filter(p -> p.getUniqueId().equals(a[0])).findFirst().orElse(null))));
        // #1: A's head is at x=100, B's at x=101. Test both halves and both orders.
        Location aHome = new Location(w, 100, 64, 100);
        Location bHome = new Location(w, 101, 64, 100);
        for (boolean bFirst : List.of(false, true)) {
            for (Bed.Part part : Bed.Part.values()) {
                homes.clear();
                if (bFirst) homes.put(bId, bHome);
                homes.put(aId, aHome);
                homes.put(bId, bHome);
                String which = part + (bFirst ? " B first" : " A first");
                Block bed = bed(w, part, bFirst ? BlockFace.NORTH : BlockFace.EAST);
                b.onBreak(new BlockBreakEvent(bed, pa));
                t(counts.isEmpty(), "#1 own bed " + which + " " + counts);
                counts.clear();
                b.onBreak(new BlockBreakEvent(bed, pb));
                t(counts.equals(Map.of("broke_bed\tPlayer_B\tPlayer_A\t", 1L)), "#1 other's bed " + which + " " + counts);
                counts.clear();
                homes.put(bId, aHome);
                b.onBreak(new BlockBreakEvent(bed, pa));
                t(counts.isEmpty(), "#1 shared bed " + which + " " + counts);
                counts.clear();
                homes.remove(aId);
                homes.put(bId, bHome);
                b.onBreak(new BlockBreakEvent(bed, pa));
                t(counts.isEmpty(), "#1 unused bed beside B's " + which + " " + counts);
                counts.clear();
            }
        }
        World other = fake(World.class, Map.of());   // a Location holds its world weakly, so keep it
        homes.put(aId, new Location(other, 100, 64, 100));
        homes.put(bId, new Location(w, 100, 65, 100));
        b.onBreak(new BlockBreakEvent(bed(w, Bed.Part.HEAD, BlockFace.NORTH), player("Player_C", UUID.randomUUID())));
        t(counts.isEmpty(), "#1 same x,z on a different floor or world " + counts);
        counts.clear();
        // tamed animals have a real owner (Tameable.getOwner): riding or leashing someone's animal is a line; your own is not
        org.bukkit.entity.Horse horse = fake(org.bukkit.entity.Horse.class, Map.of("isTamed", a -> true, "getOwner", a -> pa,
                "getType", a -> org.bukkit.entity.EntityType.HORSE));
        org.bukkit.entity.Wolf wolf = fake(org.bukkit.entity.Wolf.class, Map.of("isTamed", a -> true, "getOwner", a -> pa,
                "getType", a -> org.bukkit.entity.EntityType.WOLF));
        b.onMount(new org.bukkit.event.entity.EntityMountEvent(pb, horse));
        b.onLeash(new org.bukkit.event.entity.PlayerLeashEntityEvent(wolf, pb, pb, org.bukkit.inventory.EquipmentSlot.HAND));
        b.onMount(new org.bukkit.event.entity.EntityMountEvent(pa, horse));
        b.onLeash(new org.bukkit.event.entity.PlayerLeashEntityEvent(wolf, pa, pa, org.bukkit.inventory.EquipmentSlot.HAND));
        org.bukkit.entity.Wolf wild = fake(org.bukkit.entity.Wolf.class, Map.of("getType", a -> org.bukkit.entity.EntityType.WOLF));
        b.onLeash(new org.bukkit.event.entity.PlayerLeashEntityEvent(wild, pb, pb, org.bukkit.inventory.EquipmentSlot.HAND));
        t(counts.keySet().equals(java.util.Set.of("rode_horse\tPlayer_B\tPlayer_A\thorse", "leashed_pet\tPlayer_B\tPlayer_A\twolf")),
                "someone else's tamed horse and wolf: lines; your own or a wild one: none " + counts);
        // any tamed animal you can ride, not only the horse family (26.4's nautilus is Tameable, not AbstractHorse); the strider type stands in
        counts.clear();
        org.bukkit.entity.Tameable ride = fake(org.bukkit.entity.Tameable.class, Map.of("isTamed", a -> true, "getOwner", a -> pb,
                "getType", a -> org.bukkit.entity.EntityType.STRIDER), org.bukkit.entity.Vehicle.class);
        b.onMount(new org.bukkit.event.entity.EntityMountEvent(pa, ride));
        t(!(ride instanceof org.bukkit.entity.AbstractHorse) && counts.keySet().equals(java.util.Set.of("rode_horse\tPlayer_A\tPlayer_B\tstrider")),
                "someone else's tamed ride that is no horse: a line " + counts);
        // a player's shot that hurt another player is a bonk (x = what hit them); a shot that did no damage is not, and eggs and snowballs keep their own kinds
        counts.clear();
        for (Projectile harmless : List.of(shot(org.bukkit.entity.ThrownPotion.class, EntityType.SPLASH_POTION, pa), shot(org.bukkit.entity.ThrownExpBottle.class, EntityType.EXPERIENCE_BOTTLE, pa),
                shot(org.bukkit.entity.EnderPearl.class, EntityType.ENDER_PEARL, pa), shot(org.bukkit.entity.Egg.class, EntityType.EGG, pa)))
            b.onHit(hit(harmless, pb, 0, 0));
        b.onHit(hit(shot(org.bukkit.entity.Arrow.class, EntityType.ARROW, pa), pb, 5, 0));   // raw 5, all of it blocked
        b.onHit(hit(shot(org.bukkit.entity.Arrow.class, EntityType.ARROW, pa), pa, 1, 1));   // your own arrow
        t(counts.isEmpty(), "potion, XP bottle, pearl, egg, a blocked arrow and your own arrow: no line " + counts);
        b.onHit(hit(shot(org.bukkit.entity.Arrow.class, EntityType.ARROW, pa), pb, 1, 1));
        b.onHit(hit(shot(org.bukkit.entity.Trident.class, EntityType.TRIDENT, pa), pb, 1, 1));
        // 26.4's ice_ball is a plain ThrowableProjectile; 1.21.8 has no ice_ball type, so the stand-in borrows wind_charge's
        b.onHit(hit(shot(org.bukkit.entity.ThrowableProjectile.class, EntityType.WIND_CHARGE, pa), pb, 1, 1));
        Projectile snow = shot(org.bukkit.entity.Snowball.class, EntityType.SNOWBALL, pa);
        b.onProjectile(new org.bukkit.event.entity.ProjectileHitEvent(snow, pb, null, null));
        b.onHit(hit(snow, pb, 1, 1));
        t(counts.keySet().equals(java.util.Set.of("bonked\tPlayer_A\tPlayer_B\tarrow", "bonked\tPlayer_A\tPlayer_B\ttrident",
                "bonked\tPlayer_A\tPlayer_B\twind_charge", "snowballed\tPlayer_A\tPlayer_B\t")), "arrow, trident and a thrown stand-in that hurt: bonked; a snowball: snowballed only " + counts);
        t(logged.isEmpty(), "no handler failed quietly " + logged);
        counts.clear();
        changingBeds(b, counts, online, saved, pending, logged);
        whoMovedIt(b, counts, stamped, chest, online, logged);
        server.set(null, original);

        if (fails > 0) { System.out.println(fails + " failed"); System.exit(1); }
        System.out.println("BlotterOwnerTest: ok");
    }

    static <T extends OfflinePlayer> T at(Class<T> type, UUID id, String name, Location home) {
        return fake(type, Map.of("getUniqueId", a -> id, "getName", a -> name, "getRespawnLocation", a -> {
            if (a == null || !Boolean.FALSE.equals(a[0])) throw new AssertionError("spawn read may load chunks");
            return home;
        }));
    }

    // Dispatch by event type so the same tests run on the version without a quit listener.
    static void quit(Blotter b, Player player) throws Exception {
        fire(b, new PlayerQuitEvent(player, (net.kyori.adventure.text.Component) null, PlayerQuitEvent.QuitReason.DISCONNECTED));
    }

    static void fire(Blotter b, org.bukkit.event.Event event) throws Exception {
        for (var method : Blotter.class.getMethods()) {
            EventHandler handler = method.getAnnotation(EventHandler.class);
            if (handler != null && handler.priority() == EventPriority.MONITOR && method.getParameterCount() == 1
                    && method.getParameterTypes()[0] == event.getClass()) {
                method.invoke(b, event);
            }
        }
    }

    /** Someone at A's chest: what they carry, what is on their cursor, and the chest as they see it. */
    static final class Visitor {
        final Map<Material, Integer> has = new HashMap<>(), cursor = new HashMap<>();
        final Player player;
        final InventoryView view;
        Visitor(String name, Inventory chest) {
            player = player(name, UUID.randomUUID(), has, cursor);
            view = fake(InventoryView.class, Map.of("getPlayer", a -> player, "getTopInventory", a -> chest));
        }
    }

    static void move(Map<Material, Integer> from, Map<Material, Integer> to, Material m, int n) {
        from.merge(m, -n, Integer::sum);
        to.merge(m, n, Integer::sum);
    }

    static Item onGround(Material m, int n) {
        return fake(Item.class, Map.of("getItemStack", a -> new Stack(m, n)));
    }

    /** The chest closes: the lines about its items must be exactly these ("took_from iron_ingot 32"). */
    static void closed(Blotter b, Map<String, Long> counts, Visitor v, String what, String... lines) {
        b.onClose(new InventoryCloseEvent(v.view));
        List<String> got = new ArrayList<>();
        counts.forEach((k, n) -> {
            String[] p = k.split("\t");
            if (p[1].equals(v.player.getName()) && !p[0].equals("opened_container")) got.add(p[0] + " " + p[3] + " " + n);
        });
        t(got.equals(List.of(lines)), what + " " + got);
        counts.clear();
    }

    /** Two players, a hopper, the ground: only what a player moved between the chest and themselves is theirs. */
    static void whoMovedIt(Blotter b, Map<String, Long> counts, Chest owned, Chest unowned, List<Player> online, List<String> logged) throws Exception {
        logged.clear();   // the unreadable players above are logged on purpose
        Material iron = Material.IRON_INGOT;
        Field blockType = Material.class.getDeclaredField("blockType");   // isAir() asks the server's registry; neither of these is air
        blockType.setAccessible(true);
        for (Material m : List.of(iron, Material.SHULKER_BOX, Material.BUNDLE)) blockType.set(m, (com.google.common.base.Supplier<Object>) () -> null);
        Map<Material, Integer> chest = new HashMap<>(), elsewhere = new HashMap<>();   // elsewhere: a hopper, another player
        chest.put(iron, 600);
        chest.put(Material.SHULKER_BOX, 1);
        Inventory single = fake(Inventory.class, Map.of("getContents", a -> stacks(chest), "getHolder", a -> owned));
        Visitor ben = new Visitor("Ben", single), cara = new Visitor("Cara", single);
        InventoryOpenEvent benOpens = new InventoryOpenEvent(ben.view), caraOpens = new InventoryOpenEvent(cara.view);

        b.onOpen(benOpens);
        move(chest, elsewhere, iron, 32);
        closed(b, counts, ben, "the owner or a hopper took it, Ben only looked: no line");
        b.onOpen(benOpens);
        move(elsewhere, chest, iron, 32);
        closed(b, counts, ben, "the owner or a hopper put it in, Ben only looked: no line");
        b.onOpen(benOpens);
        move(chest, ben.has, iron, 32);
        closed(b, counts, ben, "Ben took it (shift-click)", "took_from iron_ingot 32");
        b.onOpen(benOpens);
        move(ben.has, chest, iron, 32);
        closed(b, counts, ben, "Ben left it", "left_in iron_ingot 32");
        b.onOpen(benOpens);
        move(chest, ben.cursor, iron, 16);
        closed(b, counts, ben, "still on the cursor when the chest closes (also by death or disconnect)", "took_from iron_ingot 16");
        ben.cursor.clear();
        b.onOpen(benOpens);
        move(chest, ben.has, iron, 10);
        move(chest, elsewhere, iron, 20);
        closed(b, counts, ben, "Ben and a hopper took some: only Ben's", "took_from iron_ingot 10");
        b.onOpen(benOpens);
        b.onOpen(caraOpens);
        move(chest, ben.has, iron, 10);
        move(chest, cara.has, iron, 20);
        b.onClose(new InventoryCloseEvent(cara.view));
        t(Long.valueOf(20).equals(counts.get("took_from\tCara\tPlayer_A\tiron_ingot")), "two at once: Cara's own 20 " + counts);
        closed(b, counts, ben, "two at once: Ben's own 10", "took_from iron_ingot 10");

        b.onOpen(benOpens);
        chest.merge(iron, -32, Integer::sum);
        fire(b, new PlayerDropItemEvent(ben.player, onGround(iron, 32)));
        closed(b, counts, ben, "thrown straight out of the chest: taken", "took_from iron_ingot 32");
        b.onOpen(benOpens);
        chest.merge(iron, -32, Integer::sum);   // the owner takes it and throws it to Ben
        fire(b, new EntityPickupItemEvent(ben.player, onGround(iron, 32), 0));
        ben.has.merge(iron, 32, Integer::sum);
        closed(b, counts, ben, "picked up from the ground: not from the chest");
        b.onOpen(benOpens);
        fire(b, new PlayerDropItemEvent(ben.player, onGround(iron, 16)));
        ben.has.merge(iron, -16, Integer::sum);
        chest.merge(iron, 16, Integer::sum);    // a hopper adds as much
        closed(b, counts, ben, "his own, thrown away: not left in the chest");
        b.onOpen(benOpens);
        ben.has.merge(iron, 32, Integer::sum);
        closed(b, counts, ben, "a gift from a command: nothing left the chest, no line");
        b.onOpen(benOpens);
        move(chest, ben.has, Material.SHULKER_BOX, 1);
        closed(b, counts, ben, "a shulker box taken", "took_from shulker_box 1");

        // bundles: a click moves items into or out of one, and the bundle itself stays
        ben.cursor.put(Material.BUNDLE, 1);
        b.onOpen(benOpens);
        move(chest, inBundle, iron, 32);
        closed(b, counts, ben, "Ben took it into the bundle on his cursor", "took_from iron_ingot 32");
        b.onOpen(benOpens);
        move(inBundle, ben.has, iron, 32);
        move(chest, elsewhere, iron, 32);
        closed(b, counts, ben, "his own, out of his own bundle, while a hopper takes as much: no line");
        ben.cursor.clear();

        for (boolean stampLeft : List.of(true, false)) halfKnown(b, counts, owned, unowned, stampLeft);
        for (boolean mineLeft : List.of(true, false)) twoOwners(b, counts, owned, online, mineLeft);
        t(logged.isEmpty(), "container handlers completed without errors " + logged);
        for (String h : List.of("onOpen", "onPickup", "onDrop", "onClick", "onDrag")) t(java.util.Arrays.stream(Blotter.class.getMethods()).filter(m -> m.getName().equals(h))
                .anyMatch(m -> m.getAnnotation(EventHandler.class).ignoreCancelled()), h + " leaves out what another plugin cancelled");
    }

    static DoubleChestInventory pair(Chest leftChest, Chest rightChest, Map<Material, Integer> inLeft, Map<Material, Integer> inRight) {
        Inventory left = fake(Inventory.class, Map.of("getHolder", a -> leftChest)), right = fake(Inventory.class, Map.of("getHolder", a -> rightChest));
        InventoryHolder[] both = new InventoryHolder[1];
        DoubleChestInventory pair = fake(DoubleChestInventory.class, Map.of("getHolder", a -> both[0], "getLeftSide", a -> left, "getRightSide", a -> right, "getContents", a -> {
            ItemStack[] all = new ItemStack[54];
            System.arraycopy(stacks(inLeft), 0, all, 26, 1);   // the last slot of the left half, the first one of the right half
            System.arraycopy(stacks(inRight), 0, all, 27, 1);
            return all;
        }));
        both[0] = new DoubleChest(pair);
        return pair;
    }

    /** Ann's chest is older than Masthead, so it has no stamp; Player_A's new one joined it. Nothing is known about Ann's half. */
    static void halfKnown(Blotter b, Map<String, Long> counts, Chest stamped, Chest unstamped, boolean stampLeft) throws Exception {
        Material iron = Material.IRON_INGOT;
        String which = stampLeft ? " (stamp left)" : " (stamp right)";
        Map<Material, Integer> known = new HashMap<>(Map.of(iron, 300)), unknown = new HashMap<>(Map.of(iron, 300)), elsewhere = new HashMap<>();
        Inventory pair = stampLeft ? pair(stamped, unstamped, known, unknown) : pair(unstamped, stamped, unknown, known);
        Visitor ann = new Visitor("Ann", pair), dan = new Visitor("Dan", pair);
        InventoryOpenEvent annOpens = new InventoryOpenEvent(ann.view), danOpens = new InventoryOpenEvent(dan.view);

        b.onOpen(annOpens);
        t(counts.isEmpty(), "Ann goes to her own old chest: no line for opening it" + which + " " + counts);
        move(unknown, ann.has, iron, 64);
        closed(b, counts, ann, "Ann takes her own from the unstamped half: no line" + which);
        b.onOpen(annOpens);
        move(unknown, ann.has, iron, 32);
        move(known, elsewhere, iron, 32);
        closed(b, counts, ann, "Ann takes her own while a hopper empties the stamped half: no line" + which);
        b.onOpen(annOpens);
        move(ann.has, unknown, iron, 32);
        closed(b, counts, ann, "put in the unstamped half: no line" + which);
        b.onOpen(danOpens);
        move(known, dan.has, iron, 5);
        move(known, elsewhere, iron, 50);
        closed(b, counts, dan, "Dan takes from the stamped half: only his own" + which, "took_from iron_ingot 5");
        b.onOpen(danOpens);
        move(dan.has, known, iron, 5);
        closed(b, counts, dan, "put in the stamped half" + which, "left_in iron_ingot 5");
        b.onOpen(danOpens);
        move(unknown, dan.has, iron, 5);
        t(counts.isEmpty(), "whether Dan came for the stamped half is not known: no line for opening it" + which + " " + counts);
        closed(b, counts, dan, "Dan takes from the unstamped half: whose it is is not known, no line" + which);

        Visitor eve = new Visitor("Eve", pair(unstamped, unstamped, known, unknown));
        b.onOpen(new InventoryOpenEvent(eve.view));
        move(known, eve.has, iron, 5);
        t(counts.isEmpty(), "no stamp on either half: no line for opening it " + counts);
        closed(b, counts, eve, "no stamp on either half: no line");
    }

    /** The chests of Player_A and Player_B stand side by side and joined: each half still has its own owner. */
    @SuppressWarnings("unchecked")
    static void twoOwners(Blotter b, Map<String, Long> counts, Chest chestOfA, List<Player> online, boolean mineLeft) throws Exception {
        Material iron = Material.IRON_INGOT;
        String which = mineLeft ? " (B's half left)" : " (B's half right)";
        UUID bId = ((Map<UUID, String>) field(b, "names")).entrySet().stream().filter(e -> e.getValue().equals("Player_B")).findFirst().orElseThrow().getKey();
        PersistentDataContainer stamp = fake(PersistentDataContainer.class, Map.of("get", a -> bId.toString()));
        Block[] block = new Block[1];
        Chest chestOfB = fake(Chest.class, Map.of("getPersistentDataContainer", a -> stamp, "getType", a -> Material.CHEST, "getBlock", a -> block[0]));
        Map<Material, Integer> mine = new HashMap<>(Map.of(iron, 300)), theirs = new HashMap<>(Map.of(iron, 300)), elsewhere = new HashMap<>();
        Inventory pair = mineLeft ? pair(chestOfB, chestOfA, mine, theirs) : pair(chestOfA, chestOfB, theirs, mine);
        Visitor me = new Visitor("Player_B", pair), dan = new Visitor("Dan", pair);
        InventoryOpenEvent open = new InventoryOpenEvent(me.view);

        b.onOpen(open);
        t(counts.isEmpty(), "opening the chest one has half of is no news" + which + " " + counts);
        move(mine, me.has, iron, 64);
        closed(b, counts, me, "taken from one's own half: no line" + which);
        b.onOpen(open);
        move(theirs, me.has, iron, 32);
        t(!counts.containsKey("took_from\tPlayer_B\tPlayer_A\tiron_ingot"), "nothing before the chest closes");
        closed(b, counts, me, "taken from the other half" + which, "took_from iron_ingot 32");
        b.onOpen(open);
        fire(b, click(me));
        move(theirs, me.cursor, iron, 32);
        me.cursor.clear();   // as on Paper: the cursor is empty before the event, the two slots are filled after it
        fire(b, new InventoryDragEvent(me.view, null, new Stack(iron, 32), false, Map.of(28, new Stack(iron, 16), 29, new Stack(iron, 16))));
        mine.merge(iron, 32, Integer::sum);
        closed(b, counts, me, "moved from the other half to one's own" + which, "took_from iron_ingot 32");
        b.onOpen(open);
        move(theirs, mine, iron, 32);
        closed(b, counts, me, "someone else or hoppers moved it to B's half, B only looked: no line" + which);
        b.onOpen(open);
        move(mine, me.has, iron, 32);
        move(theirs, elsewhere, iron, 32);
        closed(b, counts, me, "taken from one's own half while someone else empties the other: no line" + which);
        b.onOpen(open);
        mine.merge(iron, -20, Integer::sum);
        fire(b, new PlayerDropItemEvent(me.player, onGround(iron, 20)));
        move(theirs, elsewhere, iron, 20);
        closed(b, counts, me, "thrown straight out of one's own half while someone else empties the other: no line" + which);
        b.onOpen(open);
        theirs.merge(iron, -20, Integer::sum);
        fire(b, new PlayerDropItemEvent(me.player, onGround(iron, 20)));
        closed(b, counts, me, "thrown straight out of the other half" + which, "took_from iron_ingot 20");
        b.onOpen(open);
        move(me.has, theirs, iron, 8);
        closed(b, counts, me, "put in the other half" + which, "left_in iron_ingot 8");
        b.onOpen(open);
        move(me.has, mine, iron, 8);
        closed(b, counts, me, "put in one's own half: no line" + which);

        // B is here for the first time: the list of names does not have them yet
        Map<UUID, String> names = (Map<UUID, String>) field(b, "names");
        names.remove(bId);
        online.add(player("Player_B", bId));
        b.onOpen(open);
        move(mine, me.has, iron, 16);
        closed(b, counts, me, "a new player's own half: no line" + which);
        online.clear();
        names.put(bId, "Player_B");

        // someone who owns neither half: each owner's own loss, never counted twice
        b.onOpen(new InventoryOpenEvent(dan.view));
        move(theirs, dan.has, iron, 10);
        move(mine, dan.has, iron, 5);
        b.onClose(new InventoryCloseEvent(dan.view));
        t(counts.equals(Map.of("opened_container\tDan\tPlayer_A\tchest", 1L, "opened_container\tDan\tPlayer_B\tchest", 1L,
                "took_from\tDan\tPlayer_A\tiron_ingot", 10L, "took_from\tDan\tPlayer_B\tiron_ingot", 5L)), "a stranger takes from both halves" + which + " " + counts);
        counts.clear();
        List<Map<Material, Integer>> halves = List.of(theirs, mine);
        for (int i = 0; i < 2; i++) {   // from Player_A's half, from Player_B's half
            Map<Material, Integer> his = halves.get(i), other = halves.get(1 - i);
            String owner = i == 0 ? "Player_A" : "Player_B", at = " at " + owner + "'s half" + which + " ";
            b.onOpen(new InventoryOpenEvent(dan.view));
            move(his, dan.has, iron, 10);
            move(other, elsewhere, iron, 10);
            t(moved(b, counts, dan).isEmpty(), "Dan takes 10, a hopper 10 from the other half: whose he took is not known, no line" + at + counts);
            b.onOpen(new InventoryOpenEvent(dan.view));
            move(dan.has, his, iron, 10);
            move(elsewhere, other, iron, 10);
            t(moved(b, counts, dan).isEmpty(), "the same with 10 put in: no line" + at + counts);
            b.onOpen(new InventoryOpenEvent(dan.view));
            move(his, dan.has, iron, 10);
            move(his, elsewhere, iron, 10);
            Map<String, Long> got = moved(b, counts, dan);
            t(got.equals(Map.of("took_from\tDan\t" + owner + "\tiron_ingot", 10L)), "Dan takes 10, a hopper 10 from the same half: only that owner is named" + at + got);
            b.onOpen(new InventoryOpenEvent(dan.view));
            move(dan.has, his, iron, 6);
            move(dan.has, other, iron, 4);
            got = moved(b, counts, dan);
            t(got.equals(Map.of("left_in\tDan\t" + owner + "\tiron_ingot", 6L, "left_in\tDan\t" + (i == 0 ? "Player_B" : "Player_A") + "\tiron_ingot", 4L)),
                    "Dan puts 6 and 4 in: both owners by name" + at + got);
        }

        // B's own hopper fills both halves, A's too
        org.bukkit.block.data.type.Hopper down = fake(org.bukkit.block.data.type.Hopper.class, Map.of("getFacing", a -> BlockFace.DOWN));
        org.bukkit.block.Hopper state = fake(org.bukkit.block.Hopper.class, Map.of("getPersistentDataContainer", a -> stamp));
        Block hopper = fake(Block.class, Map.of("getType", a -> Material.HOPPER, "getBlockData", a -> down, "getState", a -> state)), air = fake(Block.class, Map.of("getType", a -> Material.AIR));
        block[0] = fake(Block.class, Map.of("getType", a -> Material.CHEST, "getRelative", a -> a[0] == BlockFace.UP ? hopper : air));
        b.onOpen(open);
        move(theirs, me.has, iron, 10);
        closed(b, counts, me, "one's own hopper feeds the chest: no line" + which);
    }

    /** The chest closes: every line about items, with the exact owner. */
    static Map<String, Long> moved(Blotter b, Map<String, Long> counts, Visitor v) {
        b.onClose(new InventoryCloseEvent(v.view));
        Map<String, Long> got = new HashMap<>(counts);
        got.keySet().removeIf(k -> k.startsWith("opened_container"));
        counts.clear();
        return got;
    }

    static InventoryClickEvent click(Visitor v) {
        return new InventoryClickEvent(v.view, org.bukkit.event.inventory.InventoryType.SlotType.CONTAINER, 0, org.bukkit.event.inventory.ClickType.LEFT, org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
    }

    static Object field(Blotter b, String name) throws Exception {
        Field f = Blotter.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(b);
    }

    static void checkBreak(Blotter b, Map<String, Long> counts, Block bed, Player breaker, String owner, String what) {
        b.onBreak(new BlockBreakEvent(bed, breaker));
        t(owner == null ? counts.isEmpty() : counts.equals(Map.of("broke_bed\t" + breaker.getName() + "\t" + owner + "\t", 1L)), what + " " + counts);
        counts.clear();
    }

    static void changingBeds(Blotter b, Map<String, Long> counts, List<Player> online, List<OfflinePlayer> saved,
                             List<Runnable> pending, List<String> logged) throws Exception {
        World w = fake(World.class, Map.of());
        Location old = new Location(w, 100, 64, 100), now = new Location(w, 110, 64, 100);
        Block oldBed = bed(w, Bed.Part.HEAD, BlockFace.NORTH), newBed = bed(w, Bed.Part.HEAD, BlockFace.NORTH, 110);
        UUID id = UUID.randomUUID();
        Player owner = at(Player.class, id, "Owner", now);
        Player visitor = player("Visitor", UUID.randomUUID());
        saved.add(at(OfflinePlayer.class, id, "Owner", old));
        b.refreshHomes();
        pending.removeFirst().run();
        checkBreak(b, counts, oldBed, visitor, "Owner", "saved bed before the move");

        b.refreshHomes();
        quit(b, owner);
        checkBreak(b, counts, oldBed, visitor, null, "move and quit before timer: old bed unused");
        checkBreak(b, counts, newBed, visitor, "Owner", "move and quit before timer: new bed named");
        pending.removeFirst().run();
        checkBreak(b, counts, newBed, visitor, "Owner", "late file read cannot undo a move and quit");
        b.refreshHomes();
        quit(b, owner);
        pending.removeFirst().run();
        checkBreak(b, counts, newBed, visitor, "Owner", "quit confirming the cached point still beats a stale file");
        quit(b, at(Player.class, id, "Owner", null));
        checkBreak(b, counts, newBed, visitor, null, "cleared spawn on quit");
        UUID first = UUID.randomUUID();
        quit(b, at(Player.class, first, "First", now));
        checkBreak(b, counts, newBed, visitor, "First", "first bed and quit before timer");
        quit(b, at(Player.class, first, "First", null));

        b.refreshHomes();
        pending.removeFirst().run();
        Player guest = at(Player.class, UUID.randomUUID(), "Guest", old);
        online.add(guest);
        checkBreak(b, counts, oldBed, guest, null, "guest now shares the bed: no line for the guest");
        checkBreak(b, counts, oldBed, visitor, null, "guest now shares the bed: no single owner");
        online.set(0, at(Player.class, guest.getUniqueId(), "Guest", null));
        online.add(owner);
        checkBreak(b, counts, newBed, visitor, "Owner", "online move seconds ago: new bed named");
        checkBreak(b, counts, oldBed, visitor, null, "online move seconds ago: old bed unused");
        online.set(1, at(Player.class, id, "Returned", old));
        b.onBed(new PlayerBedEnterEvent(visitor, oldBed, PlayerBedEnterEvent.BedEnterResult.OK));
        t(counts.equals(Map.of("slept_in_bed\tVisitor\tReturned\t", 1L)), "entry sees an online move back " + counts);
        counts.clear();
        t(logged.isEmpty(), "bed handlers completed without errors " + logged);

        Map<String, Function<Object[], Object>> bad = Map.of("getName", a -> "Broken", "getUniqueId", a -> guest.getUniqueId(),
                "getRespawnLocation", a -> { throw new IllegalStateException("unreadable spawn"); });
        online.set(0, fake(Player.class, bad));
        online.set(1, owner);
        b.onBreak(new BlockBreakEvent(fake(Block.class, Map.of("getType", a -> Material.STONE)), visitor));
        t(logged.isEmpty(), "breaking stone reads no spawn points " + logged);
        checkBreak(b, counts, newBed, visitor, "Owner", "unreadable player does not block a later online move");
        online.clear();
        saved.set(0, at(OfflinePlayer.class, id, "Renamed", old));
        saved.add(0, fake(OfflinePlayer.class, bad));
        b.refreshHomes();
        pending.forEach(Runnable::run);
        checkBreak(b, counts, oldBed, visitor, "Renamed", "unreadable saved player does not block the next one");
    }

    static Block bed(World world, Bed.Part part, BlockFace facing) {
        return bed(world, part, facing, 100);
    }

    static Block bed(World world, Bed.Part part, BlockFace facing, int headX) {
        int x = part == Bed.Part.FOOT && facing == BlockFace.EAST ? headX - 1 : headX;
        int z = part == Bed.Part.FOOT && facing == BlockFace.NORTH ? 101 : 100;
        Bed data = fake(Bed.class, Map.of("getPart", a -> part, "getFacing", a -> facing));
        return fake(Block.class, Map.of("getWorld", a -> world, "getBlockData", a -> data,
                "getX", a -> x, "getY", a -> 64, "getZ", a -> z, "getLocation", a -> new Location(world, x, 64, z)));
    }

    static <T extends Projectile> T shot(Class<T> c, EntityType type, Player by) {
        return fake(c, Map.of("getShooter", a -> by, "getType", a -> type));
    }

    /** A hit for raw damage that armor takes down to the final damage (the event's only constructors left take modifiers). */
    @SuppressWarnings("deprecation")
    static EntityDamageByEntityEvent hit(Projectile p, Player victim, double raw, double fin) {
        Map<DamageModifier, Double> mods = new java.util.EnumMap<>(Map.of(DamageModifier.BASE, raw, DamageModifier.ARMOR, fin - raw));
        Map<DamageModifier, com.google.common.base.Function<Double, Double>> fns = new java.util.EnumMap<>(DamageModifier.class);
        for (DamageModifier k : mods.keySet()) fns.put(k, d -> 0.0);
        return new EntityDamageByEntityEvent(p, victim, DamageCause.PROJECTILE, fake(org.bukkit.damage.DamageSource.class, Map.of()), mods, fns, false);
    }

    static void set(Object o, String f, Object v) throws Exception {
        Field fd = Blotter.class.getDeclaredField(f);
        fd.setAccessible(true);
        try {
            fd.set(o, v);
        } catch (IllegalAccessException e) {   // final field: write it the Unsafe way
            Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
            uf.setAccessible(true);
            Object u = uf.get(null);
            long off = (long) u.getClass().getMethod("objectFieldOffset", Field.class).invoke(u, fd);
            u.getClass().getMethod("putObject", Object.class, long.class, Object.class).invoke(u, o, off, v);
        }
    }
}
