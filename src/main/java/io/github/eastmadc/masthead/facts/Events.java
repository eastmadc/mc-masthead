package io.github.eastmadc.masthead.facts;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.collect.DeathText;
import io.github.eastmadc.masthead.edition.Lexicon;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Python parse_events(), reading the plugin's events/DATE.jsonl instead of the server log (format: FORMAT.md).
 * Only events inside the edition window [lo, hi) count. Same cleaning as Python: death text is cut at " using [" (the weapon's
 * custom name, which players can type), then capped at 120 characters; names must match the NAME pattern.
 * Since 2.0.1 the recorder stores mob name tags and renamed items as their type and marks the line "v":2. An older line
 * (no "v":2) is dropped when, after taking out player names, it still holds a digit or a [bracket]: that is a name tag or
 * a renamed item, which players type.
 */
final class Events {
    final List<String> joined = new ArrayList<>();        // sorted, unique
    final List<Death> deaths = new ArrayList<>();
    final List<String[]> advancements = new ArrayList<>(); // [name, title, frame, id]; id null on a line written before 1.1.0
    final List<String[]> pvp = new ArrayList<>();          // [victim, killer]
    final Set<String> deathTypes = new TreeSet<>();        // E1: death bases known-deaths.txt has not reviewed
    boolean deathNamesSkipped, pluginDeaths;               // a base left out of deathTypes for a player's name; another plugin's death text

    /** dk: the death message's key, "" for another plugin's text, null on a 1.0.3 line. blocked: a player killer, self or hunted. */
    record Death(String text, String dk, boolean blocked) {}

    /** known-deaths.txt: base -> its goofy label, "" when not goofy. "?" lines (not reviewed yet) are left out. */
    static final Map<String, String> KNOWN = known();
    private static final Pattern ID = Pattern.compile("[A-Za-z0-9_.:-]{1,64}");

    static final int MAX_EVENTS = 20000;
    private static final Pattern USING = Pattern.compile(" using \\[.*$");
    private static final Pattern KILLER = Pattern.compile("by (\\.?[A-Za-z0-9_]{3,16})(?: using .*)?$");

    static Events read(Path dataFolder, LocalDate date, long lo, long hi, Set<String> hidden) {
        return read(dataFolder, date, lo, hi, hidden, Set.of());
    }

    /** players: the server's player names (an older death line may name them; their digits are not typed text). */
    static Events read(Path dataFolder, LocalDate date, long lo, long hi, Set<String> hidden, Set<String> players) {
        Events ev = new Events();
        Set<String> joined = new TreeSet<>();
        int seen = 0;
        for (LocalDate day : List.of(date.minusDays(1), date, date.plusDays(1))) {
            for (String line : Py.lines(dataFolder.resolve("events").resolve(day + ".jsonl"), 32 << 20, 200000)) {
                JsonElement el = Py.parse(line);
                if (el == null || !el.isJsonObject()) continue;
                JsonObject o = el.getAsJsonObject();
                Double t = FactsBuilder.dbl(o.get("t"));
                String k = FactsBuilder.str(o.get("k")), p = FactsBuilder.str(o.get("p"));
                if (t == null || k == null || !(lo <= t && t < hi) || !Py.isName(p) || hidden.contains(p.toLowerCase(java.util.Locale.ROOT))) continue;
                if (++seen > MAX_EVENTS) return ev.finish(joined);
                switch (k) {
                    case "join" -> joined.add(p);
                    case "death" -> ev.death(p, o, hidden, players);
                    case "adv" -> {
                        String title = FactsBuilder.str(o.get("title"));
                        if (title == null) continue;
                        title = Py.clean(title, 240);
                        int n = Py.len(title);
                        if (n >= 1 && n <= 60 && title.indexOf(']') < 0)
                            ev.advancements.add(new String[]{p, title, FactsBuilder.str(o.get("frame")), FactsBuilder.str(o.get("id"))});
                    }
                    default -> { }   // unknown kinds are ignored (pvp comes from the death line)
                }
            }
        }
        return ev.finish(joined);
    }

