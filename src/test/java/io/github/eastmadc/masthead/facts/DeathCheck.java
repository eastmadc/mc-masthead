package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonObject;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Release check, the live death table, measured: each recorded death's dk, its raw killer, self and
 * hunted, and the goofy result of Events.read and the Awards rule, compared in order with tools/death-table.txt's rows.
 * Prints one PASS or FAIL line per row, a killer only as "account N" (the --allow order), never a name. Exits 1 on a FAIL.
 * Run ./build.sh test before the boot (DeathCheck lives in build/test), and never rebuild while it runs: build.sh deletes
 * build/, this boot's folder too.
 * Run it in the death-check boot, while the server still runs (no --keep: boot-check deletes the folder, names and all):
 *   tools/boot-check.sh <paper jar> --java <bin> --allow <account 1> --allow <account 2> --offline --datapack tools/test-datapack --world build/rc/<a new name>
 * Play the table, wait 30 s (the recorder writes every 30 s), then from a second terminal:
 *   java -cp build/classes:build/test:lib/compile/*:lib/test/* io.github.eastmadc.masthead.facts.DeathCheck build/rc/<that name>/plugins/Masthead tools/death-table.txt <version> <account 1> <account 2>
 */
public final class DeathCheck {
    public static void main(String[] a) throws Exception {
        // the boot's own marks: every mark in this jar, as on 1.21.8 and 26.4 (a newer server would score none)
        List<String> out = check(Path.of(a[0]), Files.readAllLines(Path.of(a[1])), a[2], LocalDate.now(), List.of(a).subList(3, a.length), FactsBuilder.MARKS);
        out.forEach(System.out::println);
        if (out.stream().anyMatch(l -> l.startsWith("FAIL"))) System.exit(1);
    }

    /** table rows: "case ; on (all or a version) ; dk regex ; killer, self or hunted ; goofy or no [; the stored line ends with]". */
    static List<String> check(Path folder, List<String> table, String version, LocalDate day, List<String> accounts, Map<String, String> marks) {
        List<String[]> want = table.stream().filter(l -> !l.isBlank() && !l.startsWith("#")).map(l -> l.split(" ; ", -1))
                .filter(r -> r[1].equals("all") || r[1].equals(version)).toList();
        List<String[]> got = deaths(folder, day, marks);
        List<String> who = who(folder, day, accounts);
        List<String> out = new ArrayList<>();
        // a death Events.read dropped would shift every later row, so the three counts must agree
        if (got.size() != want.size() || who.size() != want.size())
            out.add("FAIL " + got.size() + " deaths read, " + who.size() + " death lines, " + want.size() + " table rows for " + version);
        for (int i = 0; i < Math.min(want.size(), Math.min(got.size(), who.size())); i++) {
            String[] w = want.get(i), g = got.get(i);
            boolean ok = g[0] != null && g[0].matches(w[2]) && who.get(i).equals(w[3]) && w[4].equals("goofy") != g[2].equals("no")
                    && (w.length < 6 || g[3].endsWith(w[5]));
            out.add((ok ? "PASS " : "FAIL ") + w[0] + ": [" + g[0] + ", " + who.get(i) + ", " + g[2] + "]"
                    + (ok ? "" : " want [" + w[2] + ", " + w[3] + ", " + w[4] + (w.length < 6 ? "" : ", ends \"" + w[5] + "\"") + "]"));
        }
        return out;
    }

    /** each death the paper reads, scored alone, as [dk, blocked, goofy (the label, or no), text], in the order they happened */
    static List<String[]> deaths(Path folder, LocalDate day, Map<String, String> marks) {
        List<String[]> out = new ArrayList<>();
        for (Events.Death d : Events.read(folder, day, 0, Long.MAX_VALUE, Set.of()).deaths) {
            Events one = new Events();   // each death alone, so its own reason is the winner's
            one.deaths.add(d);
            JsonObject hc = Awards.pick(Map.of(), one, Set.of(d.text().split(" ", 2)[0]), List.of(), List.of(), marks).getAsJsonObject("headless_chicken");
            String goofy = "no";
            if (hc != null) for (var r : hc.getAsJsonArray("reasons"))
                if (r.getAsString().startsWith("died in a goofy way (")) goofy = r.getAsString().replaceFirst("^died in a goofy way \\((.*?)\\): .*$", "$1");
            out.add(new String[]{d.dk(), String.valueOf(d.blocked()), goofy, d.text()});
        }
        return out;
    }

    /** each raw death line's killer ("account N"), self and hunted, or "none"; the same days Events.read reads */
    static List<String> who(Path folder, LocalDate day, List<String> accounts) {
        List<String> out = new ArrayList<>(), names = accounts.stream().map(n -> n.toLowerCase(Locale.ROOT)).toList();
        for (LocalDate d : List.of(day.minusDays(1), day, day.plusDays(1)))
            for (String line : Py.lines(folder.resolve("events").resolve(d + ".jsonl"), 32 << 20, 200000)) {
                if (!(Py.parse(line) instanceof JsonObject o) || !"death".equals(FactsBuilder.str(o.get("k")))) continue;
                // Events.read drops a text that does not start with the name (the datapack's bare "death.attack.laser"), so the count does too
                String msg = FactsBuilder.str(o.get("msg"));
                if (msg != null && !Py.clean(msg, 227).startsWith(FactsBuilder.str(o.get("p")) + " ")) continue;
                List<String> w = new ArrayList<>();
                String k = FactsBuilder.str(o.get("killer"));
                if (k != null && !k.isEmpty()) {
                    int n = names.indexOf(k.toLowerCase(Locale.ROOT));
                    w.add(n < 0 ? "a player not in --allow" : "account " + (n + 1));
                }
                if (o.has("self")) w.add("self");
                if (o.has("hunted")) w.add("hunted");
                out.add(w.isEmpty() ? "none" : String.join(" and ", w));
            }
        return out;
    }
}
