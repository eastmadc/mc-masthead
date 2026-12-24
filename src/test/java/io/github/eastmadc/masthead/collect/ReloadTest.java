package io.github.eastmadc.masthead.collect;

import io.github.eastmadc.masthead.Masthead;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.damage.DamageSource;
import org.bukkit.entity.Player;
import org.bukkit.entity.Snowball;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileHitEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.PluginDescriptionFile;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.RegisteredListener;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.scheduler.BukkitScheduler;
import org.bukkit.scheduler.BukkitTask;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.logging.Logger;
import java.util.stream.Stream;

/**
 * features.readership and features.blotter take effect at /masthead reload. The real plugin class starts and reloads from a
 * real config.yml; only the server is a stand-in. Its recorders' events are registered in the real HandlerLists.
 */
public final class ReloadTest {
    static int fails;
    static void t(boolean ok, String what) { if (!ok) { fails++; System.out.println("FAIL " + what); } else System.out.println("ok   " + what); }

    record Timer(Runnable run, boolean[] cancelled) {}

    static final List<Timer> timers = new ArrayList<>();
    static final List<Runnable> async = new ArrayList<>();
    static final List<Player> online = new ArrayList<>();
    static final List<String> said = new ArrayList<>();
    static Path data;
    static Masthead plugin;

    public static void main(String[] args) throws Exception {
        data = Files.createTempDirectory("reload");
        BukkitScheduler scheduler = BlotterOwnerTest.fake(BukkitScheduler.class, Map.of(
                "runTaskTimer", a -> {
                    Timer x = new Timer((Runnable) a[1], new boolean[1]);
                    timers.add(x);
                    return BlotterOwnerTest.fake(BukkitTask.class, Map.of("cancel", y -> { x.cancelled()[0] = true; return null; }));
                },
                "runTaskAsynchronously", a -> { async.add((Runnable) a[1]); return null; }));
        PluginManager events = BlotterOwnerTest.fake(PluginManager.class, Map.of("registerEvents", a -> { register((Listener) a[0]); return null; }));
        Server server = BlotterOwnerTest.fake(Server.class, Map.of("getScheduler", a -> scheduler, "getPluginManager", a -> events, "getOnlinePlayers", a -> online,
                "getOfflinePlayers", a -> new OfflinePlayer[0], "getWorlds", a -> List.of(), "getName", a -> "Paper", "getVersion", a -> "test",
                "getMinecraftVersion", a -> "26.4", "getTPS", a -> new double[]{20}));
        field(Bukkit.class, "server").set(null, server);
        plugin = plugin(server);
        CommandSender op = BlotterOwnerTest.fake(CommandSender.class, Map.of("hasPermission", a -> true,
                "sendMessage", a -> { if (a[0] instanceof TextComponent c) said.add(c.content()); return null; }));

        config(true, true, "");
        plugin.onLoad();
        plugin.onEnable();
        async();
        join("Early_1", "203.0.113.1");
        snowball();
        minute();
        async();
        t(ips().contains("203.0.113.1 Early_1") && lines() == 1, "both on: the address and the snowball are recorded: " + ips() + lines());

        // off by reload, while a write with an address in it is still waiting for its thread
        join("Late_1", "203.0.113.2");
        snowball();
        minute();
        config(false, false, "");
        reload(op);
        async();
        t(!Files.exists(data.resolve("ip-players.txt")), "readership off by reload: ip-players.txt is gone and a waiting write does not bring it back: " + ips());
        t(lines() == 2, "blotter off by reload: what was counted before is still written: " + lines());
        join("Off_1", "203.0.113.3");
        snowball();
        minute();
        async();
        t(!ips().contains("203.0.113.3"), "readership off by reload: a later join leaves no address: " + ips());
        t(lines() == 2, "blotter off by reload: nothing more is recorded: " + lines());
        call(new PlayerDeathEvent(player("Off_1", "203.0.113.3"), BlotterOwnerTest.fake(DamageSource.class, Map.of()), new ArrayList<>(), 0,
                Component.text("Off_1 fell"), false));
        minute();
        async();
        String written = files("events");
        t(written.contains("\"k\":\"join\",\"p\":\"Off_1\"") && written.contains("\"k\":\"death\",\"p\":\"Off_1\""), "readership off by reload: joins and deaths are still recorded: " + written);
        t(blotterTimers() == 0, "blotter off by reload: its timers are cancelled: " + blotterTimers());
        t(said.stream().noneMatch(s -> s.contains("Restart")), "the reload asks for no restart: " + said);
        reload(op);
        async();
        t(!Files.exists(data.resolve("ip-players.txt")), "a second reload with both off changes nothing");

        // on by reload, with a player online
        online.add(player("Here_1", "203.0.113.4"));
        config(true, true, "");
        reload(op);
        join("Back_1", "203.0.113.5");
        snowball();
        reload(op);   // an unchanged switch keeps the counts and never records twice
        snowball();
        minute();
        async();
        t(ips().contains("203.0.113.4 Here_1") && ips().contains("203.0.113.5 Back_1") && !ips().contains("203.0.113.1") && !ips().contains("203.0.113.3"),
                "readership on by reload: players online and later joins, none of the deleted ones: " + ips());
        t(lines() == 3 && blotter().endsWith("\"n\":2}\n"), "blotter on by reload: records again, once each: " + blotter());
        t(blotterTimers() == 2, "blotter on by reload: one set of timers: " + blotterTimers());
        t(said.stream().noneMatch(s -> s.contains("Restart")), "still no restart asked for: " + said);

        // off again: now the delete runs before the write that was waiting, and the server once stopped in the middle of a write
        join("Again_1", "203.0.113.6");
        minute();
        Files.writeString(data.resolve("ip-players.txt.new"), "203.0.113.7 Half_1\n");
        config(false, false, "");
        reload(op);
        while (!async.isEmpty()) async.removeLast().run();
        t(!Files.exists(data.resolve("ip-players.txt")), "the delete ran first: the waiting write does not bring the addresses back: " + ips());
        t(!Files.exists(data.resolve("ip-players.txt.new")), "a half-written ip-players.txt.new goes too");

        // the extra command names are still read only at start-up
        config(true, true, "commands:\n  news: [daily]\n");
        reload(op);
        t(said.contains("Restart the server for these changes to take effect: commands."), "a new command name still asks for a restart: " + said);
        plugin.onDisable();

        if (fails > 0) { System.out.println(fails + " failed"); System.exit(1); }
        System.out.println("ReloadTest: ok");
        System.exit(0);
    }

