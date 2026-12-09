package io.github.eastmadc.masthead.content;

import com.google.gson.JsonObject;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * J1(a) and (b): the game ids the code names, against every committed fixture. An id must be in some fixture, or it is a
 * typo. One the newest lacks stays for older servers, unless the game renamed it and the code never names the new id.
 */
public final class Ids {
    private Ids() {}

    /** The id lists stats files and block rules key by. */
    static final List<String> REGISTRIES = List.of("block", "item", "entity_type", "custom_stat");
    private static final Pattern WORD = Pattern.compile("[A-Za-z0-9_]+");
    private static Set<String> code;

    /** Every lower-case word in the built classes' string constants and the values of the shipped .yml files. */
    static synchronized Set<String> code() {
        if (code == null) try {
            List<String> text = new ArrayList<>(LinkCheck.strings(Path.of("build/classes")));
            try (Stream<Path> s = Files.list(Path.of("src/main/resources"))) {
                for (Path p : s.filter(x -> x.toString().endsWith(".yml")).sorted().toList())
                    values(new Yaml(new SafeConstructor(new LoaderOptions())).load(Files.readString(p)), text);
            }
            code = words(text);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return code;
    }

    static Set<String> words(Collection<String> text) {
        Set<String> out = new TreeSet<>();
        for (String t : text) {
            Matcher m = WORD.matcher(t);
            while (m.find()) if (m.group().equals(m.group().toLowerCase(java.util.Locale.ROOT))) out.add(m.group());
        }
        return out;
    }

    private static void values(Object o, List<String> out) {
        if (o instanceof Map<?, ?> m) m.values().forEach(v -> values(v, out));
        else if (o instanceof Collection<?> c) c.forEach(v -> values(v, out));
        else if (o != null) out.add(String.valueOf(o));
    }

    static List<String> renames() {
        try { return Files.readAllLines(Path.of("src/main/resources/stat-renames.txt")); }
        catch (IOException e) { throw new UncheckedIOException(e); }
    }

    /** J1(b), for a package test: every id of a hand set is in some committed fixture. Prints the kept lines; returns the problems. */
    public static List<String> check(String registry, Collection<String> ids, String what) {
        List<String> problems = new ArrayList<>(), kept = new ArrayList<>();
        check(Fixtures.each(), registry, ids, what, code(), renames(), problems, kept);
        kept.forEach(System.out::println);
        return problems;
    }

    static void check(List<JsonObject> all, String registry, Collection<String> ids, String what, Set<String> code, List<String> renames,
                      List<String> problems, List<String> kept) {
        for (String id : ids) {
            if (all.stream().noneMatch(f -> has(f, registry, id))) problems.add("J1(b): " + what + " names " + id + ", which no committed fixture has as a " + registry + ": a typo?");
            else if (!has(all.get(all.size() - 1), registry, id)) removed(all, registry, id, code, renames, problems, kept);
        }
    }

    /** J1(a): each code word that is an id in some committed fixture and not in the newest. */
    static void removals(List<JsonObject> all, Set<String> code, List<String> renames, List<String> problems, List<String> kept) {
        Set<String> seen = new TreeSet<>();
        for (String r : REGISTRIES)
            for (String w : code)
                if (!has(all.get(all.size() - 1), r, w) && all.stream().anyMatch(f -> has(f, r, w)) && seen.add(w)) removed(all, r, w, code, renames, problems, kept);
    }

    private static void removed(List<JsonObject> all, String registry, String id, Set<String> code, List<String> renames, List<String> problems, List<String> kept) {
        for (String r : renames) {
            String[] w = r.split(" ");
            if (w.length > 2 && w[1].equals(id) && !code.contains(w[2])) {
                problems.add("J1(a): the code names " + id + ", which the game renamed to " + w[2] + " (stat-renames.txt), but never names " + w[2] + ": name both");
                return;
            }
        }
        String gone = null;
        for (int i = 1; i < all.size() && gone == null; i++) if (has(all.get(i - 1), registry, id) && !has(all.get(i), registry, id)) gone = Capture.serverVersion(all.get(i));
        kept.add(id + ": removed in " + gone + ", kept for older servers");
    }

    private static final Map<JsonObject, Map<String, Set<String>>> SETS = new java.util.IdentityHashMap<>();

    private static synchronized boolean has(JsonObject f, String registry, String id) {
        return SETS.computeIfAbsent(f, x -> new java.util.HashMap<>()).computeIfAbsent(registry, r -> f.has(r) ? Capture.strings(f, r) : Set.of()).contains("minecraft:" + id);
    }
}
