package io.github.eastmadc.masthead.content;

import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import java.util.zip.ZipFile;

/**
 * J1(e2) release tool: every org.bukkit, io.papermc and net.kyori class, field and method that the built classes name
 * (an inherited one too, which javac names on the plugin's own class) must exist in the given server jars, or the plugin
 * dies at load with a NoSuchMethodError or NoClassDefFoundError.
 * Reads class files only (nothing is loaded or run), so it works on any server's libraries/ folder.
 * Usage: LinkCheck &lt;classes dir&gt; &lt;jar or folder of jars&gt;... ; exit 1 on any problem.
 * Kept free of other project classes so boot-check.sh can run it straight from source.
 */
public final class LinkCheck {
    static final List<String> CHECKED = List.of("org/bukkit/", "io/papermc/", "net/kyori/");
    // Paper's Commodore renames these in a plugin at load (RENAMES, and Slime for api-version older than 26.2), so a
    // match in the jar says nothing about what runs: instanceof Slime also matches magma and sulfur cubes on 26.4.
    // shortcut: copied from Paper 26.4-53's Commodore.class; copy it again at each new version (DESIGN.md, Adding a Minecraft version, step 5)
    static final Map<String, String> REWRITTEN = Map.of(
            "org/bukkit/entity/Slime", "org/bukkit/entity/AbstractCubeMob",
            "org/bukkit/entity/TextDisplay$TextAligment", "org/bukkit/entity/TextDisplay$TextAlignment",
            "org/spigotmc/event/entity/EntityMountEvent", "org/bukkit/event/entity/EntityMountEvent",
            "org/spigotmc/event/entity/EntityDismountEvent", "org/bukkit/event/entity/EntityDismountEvent",
            "org/bukkit/block/data/type/Crafter$Orientation", "org/bukkit/block/Orientation",
            "org/bukkit/block/data/type/Jigsaw$Orientation", "org/bukkit/block/Orientation",
            "org/bukkit/block/data/type/MossyCarpet$Height", "org/bukkit/block/data/type/Wall$Height",
            "org/bukkit/block/data/type/PinkPetals", "org/bukkit/block/data/type/FlowerBed",
            "org/bukkit/block/data/type/PointedDripstone", "org/bukkit/block/data/type/Speleothem",
            "org/bukkit/block/data/type/PointedDripstone$Thickness", "org/bukkit/block/data/type/Speleothem$Thickness");
    private static final Pattern DESC_CLASS = Pattern.compile("L([A-Za-z0-9_/$]+)[;<]");

    public record Result(int checked, List<String> problems) { }

    public static void main(String[] args) throws IOException {
        if (args.length < 2) { System.err.println("Usage: LinkCheck <classes dir> <jar or folder of jars>..."); System.exit(2); }
        List<Path> jars = new ArrayList<>();
        for (int i = 1; i < args.length; i++) jars.add(Path.of(args[i]));
        Result r = check(Path.of(args[0]), jars);
        r.problems().forEach(System.out::println);
        System.out.println("LinkCheck: " + r.checked() + " org.bukkit, io.papermc and net.kyori references checked, " + r.problems().size() + " problem(s)");
        System.exit(r.problems().isEmpty() ? 0 : 1);
    }