    static void config(boolean readership, boolean blotter, String more) throws Exception {
        Files.writeString(data.resolve("config.yml"), "web:\n  mode: \"off\"\nfeatures:\n  construction: false\n  readership: " + readership + "\n  blotter: " + blotter + "\n" + more);
    }

    static void reload(CommandSender op) {
        plugin.onCommand(op, new Command("masthead") {
            @Override public boolean execute(CommandSender s, String label, String[] args) { return true; }
        }, "masthead", new String[]{"reload"});
    }

    /** The recorders' own timers (not the edition check). */
    static void minute() {
        for (Timer x : List.copyOf(timers)) if (!x.cancelled()[0] && x.run().getClass().getName().contains(".collect.")) x.run().run();
    }

    static long blotterTimers() {
        return timers.stream().filter(x -> !x.cancelled()[0] && x.run().getClass().getName().contains(".collect.Blotter")).count();
    }

    static void async() {
        while (!async.isEmpty()) async.removeFirst().run();
    }

    static String ips() throws Exception {
        Path f = data.resolve("ip-players.txt");
        return Files.exists(f) ? Files.readString(f) : "";
    }

    static String blotter() throws Exception { return files("blotter"); }

    static String files(String dir) throws Exception {
        StringBuilder b = new StringBuilder();
        if (Files.isDirectory(data.resolve(dir))) try (Stream<Path> fs = Files.list(data.resolve(dir))) { for (Path f : fs.sorted().toList()) b.append(Files.readString(f)); }
        return b.toString();
    }

    static long lines() throws Exception { return blotter().lines().count(); }

    static Player player(String name, String address) throws Exception {
        InetSocketAddress a = new InetSocketAddress(InetAddress.getByName(address), 5);
        UUID id = UUID.randomUUID();
        return BlotterOwnerTest.fake(Player.class, Map.of("getName", x -> name, "getUniqueId", x -> id, "getAddress", x -> a));
    }

    static void join(String name, String address) throws Exception {
        call(new PlayerJoinEvent(player(name, address), (Component) null));
    }

    static void snowball() throws Exception {
        Player a = player("Thrower", "203.0.113.8"), b = player("Target", "203.0.113.9");
        call(new ProjectileHitEvent(BlotterOwnerTest.shot(Snowball.class, org.bukkit.entity.EntityType.SNOWBALL, a), b, null, null));
    }

    static void call(Event e) throws Exception {
        for (RegisteredListener r : e.getHandlers().getRegisteredListeners()) r.callEvent(e);
    }

    /** What the server's plugin manager does, for the two recorders only. */
    static void register(Listener l) {
        if (!(l instanceof Recorder || l instanceof Blotter)) return;
        for (Method m : l.getClass().getMethods()) {
            EventHandler h = m.getAnnotation(EventHandler.class);
            if (h == null) continue;
            Class<?> type = m.getParameterTypes()[0];
            try {
                ((HandlerList) type.getMethod("getHandlerList").invoke(null)).register(new RegisteredListener(l, (x, e) -> {
                    try { if (type.isInstance(e)) m.invoke(x, e); }
                    catch (IllegalAccessException | InvocationTargetException ex) { throw new org.bukkit.event.EventException(ex); }
                }, h.priority(), plugin, h.ignoreCancelled()));
            } catch (ReflectiveOperationException ex) { throw new IllegalStateException(ex); }
        }
    }

    /** The plugin without its constructor (which needs the server's plugin class loader), with what that would have set. */
    static Masthead plugin(Server server) throws Exception {
        Object unsafe = field(Class.forName("sun.misc.Unsafe"), "theUnsafe").get(null);
        Masthead p = (Masthead) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, Masthead.class);
        PluginDescriptionFile about = new PluginDescriptionFile("Masthead", "test", Masthead.class.getName());
        Map<String, Object> set = new HashMap<>(Map.of("server", server, "dataFolder", data.toFile(), "configFile", data.resolve("config.yml").toFile(),
                "classLoader", ReloadTest.class.getClassLoader(), "description", about, "pluginMeta", about, "logger", Logger.getLogger("reload")));
        for (Map.Entry<String, Object> e : set.entrySet()) field(JavaPlugin.class, e.getKey()).set(p, e.getValue());
        field(Masthead.class, "configProblems").set(p, new ArrayList<String>());
        field(Masthead.class, "running").set(p, new AtomicBoolean());
        return p;
    }

    static Field field(Class<?> c, String name) throws Exception {
        Field f = c.getDeclaredField(name);
        f.setAccessible(true);
        return f;
    }
}
