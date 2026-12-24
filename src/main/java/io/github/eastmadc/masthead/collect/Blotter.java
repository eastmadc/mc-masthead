package io.github.eastmadc.masthead.collect;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.DoubleChest;
import org.bukkit.block.TileState;
import org.bukkit.block.data.type.Bed;
import org.bukkit.entity.AnimalTamer;
import org.bukkit.entity.Egg;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HumanEntity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Snowball;
import org.bukkit.entity.Tameable;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityMountEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerLeashEntityEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerBedEnterEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerFishEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BundleMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * The Police Blotter: counts what players do to EACH OTHER or each other's stuff, for the newspaper.
 * Records names, counts and item types only. Coordinates are used in memory to work out whose bed it is, never saved.
 * An owner is named only when it is known: a container's placed_by stamp, or a bed someone's spawn point is on. Being near
 * someone's spawn point proves nothing (families share houses and beds), so it never makes a place "theirs".
 * Every handler is MONITOR + ignoreCancelled (we only watch, never change the game) and wrapped so it can't break gameplay.
 * Output: plugins/Masthead/blotter/YYYY-MM-DD.jsonl, one aggregated line per (what, who, whom, detail) per minute.
 */
public final class Blotter implements Listener {
    public static final int KEEP_DAYS = 14;

    private final org.bukkit.plugin.Plugin plugin;
    private final NamespacedKey ownerKey;
    private final Map<String, Long> counts = new LinkedHashMap<>();            // "kind\ta\tb\tdetail" -> n
    private final Map<UUID, Location> homes = new HashMap<>();                 // player -> respawn point (memory only)
    private final Map<UUID, String> names = new HashMap<>();
    private Set<UUID> readLive;   // main thread only: players seen since the current file scan began
    private final Map<UUID, Snapshot> open = new HashMap<>();                  // viewer -> container contents when opened
    private final List<BukkitTask> timers;

    /**
     * others: whose things are in it; left, right: who placed which half (the same name unless two players' chests joined;
     * the viewer for a half without a stamp);
     * before: what each of them had in it; own: what the viewer had on them, kept up to date with what they pick up and
     * throw away; last, handled: what they had on them at their last click, and how much went through their hands since.
     */
    record Snapshot(Set<String> others, String left, String right, Map<String, Map<Material, Integer>> before, Map<Material, Integer> own,
                    Map<Material, Integer> last, Map<Material, Integer> handled, Inventory inv) {}

    public Blotter(org.bukkit.plugin.Plugin plugin) {
        this.plugin = plugin;
        this.ownerKey = new NamespacedKey(plugin, "placed_by");
        refreshOnline();
        refreshHomes();
        timers = List.of(Bukkit.getScheduler().runTaskTimer(plugin, this::refreshOnline, 20L * 60 * 5, 20L * 60 * 5),
                Bukkit.getScheduler().runTaskTimer(plugin, this::flush, 20L * 60, 20L * 60));
    }

    /** features.blotter was switched off by a reload: records nothing more; what was counted until now is still written. */
    public void stop() {
        HandlerList.unregisterAll(this);
        timers.forEach(BukkitTask::cancel);
        flush();
    }

    // ------------------------------------------------------------ bookkeeping
    void add(String kind, String a, String b, String detail, long n) {
        if (a == null || b == null || a.equals(b) || n <= 0) return;
        counts.merge(kind + "\t" + a + "\t" + b + "\t" + (detail == null ? "" : detail), n, Long::sum);
    }

    /** Write this minute's counts to today's file (runs on the main thread; the file is tiny). */
    public void flush() {
        if (counts.isEmpty()) return;
        File dir = new File(plugin.getDataFolder(), "blotter");
        try { io.github.eastmadc.masthead.pipeline.Housekeeping.createPrivateDirs(dir.toPath()); } catch (IOException e) { return; }
        long t = System.currentTimeMillis() / 1000;
        try (Writer w = new FileWriter(new File(dir, LocalDate.now() + ".jsonl"), StandardCharsets.UTF_8, true)) {
            for (Map.Entry<String, Long> e : counts.entrySet()) {
                String[] p = e.getKey().split("\t", -1);
                w.write("{\"t\":" + t + ",\"k\":" + q(p[0]) + ",\"a\":" + q(p[1]) + ",\"b\":" + q(p[2]) + ",\"x\":" + q(p[3]) + ",\"n\":" + e.getValue() + "}\n");
            }
            counts.clear();
        } catch (IOException ex) {
            plugin.getLogger().warning("blotter write failed: " + ex);
        }
        File[] old = dir.listFiles((d, n) -> n.endsWith(".jsonl") && n.compareTo(LocalDate.now().minusDays(KEEP_DAYS) + ".jsonl") < 0);
        if (old != null) for (File f : old) f.delete();
    }