    private Events finish(Set<String> j) {
        joined.addAll(j);
        return this;
    }

    private static final Pattern TYPED = Pattern.compile("[0-9\\[\\]]");

    /** players: the server's player names; an older line (no "v":2) gets the stricter typed-text check against them. */
    private void death(String p, JsonObject o, Set<String> hidden, Set<String> players) {
        String msg = FactsBuilder.str(o.get("msg"));
        JsonElement killerField = o.get("killer");
        boolean hasKiller = o.has("killer");
        Set<String> oldLinePlayers = "2".equals(FactsBuilder.str(o.get("v"))) ? null : players;
        if (msg == null) return;
        String dk = o.has("dk") ? FactsBuilder.str(o.get("dk")) : null;
        if ("".equals(dk)) pluginDeaths = true;
        else if (dk != null) deathType(DeathText.base(dk), p, FactsBuilder.str(killerField), hidden, players);
        // Python capped the whole "System chat: <msg>" line at 240, so the message itself at 227.
        String text = Py.clean(msg, 227);
        if (!text.startsWith(p + " ")) return;
        text = Py.clean(USING.matcher(text).replaceFirst(""), 120);
        if (Py.mentions(text, hidden)) return;
        String killer = null;
        if (hasKiller) {
            // The plugin knows the killer for sure; "" or null = not killed by a player.
            String k = FactsBuilder.str(killerField);
            if (Py.isName(k)) killer = k;
        } else {
            Matcher m = KILLER.matcher(text);
            if (m.find()) killer = m.group(1);
        }
        if (killer != null && hidden.contains(killer.toLowerCase(java.util.Locale.ROOT))) return;
        if (oldLinePlayers != null && typedText(text, p, killer, oldLinePlayers)) return;
        deaths.add(new Death(text, dk, killer != null || o.has("self") || o.has("hunted")));
        if (killer != null) pvp.add(new String[]{p, killer});
    }

    /**
     * A base known-deaths.txt has not reviewed goes in the status note, unless it is not identifier-shaped or holds a
     * player's name after its fixed prefix (compared as letters and digits). A name with none of those is ignored.
     */
    private void deathType(String base, String victim, String killer, Set<String> hidden, Set<String> players) {
        if (KNOWN.containsKey(base) || !ID.matcher(base).matches()) return;
        String rest = Lexicon.norm(base.replaceFirst("^death\\.(attack\\.|fell\\.)?", ""));
        List<String> names = new ArrayList<>(players);
        names.addAll(hidden);
        names.add(victim);
        if (killer != null) names.add(killer);
        for (String n : names) {
            String k = Lexicon.norm(n);
            if (!k.isEmpty() && rest.contains(k)) { deathNamesSkipped = true; return; }
        }
        deathTypes.add(base);
    }

    private static Map<String, String> known() {
        Map<String, String> out = new HashMap<>();
        for (String l : Stats.resource("/known-deaths.txt").split("\n")) {
            String[] w = l.replaceFirst("#.*", "").strip().split("\\s+", 3);   // <base> [goofy <label>] [# reason]
            if (w[0].isEmpty() || w[0].startsWith("?") || w[0].equals("marks-checked")) continue;
            out.put(w[0], w.length == 3 && w[1].equals("goofy") ? w[2] : "");
        }
        return Map.copyOf(out);
    }

    /** An older line still holding a digit or a bracket once player names are taken out: a name tag or renamed item. */
    static boolean typedText(String text, String victim, String killer, Set<String> players) {
        List<String> names = new ArrayList<>(players);
        names.add(victim);
        if (killer != null) names.add(killer);
        names.sort((a, b) -> Integer.compare(b.length(), a.length()));
        String rest = text;
        for (String n : names) if (!n.isEmpty()) rest = rest.replace(n, " ");
        return TYPED.matcher(rest).find();
    }
}
