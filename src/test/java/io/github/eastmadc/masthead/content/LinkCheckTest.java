package io.github.eastmadc.masthead.content;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import javax.tools.ToolProvider;

/** J1(e2): LinkCheck finds members that are gone, follows inherited members (also those javac names on the plugin's own class) and flags Commodore's renames. */
public final class LinkCheckTest {
    public static void main(String[] args) throws Exception {
        List<Path> lib;
        try (Stream<Path> s = Files.list(Path.of("lib/compile"))) { lib = s.filter(p -> p.toString().endsWith(".jar")).sorted().toList(); }

        LinkCheck.Result built = LinkCheck.check(Path.of("build/classes"), lib);
        if (!built.problems().isEmpty() || built.checked() < 100)
            throw new AssertionError("the plugin as built should link against what it compiles with: " + built);

        Path tmp = Files.createTempDirectory("linkcheck");
        Path src = tmp.resolve("Probe.java"), out = tmp.resolve("classes");
        Files.writeString(src, """
                public class Probe {
                    static Object run(org.bukkit.entity.Player p, org.bukkit.entity.Entity e) {
                        p.sendMessage(net.kyori.adventure.text.Component.text("x"));   // declared on Adventure's Audience
                        return org.bukkit.Material.STONE.name() + org.bukkit.Bukkit.getServer() + (e instanceof org.bukkit.entity.Slime);   // name() is Enum's
                    }
                    static boolean zombie(Object e) { return e instanceof org.bukkit.entity.Zombie; }   // a class named nowhere but here
                }
                class Plug extends org.bukkit.plugin.java.JavaPlugin {
                    Object server() { return getServer(); }   // javac names it Plug.getServer
                }
                """);
        String cp = String.join(java.io.File.pathSeparator, lib.stream().map(Path::toString).toList());
        javac("-d", out.toString(), "-cp", cp, src.toString());
        List<String> p = LinkCheck.check(out, lib).problems();
        if (!p.equals(List.of("rewritten by Paper at load: org.bukkit.entity.Slime -> org.bukkit.entity.AbstractCubeMob (Probe)")))
            throw new AssertionError("inherited members resolve and only Slime is flagged: " + p);

        for (String c : List.of("Probe.class", "Plug.class")) {   // same length, so the class file stays valid: a method the server no longer has
            Path f = out.resolve(c);
            Files.write(f, replace(Files.readAllBytes(f), "getServer", "getServex"));
        }
        Path probe = out.resolve("Probe.class");
        Files.write(probe, replace(Files.readAllBytes(probe), "entity/Zombie", "entity/Zombix"));
        p = LinkCheck.check(out, lib).problems();
        if (!p.contains("missing org.bukkit.Bukkit.getServex ()Lorg/bukkit/Server; (Probe)") || !p.contains("missing Plug.getServex ()Lorg/bukkit/Server; (Plug)"))
            throw new AssertionError("a missing method is reported, an inherited one too: " + p);
        if (!p.contains("missing org.bukkit.entity.Zombix (Probe)")) throw new AssertionError("a missing class is reported: " + p);

        // a Paper class that drops its no-arg constructor: Object's ()V must not stand in for it
        Path v1 = tmp.resolve("v1"), v2 = tmp.resolve("v2"), probe2 = tmp.resolve("probe2"), jar = tmp.resolve("conf.jar");
        Files.createDirectories(v1);
        Files.createDirectories(v2);
        Files.writeString(v1.resolve("FakeConf.java"), "package org.bukkit; public class FakeConf { public FakeConf() {} }");
        Files.writeString(v2.resolve("FakeConf.java"), "package org.bukkit; public class FakeConf { public FakeConf(String s) {} }");
        Files.writeString(tmp.resolve("ConfProbe.java"), "public class ConfProbe { static Object run() { return new org.bukkit.FakeConf(); } }");
        javac("-d", v1.toString(), v1.resolve("FakeConf.java").toString());
        javac("-d", probe2.toString(), "-cp", v1.toString(), tmp.resolve("ConfProbe.java").toString());
        javac("-d", v2.toString(), v2.resolve("FakeConf.java").toString());
        if (java.util.spi.ToolProvider.findFirst("jar").orElseThrow().run(System.out, System.err, "--create", "--file", jar.toString(), "-C", v2.toString(), "org") != 0)
            throw new AssertionError("the jar tool failed");
        p = LinkCheck.check(probe2, List.of(jar)).problems();
        if (!p.equals(List.of("missing org.bukkit.FakeConf.<init> ()V (ConfProbe)"))) throw new AssertionError("a dropped constructor is reported: " + p);

        System.out.println("LinkCheckTest passed (" + built.checked() + " references in the built plugin)");
    }

    private static void javac(String... args) {
        if (ToolProvider.getSystemJavaCompiler().run(null, null, null, args) != 0) throw new AssertionError("did not compile: " + List.of(args));
    }

    private static byte[] replace(byte[] b, String from, String to) {
        byte[] f = from.getBytes(StandardCharsets.UTF_8), t = to.getBytes(StandardCharsets.UTF_8);
        outer:
        for (int i = 0; i + f.length <= b.length; i++) {
            for (int j = 0; j < f.length; j++) if (b[i + j] != f[j]) continue outer;
            System.arraycopy(t, 0, b, i, t.length);
            return b;
        }
        throw new AssertionError(from + " not in the class file");
    }
}