    private static String q(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') b.append('\\').append(c);
            else if (c < 0x20) b.append(' ');
            else b.append(c);
        }
        return b.append('"').toString();
    }

    /** Main thread, from memory only (no chunk loads, no files). Also checked at each bed event. */
    private void refreshOnline() {
        try {
            for (Player p : Bukkit.getOnlinePlayers()) refreshPlayer(p);
        } catch (RuntimeException | LinkageError e) {
            plugin.getLogger().warning("blotter: could not read spawn points: " + e);
        }
    }

    private void refreshPlayer(Player p) {
        UUID id = null;
        try {
            id = p.getUniqueId();
            if (readLive != null) readLive.add(id);   // even a confirmed or cleared point beats an older file
            names.put(id, p.getName());
            setHome(id, p.getRespawnLocation(false));
        } catch (RuntimeException | LinkageError e) {
            if (id != null) homes.remove(id);   // no longer safe to name the old owner
            plugin.getLogger().fine("blotter: could not read spawn point: " + e);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onQuit(PlayerQuitEvent ev) {
        refreshPlayer(ev.getPlayer());
    }

    /**
     * Every player's saved spawn point. An offline player's comes from their data file, so it is read on a background
     * thread, and never loads a chunk (getRespawnLocation(false)). Once at start-up and once per edition.
     */
    public void refreshHomes() {
        Set<UUID> live = new HashSet<>();
        readLive = live;
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            Map<UUID, String> n = new HashMap<>();
            Map<UUID, Location> h = new HashMap<>();
            try {
                for (OfflinePlayer op : Bukkit.getOfflinePlayers()) {
                    if (op instanceof Player) continue;   // online players: refreshOnline
                    try {
                        String name = op.getName();
                        if (name == null) continue;
                        UUID id = op.getUniqueId();
                        n.put(id, name);
                        Location l = op.getRespawnLocation(false);
                        if (l != null) h.put(id, l.clone());
                    } catch (RuntimeException | LinkageError e) {
                        plugin.getLogger().fine("blotter: could not read saved spawn point: " + e);
                    }
                }
            } catch (RuntimeException | LinkageError e) {
                plugin.getLogger().warning("blotter: could not read spawn points: " + e);
            }
            Bukkit.getScheduler().runTask(plugin, () -> {   // the maps are main-thread only
                if (readLive != live) return;   // a newer scan superseded this one
                readLive = null;
                for (Map.Entry<UUID, String> e : n.entrySet()) {
                    if (live.contains(e.getKey()) || Bukkit.getPlayer(e.getKey()) != null) continue;
                    names.put(e.getKey(), e.getValue());
                    setHome(e.getKey(), h.get(e.getKey()));
                }
                refreshOnline();
            });
        });
    }

    private void setHome(UUID id, Location l) {
        if (l != null && l.getWorld() != null) homes.put(id, l); else homes.remove(id);
    }

    /** Paper saves the head block as the spawn point. A shared bed has no single owner to name. */
    private String bedOwner(Block bed) {
        if (!(bed.getBlockData() instanceof Bed data)) return null;
        refreshOnline();
        BlockFace toHead = data.getPart() == Bed.Part.FOOT ? data.getFacing() : BlockFace.SELF;
        int x = bed.getX() + toHead.getModX(), z = bed.getZ() + toHead.getModZ();
        UUID owner = null;
        for (Map.Entry<UUID, Location> h : homes.entrySet()) {
            Location l = h.getValue();
            if (l.getBlockX() != x || l.getBlockY() != bed.getY() || l.getBlockZ() != z || !bed.getWorld().equals(l.getWorld())) continue;
            if (owner != null) return null;
            owner = h.getKey();
        }
        return owner == null ? null : names.get(owner);
    }

    private String placedBy(BlockState st) {
        if (st instanceof TileState ts) {
            String id = ts.getPersistentDataContainer().get(ownerKey, PersistentDataType.STRING);
            if (id != null) {
                try {
                    UUID by = UUID.fromString(id);
                    String name = names.get(by);
                    Player p = name == null ? Bukkit.getPlayer(by) : null;   // joined for the first time since the last refresh
                    return p == null ? name : p.getName();
                } catch (IllegalArgumentException ignored) { }
            }
        }
        return null;
    }

    private static String nice(Material m) { return m.getKey().getKey(); }
    private static String nice(Entity e) { return e.getType().getKey().getKey(); }

    private interface Body { void run() throws Exception; }
    private void safe(Body b) {
        try { b.run(); } catch (Exception e) { plugin.getLogger().fine("blotter: " + e); }
    }

    // ------------------------------------------------------------ player vs player
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onProjectile(ProjectileHitEvent ev) {
        safe(() -> {
            Projectile pr = ev.getEntity();
            if (pr.getShooter() instanceof Player a && ev.getHitEntity() instanceof Player b) {
                if (pr instanceof Egg) add("egged", a.getName(), b.getName(), null, 1);
                else if (pr instanceof Snowball) add("snowballed", a.getName(), b.getName(), null, 1);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onFish(PlayerFishEvent ev) {
        safe(() -> {
            if (ev.getState() == PlayerFishEvent.State.CAUGHT_ENTITY && ev.getCaught() instanceof Player b)
                add("reeled_in", ev.getPlayer().getName(), b.getName(), null, 1);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHit(EntityDamageByEntityEvent ev) {
        safe(() -> {
            if (ev.getDamager() instanceof Player a && ev.getEntity() instanceof Player b) {
                ItemStack hand = a.getInventory().getItemInMainHand();
                add("bonked", a.getName(), b.getName(), hand.getType().isAir() ? "fist" : nice(hand.getType()), 1);
            } else if (ev.getDamager() instanceof Player a && ev.getEntity() instanceof Tameable t && t.isTamed()
                    && t.getOwner() instanceof AnimalTamer o && o.getName() != null && !o.getUniqueId().equals(a.getUniqueId())) {
                add("hit_pet", a.getName(), o.getName(), nice(t), 1);
            } else if (ev.getDamager() instanceof Projectile p && !(p instanceof Egg || p instanceof Snowball) && p.getShooter() instanceof Player a
                    && ev.getEntity() instanceof Player b && ev.getFinalDamage() > 0) {   // eggs and snowballs are their own kinds; a shot that did no harm is no news
                add("bonked", a.getName(), b.getName(), nice(p), 1);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDeath(EntityDeathEvent ev) {
        safe(() -> {
            if (ev.getEntity() instanceof Tameable t && t.isTamed() && t.getOwner() instanceof AnimalTamer o && o.getName() != null) {
                Player a = ev.getEntity().getKiller();
                if (a != null && !a.getUniqueId().equals(o.getUniqueId())) add("killed_pet", a.getName(), o.getName(), nice(t), 1);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMount(EntityMountEvent ev) {
        safe(() -> {
            if (ev.getEntity() instanceof Player a && ev.getMount() instanceof Tameable h && h.isTamed()
                    && h.getOwner() instanceof AnimalTamer o && o.getName() != null && !o.getUniqueId().equals(a.getUniqueId()))
                add("rode_horse", a.getName(), o.getName(), nice(h), 1);
        });
    }

    /** A leash on someone else's tamed animal: the owner is the game's own (Tameable.getOwner), never a guess. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onLeash(PlayerLeashEntityEvent ev) {
        safe(() -> {
            Player a = ev.getPlayer();
            if (a != null && ev.getEntity() instanceof Tameable t && t.isTamed() && t.getOwner() instanceof AnimalTamer o && o.getName() != null
                    && !o.getUniqueId().equals(a.getUniqueId()))
                add("leashed_pet", a.getName(), o.getName(), nice(t), 1);
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBed(PlayerBedEnterEvent ev) {
        safe(() -> {
            if (ev.getBedEnterResult() != PlayerBedEnterEvent.BedEnterResult.OK) return;
            String owner = bedOwner(ev.getBed());
            if (owner != null) add("slept_in_bed", ev.getPlayer().getName(), owner, null, 1);
        });
    }

    // ------------------------------------------------------------ their stuff
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent ev) {
        safe(() -> {
            Block b = ev.getBlockPlaced();
            Player a = ev.getPlayer();
            if (b.getState() instanceof Container) {   // stamp new containers with who placed them (next tick, once the block exists)
                String id = a.getUniqueId().toString();
                Bukkit.getScheduler().runTask(plugin, () -> safe(() -> {
                    if (b.getState() instanceof TileState ts) {
                        ts.getPersistentDataContainer().set(ownerKey, PersistentDataType.STRING, id);
                        ts.update(false, false);
                    }
                }));
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent ev) {
        safe(() -> {
            Block b = ev.getBlock();
            String a = ev.getPlayer().getName();
            String sleeper = bedOwner(b);
            if (sleeper != null) { add("broke_bed", a, sleeper, null, 1); return; }
            BlockState st = b.getState();
            if (st instanceof Container) {
                String owner = placedBy(st);
                if (owner != null) add("broke_container", a, owner, nice(b.getType()), 1);
            }
        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent ev) {
        safe(() -> {
            if (!(ev.getPlayer() instanceof Player a)) return;
            Inventory inv = ev.getInventory();
            InventoryHolder h = inv.getHolder(false);
            BlockState st = null, st2 = null;
            if (h instanceof DoubleChest dc) {
                st = dc.getLeftSide(false) instanceof Chest c ? c : null;
                st2 = dc.getRightSide(false) instanceof Chest c ? c : null;
            } else if (h instanceof Container c) st = c;
            if (st == null) return;   // not a block container (ender chests, villagers, minecarts... are ignored)
            String me = a.getName(), left = placedBy(st), right = st2 == null ? left : placedBy(st2);
            if (left == null && right == null) return;   // no stamp: whose it is is not known, so no line
            // one half without a stamp may be the viewer's own (a chest from before Masthead), so it counts as theirs: no line
            // about it, none for opening the chest, and what they take from it is never put down to the other half's owner
            if (left == null) left = me;
            if (right == null) right = me;
            Set<String> others = new LinkedHashSet<>();
            for (String o : new String[]{left, right}) if (!o.equals(me) && !farmPart(st, o) && !farmPart(st2, o)) others.add(o);
            boolean shared = left.equals(me) || right.equals(me);
            // their own hopper fills both halves of a chest they share, so what they take from the other half can be theirs
            if (others.isEmpty() || shared && (farmPart(st, me) || farmPart(st2, me))) return;
            Map<Material, Integer> own = carried(a, a.getItemOnCursor());
            open.put(a.getUniqueId(), new Snapshot(others, left, right, halves(inv, left, right), own, new HashMap<>(own), new HashMap<>(), inv));
            if (!shared) for (String o : others) add("opened_container", me, o, nice(st.getType()), 1);   // going to one's own half is no news
        });
    }

    /** From the ground, not from the container (someone else may have thrown it to them). */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent ev) {
        safe(() -> ground(ev.getEntity(), ev.getItem(), 1));
    }

    /** Thrown away, not put in the container. Thrown straight out of it, it still counts as taken. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent ev) {
        safe(() -> ground(ev.getPlayer(), ev.getItemDrop(), -1));
    }

    private void ground(Entity who, Item item, int sign) {
        Snapshot s = open.get(who.getUniqueId());
        if (s == null) return;
        count(s.own(), item.getItemStack(), sign);
        count(s.last(), item.getItemStack(), sign);   // so handled() sees what was thrown straight out of the chest
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onClick(InventoryClickEvent ev) {
        safe(() -> handled(ev.getWhoClicked(), ev.getWhoClicked().getItemOnCursor()));
    }

    /** The cursor is already empty when this event comes, and the slots are not filled yet. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrag(InventoryDragEvent ev) {
        safe(() -> handled(ev.getWhoClicked(), ev.getOldCursor()));
    }

    /** Between two clicks: what came to the viewer or left them. Every item they move inside the chest goes through their cursor or slots. */
    private void handled(HumanEntity who, ItemStack cursor) {
        Snapshot s = open.get(who.getUniqueId());
        if (s == null || !s.before().containsKey(who.getName())) return;   // only for a chest they share
        Map<Material, Integer> now = carried(who, cursor);
        for (Material m : union(s.last(), now)) s.handled().merge(m, Math.abs(change(s.last(), now, m)), Integer::sum);
        s.last().clear();
        s.last().putAll(now);
    }

    /**
     * Hoppers and other players move items too while a container is open. So a line counts only what both sides show: the
     * container lost it and this player gained it ("took"), or the other way round ("left"). In a double chest of two
     * owners only the other owner's half is "the container"; the player's own half counts with what they have on them, as
     * far as it went through their hands. When the halves of two other owners both changed and together by more than this
     * player moved, whose items they moved is not known: no line.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent ev) {
        safe(() -> {
            handled(ev.getPlayer(), ev.getPlayer().getItemOnCursor());
            Snapshot s = open.remove(ev.getPlayer().getUniqueId());
            if (s == null || s.inv() != ev.getInventory()) return;
            Map<String, Map<Material, Integer>> after = halves(ev.getInventory(), s.left(), s.right());
            Map<Material, Integer> own = carried(ev.getPlayer(), ev.getPlayer().getItemOnCursor()), gained = new HashMap<>();
            String a = ev.getPlayer().getName();
            for (Material m : union(s.own(), own)) gained.put(m, change(s.own(), own, m));
            if (after.containsKey(a)) for (Material m : union(s.before().get(a), after.get(a))) {
                int most = s.handled().getOrDefault(m, 0);
                gained.merge(m, Math.clamp(change(s.before().get(a), after.get(a), m), -most, most), Integer::sum);
            }
            gained.forEach((m, got) -> {
                int moved = Math.abs(got), all = 0;
                Map<String, Integer> whose = new LinkedHashMap<>();   // owner -> how much their half changed the other way
                for (String o : s.others()) {
                    int n = -Integer.signum(got) * change(s.before().get(o), after.get(o), m);
                    if (n > 0) { whose.put(o, n); all += n; }
                }
                if (whose.size() > 1 && all > moved) return;
                whose.forEach((o, n) -> add(got > 0 ? "took_from" : "left_in", a, o, nice(m), Math.min(n, moved)));
            });
        });
    }

    private static final org.bukkit.block.BlockFace[] FEEDS = {org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.NORTH,
            org.bukkit.block.BlockFace.SOUTH, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.WEST};

    /**
     * A hopper, or a container a hopper feeds: a farm's or machine's output, so taking from it is using the farm, not news.
     * A feeding hopper counts only if the owner placed it (or nobody known did): someone else's hopper can't hide a theft.
     */
    boolean farmPart(BlockState st, String owner) {
        Block b = st == null ? null : st.getBlock();
        if (b == null) return false;
        if (b.getType() == Material.HOPPER) return true;
        for (org.bukkit.block.BlockFace f : FEEDS) {
            Block n = b.getRelative(f);
            if (n.getType() == Material.HOPPER && n.getBlockData() instanceof org.bukkit.block.data.Directional d
                    && d.getFacing() == f.getOppositeFace()) {
                String by = placedBy(n.getState());
                if (by == null || by.equals(owner)) return true;
            }
        }
        return false;
    }

    /** What each owner has in the container: a double chest's left half comes first. */
    private static Map<String, Map<Material, Integer>> halves(Inventory inv, String left, String right) {
        Map<String, Map<Material, Integer>> m = new HashMap<>();
        m.put(left, new HashMap<>());
        m.put(right, new HashMap<>());
        ItemStack[] all = inv.getContents();
        for (int i = 0; i < all.length; i++) count(m.get(i * 2 < all.length ? left : right), all[i], 1);
        return m;
    }

    /** Everything a player has on them, with armor, off hand and the item on the cursor. */
    private static Map<Material, Integer> carried(HumanEntity p, ItemStack cursor) {
        Map<Material, Integer> m = new HashMap<>();
        for (ItemStack it : p.getInventory().getContents()) count(m, it, 1);
        count(m, cursor, 1);
        return m;
    }

    /** A bundle counts with what is in it: items go in and out of it with a click. */
    private static void count(Map<Material, Integer> m, ItemStack it, int sign) {
        if (it == null || it.getType().isAir()) return;
        m.merge(it.getType(), sign * it.getAmount(), Integer::sum);
        if (it.getType().name().endsWith("BUNDLE") && it.getItemMeta() instanceof BundleMeta b)   // the name first: reading every item's meta is slow
            for (ItemStack in : b.getItems()) count(m, in, sign);
    }

    private static int change(Map<Material, Integer> before, Map<Material, Integer> after, Material m) {
        return after.getOrDefault(m, 0) - before.getOrDefault(m, 0);
    }

    private static List<Material> union(Map<Material, Integer> a, Map<Material, Integer> b) {
        List<Material> out = new ArrayList<>(a.keySet());
        for (Material m : b.keySet()) if (!a.containsKey(m)) out.add(m);
        return out;
    }
}
