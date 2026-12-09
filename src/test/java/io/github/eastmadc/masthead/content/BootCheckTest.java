package io.github.eastmadc.masthead.content;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/** J4: tools/boot-check.sh --dry-run shows every override it would write, hides account names and keys, and writes nothing. */
public final class BootCheckTest {
    public static void main(String[] args) throws Exception {
        int major = Runtime.version().feature();   // the README row whose Java this JDK is
        Path tmp = Files.createTempDirectory("bootcheck");
        Path jar = tmp.resolve("paper.jar");
        String mc = major == 21 ? "1.21.8" : "26.4";
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar))) {
            z.putNextEntry(new ZipEntry("version.json"));
            z.write(("{\n  \"id\": \"" + mc + "\"\n}\n").getBytes(StandardCharsets.UTF_8));
        }
        Files.createFile(Files.createDirectory(tmp.resolve("kept")).resolve(".boot-check"));
        List<String> before = list(Path.of("build")), tmpBefore = list(tmp);
        String online = run(jar, 0), offline = run(jar, 0, "--offline");
        // --world deletes its folder afterwards, so only a new one or one an earlier --keep run marked is taken
        String taken = run(jar, 1, "--world", tmp.toString());
        if (!taken.contains("refusing: " + tmp + " exists and was not made by boot-check")) throw new AssertionError("--world on any folder:\n" + taken);
        run(jar, 0, "--world", tmp.resolve("kept").toString());
        run(jar, 0, "--world", tmp.resolve("new").toString());

        for (String want : List.of("config.yml: writer.mode none", "config.yml: web.mode off", "config.yml: features.construction true",
                "config.yml: schedule.time 23:59", "config.yml: no api-key value", "server.properties: server-ip=127.0.0.1", "server.properties: enable-rcon=false",
                "server.properties: white-list=true", "server.properties: enforce-whitelist=true", "env -u ANTHROPIC_API_KEY -u MASTHEAD_AI_KEY ",
                "\njava " + major + "\n", "\nbuild JDK ", " -Xmx2G ", "nice -n 10 ", "whitelist: account 1, account 2", "server.properties: online-mode=true"))
            if (!online.contains(want)) throw new AssertionError("dry run lacks '" + want.strip() + "':\n" + online);
        if (!offline.contains("server.properties: online-mode=false") || offline.contains("online-mode=true"))
            throw new AssertionError("--offline writes online-mode=false:\n" + offline);
        for (String out : List.of(online, offline))
            for (String never : List.of("bootchecktestone", "bootchecktesttwo", "dummy-anthropic-value", "dummy-masthead-value"))
                if (out.toLowerCase(Locale.ROOT).contains(never)) throw new AssertionError("dry run printed '" + never + "':\n" + out);
        if (!list(Path.of("build")).equals(before) || !list(tmp).equals(tmpBefore)) throw new AssertionError("the dry run wrote something");
        // a fixture version without ConstructionTest's start line stops before anyone plays, not after the session
        Path start = Path.of("build", "expected-start-" + mc + ".txt"), aside = Path.of("build", "expected-start-aside.txt");
        Files.move(start, aside);
        try {
            String early = run(jar, 1);
            if (!early.contains("no build/expected-start-" + mc + ".txt: run ./build.sh test first")) throw new AssertionError("no start line:\n" + early);
        } finally { Files.move(aside, start); }
        // the build floor runs only after a real boot, so its line is run here on the version lines Paper prints
        String floor = Files.readAllLines(Path.of("tools/boot-check.sh")).stream().filter(l -> l.contains("fail \"26.4 boots use build 53")).findFirst().orElseThrow();
        for (var c : Map.of("Paper version 26.4-53-main@e19204b (Implementing API version 26.4.build.53-alpha)", 0,
                "Paper version 26.4-52-main@e19204b", 1, "Paper version 26.4-rc-2-48-dev/26.4@2c63d3d", 1, "Paper version 26.4.1-3-main@abc", 0, "Paper version 1.21.8-60-main@abc", 0).entrySet()) {
            Process p = new ProcessBuilder("bash", "-c", "set -euo pipefail; fail() { exit 1; }; VL=\"This server is running $1\"; " + floor, "_", c.getKey()).inheritIO().start();
            if (p.waitFor() != c.getValue()) throw new AssertionError("the 26.4 build floor exits " + p.exitValue() + " on " + c.getKey());
        }
        System.out.println("BootCheckTest passed");
    }

    private static String run(Path jar, int rc, String... more) throws Exception {
        List<String> cmd = new ArrayList<>(List.of("bash", "tools/boot-check.sh", jar.toString(), "--java", Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "--allow", "BootCheckTestOne", "--allow", "BootCheckTestTwo", "--dry-run"));
        cmd.addAll(List.of(more));
        ProcessBuilder pb = new ProcessBuilder(cmd).redirectErrorStream(true);
        pb.environment().put("ANTHROPIC_API_KEY", "dummy-anthropic-value");
        pb.environment().put("MASTHEAD_AI_KEY", "dummy-masthead-value");
        Process p = pb.start();
        String out = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        if (p.waitFor() != rc) throw new AssertionError("the dry run exited " + p.exitValue() + ", not " + rc + ":\n" + out);
        return out;
    }

    private static List<String> list(Path dir) throws Exception {
        try (Stream<Path> s = Files.list(dir)) { return s.map(Path::toString).sorted().toList(); }
    }
}