    public static Result check(Path classes, List<Path> jarsOrDirs) throws IOException {
        Set<String> problems = new TreeSet<>();
        Map<String, String> needs = new LinkedHashMap<>();   // class "a/B" or member "a/B.name desc" -> first class that names it
        Map<String, Cls> own = new LinkedHashMap<>();
        try (Stream<Path> s = Files.walk(classes)) {
            for (Path p : s.filter(p -> p.toString().endsWith(".class")).sorted().toList()) { Cls c = Cls.parse(Files.readAllBytes(p)); own.put(c.name, c); }
        }
        if (own.isEmpty()) problems.add("no classes under " + classes);
        for (Cls c : own.values()) {
            String from = c.name.replace('/', '.');
            for (int i = 1; i < c.tag.length; i++) {
                switch (c.tag[i]) {
                    case 7 -> need(needs, problems, element(c.utf[c.a[i]]), from);
                    case 1 -> { Matcher m = DESC_CLASS.matcher(c.utf[i]); while (m.find()) need(needs, problems, m.group(1), from); }
                    case 9, 10, 11 -> {
                        String owner = c.utf[c.a[c.a[i]]], member = c.utf[c.a[c.b[i]]] + " " + c.utf[c.b[c.b[i]]];
                        if (!owner.startsWith("[") && (checked(owner) || inherited(owner, member, own))) needs.putIfAbsent(owner + "." + member, from);
                    }
                    default -> { }
                }
            }
        }
        try (Jars jars = new Jars(jarsOrDirs, own)) {
            for (var e : needs.entrySet()) {
                String n = e.getKey();
                int dot = n.indexOf('.');
                boolean ok = dot < 0 ? jars.cls(n) != null : jars.has(n.substring(0, dot), n.substring(dot + 1), new HashSet<>());
                if (!ok) problems.add("missing " + (dot < 0 ? n : n.substring(0, dot)).replace('/', '.') + (dot < 0 ? "" : n.substring(dot)) + " (" + e.getValue() + ")");
            }
        }
        return new Result(needs.size(), new ArrayList<>(problems));
    }

    /** J1(a): every string constant in the built classes (a text block is one constant). */
    static List<String> strings(Path classes) throws IOException {
        List<String> out = new ArrayList<>();
        try (Stream<Path> s = Files.walk(classes)) {
            for (Path p : s.filter(p -> p.toString().endsWith(".class")).sorted().toList()) {
                Cls c = Cls.parse(Files.readAllBytes(p));
                for (int i = 1; i < c.tag.length; i++) if (c.tag[i] == 8) out.add(c.utf[c.a[i]]);
            }
        }
        return out;
    }

    private static void need(Map<String, String> needs, Set<String> problems, String cls, String from) {
        if (cls == null) return;
        String to = REWRITTEN.get(cls);
        if (to != null) problems.add("rewritten by Paper at load: " + cls.replace('/', '.') + " -> " + to.replace('/', '.') + " (" + from + ")");
        if (checked(cls)) needs.putIfAbsent(cls, from);
    }

    /** A member javac names on the plugin's own class that the class does not declare, looked up through a checked supertype. */
    // shortcut: a member from a non-Paper library type the jars lack reads as missing when the class also has a Paper supertype; no class mixes them today
    private static boolean inherited(String owner, String member, Map<String, Cls> own) {
        Cls c = own.get(owner);
        if (c == null || c.members.contains(member)) return false;
        List<String> up = new ArrayList<>(c.ifaces);
        if (c.sup != null) up.add(c.sup);
        for (String s : up) if (checked(s) || inherited(s, member, own)) return true;
        return false;
    }

    private static boolean checked(String cls) {
        for (String p : CHECKED) if (cls.startsWith(p)) return true;
        return false;
    }

    /** "[[Lorg/bukkit/Material;" -> "org/bukkit/Material"; a primitive array -> null. */
    private static String element(String name) {
        if (!name.startsWith("[")) return name;
        String e = name.replaceFirst("^\\[+", "");
        return e.startsWith("L") ? e.substring(1, e.length() - 1) : null;
    }

    /** The plugin's own classes, then the given jars, first match wins as on a class path; JDK classes come from the running JDK. */
    private static final class Jars implements AutoCloseable {
        private final List<ZipFile> zips = new ArrayList<>();
        private final Map<String, ZipFile> where = new HashMap<>();
        private final Map<String, Cls> parsed = new HashMap<>();

        Jars(List<Path> jarsOrDirs, Map<String, Cls> own) throws IOException {
            parsed.putAll(own);
            for (Path p : jarsOrDirs) {
                List<Path> js;
                if (Files.isDirectory(p)) try (Stream<Path> s = Files.walk(p)) { js = s.filter(f -> f.toString().endsWith(".jar")).sorted().toList(); }
                else js = List.of(p);
                for (Path j : js) {
                    ZipFile z = new ZipFile(j.toFile());
                    zips.add(z);
                    z.stream().forEach(en -> {
                        String n = en.getName();
                        if (n.endsWith(".class") && !n.startsWith("META-INF/")) where.putIfAbsent(n.substring(0, n.length() - 6), z);
                    });
                }
            }
        }

        Cls cls(String name) throws IOException {
            if (parsed.containsKey(name)) return parsed.get(name);
            ZipFile z = where.get(name);
            InputStream in = z != null ? z.getInputStream(z.getEntry(name + ".class"))
                    : ClassLoader.getPlatformClassLoader().getResourceAsStream(name + ".class");   // JDK only, never the test class path
            Cls c = null;
            if (in != null) try (in) { c = Cls.parse(in.readAllBytes()); }
            parsed.put(name, c);
            return c;
        }

        /** JVM-style lookup: the class, then its superclasses and superinterfaces. Constructors only in the class itself. */
        boolean has(String owner, String member, Set<String> seen) throws IOException {
            Cls c = cls(owner);
            if (c == null || !seen.add(owner)) return false;
            if (c.members.contains(member)) return true;
            if (member.startsWith("<init> ")) return false;
            if (c.sup != null && has(c.sup, member, seen)) return true;
            for (String i : c.ifaces) if (has(i, member, seen)) return true;
            return false;
        }

        @Override public void close() throws IOException { for (ZipFile z : zips) z.close(); }
    }

    /** The parts of a class file LinkCheck reads: the constant pool, the supertypes and the declared members. */
    private static final class Cls {
        int[] tag, a, b;
        String[] utf;
        String name, sup;
        final List<String> ifaces = new ArrayList<>();
        final Set<String> members = new HashSet<>();   // "name desc"

        static Cls parse(byte[] bytes) throws IOException {
            DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes));
            if (in.readInt() != 0xCAFEBABE) throw new IOException("not a class file");
            in.readUnsignedShort(); in.readUnsignedShort();
            Cls c = new Cls();
            int n = in.readUnsignedShort();
            c.tag = new int[n]; c.a = new int[n]; c.b = new int[n]; c.utf = new String[n];
            for (int i = 1; i < n; i++) {
                int t = c.tag[i] = in.readUnsignedByte();
                switch (t) {
                    case 1 -> c.utf[i] = in.readUTF();
                    case 3, 4 -> in.readInt();
                    case 5, 6 -> { in.readLong(); i++; }
                    case 7, 8, 16, 19, 20 -> c.a[i] = in.readUnsignedShort();
                    case 9, 10, 11, 12, 17, 18 -> { c.a[i] = in.readUnsignedShort(); c.b[i] = in.readUnsignedShort(); }
                    case 15 -> { in.readUnsignedByte(); c.a[i] = in.readUnsignedShort(); }
                    default -> throw new IOException("unknown constant pool tag " + t);
                }
            }
            in.readUnsignedShort();
            c.name = c.utf[c.a[in.readUnsignedShort()]];
            int sup = in.readUnsignedShort();
            c.sup = sup == 0 ? null : c.utf[c.a[sup]];
            for (int k = in.readUnsignedShort(); k > 0; k--) c.ifaces.add(c.utf[c.a[in.readUnsignedShort()]]);
            for (int part = 0; part < 2; part++) {   // fields, then methods
                for (int k = in.readUnsignedShort(); k > 0; k--) {
                    in.readUnsignedShort();
                    c.members.add(c.utf[in.readUnsignedShort()] + " " + c.utf[in.readUnsignedShort()]);
                    for (int at = in.readUnsignedShort(); at > 0; at--) { in.readUnsignedShort(); in.skipNBytes(in.readInt() & 0xFFFFFFFFL); }
                }
            }
            return c;
        }
    }
}
