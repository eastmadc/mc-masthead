package io.github.eastmadc.masthead.pipeline;

import io.github.eastmadc.masthead.construction.Construction;
import io.github.eastmadc.masthead.facts.Stats;
import org.bukkit.configuration.file.YamlConfiguration;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentSkipListSet;
import java.util.function.Predicate;
import java.util.logging.Logger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * K1: what Masthead held back or could not do on this server since start, for /masthead status and a published paper's
 * owner notes. Notes come from the main thread and the edition thread, so every set is concurrent.
 */
public final class GameNotes {
    private GameNotes() {}

    /** The newest Minecraft version (year.drop) this Masthead was tested on. */
    public static final String TESTED = Stats.resource("/tested-up-to.txt").strip();
    static final String HINT = "The rest is checked at the next paper (or run /masthead preview; with an AI writer each preview costs about one day's paper).";
    static volatile Logger log = Logger.getLogger(GameNotes.class.getName());   // the plugin's logger once enabled
    // E1's notes
    static final String DEATH_TYPES = "Death types Masthead does not know are counted, but never scored as goofy deaths: ",
            DEATH_TYPES_AFTER = ". Any of them with no English text on this server is also left out of the Kill feed and PvP news.",
            DEATH_NAMES = "Some death types Masthead does not know are not listed here because their names contain a player's name.",
            PLUGIN_DEATHS = "Some death messages on this server come from another plugin instead of the game, so those deaths are never scored as goofy deaths, "
                    + "and any that do not start with the player's name are left out of the Kill feed and PvP news; the rest are printed as that plugin "
                    + "wrote them, so check that it adds no coordinates or other private details.",
            GOOFY_PAUSED = "Goofy deaths are not scored on this server: Masthead checks them again for each Minecraft version.";

    private record Listing(String before, String after) {}
    private static final Set<String> NOTES = new ConcurrentSkipListSet<>();
    private static final Map<Listing, Set<String>> LISTS = new ConcurrentHashMap<>();
    private static final Map<String, Boolean> BROKEN = new ConcurrentHashMap<>();   // part -> a version break
    private static volatile boolean pushed;   // a paper published since start wrote last-notes from this start's notes

    /** A part whose fallback fired: a version break when the cause is a LinkageError. Logged once per part, class only. */
    public static void broken(String part, Throwable cause) {
        if (BROKEN.putIfAbsent(part, cause instanceof LinkageError) == null)
            log.warning(part + (cause instanceof LinkageError ? " does not work on this server version (" : " hit an error (") + cause.getClass().getName()
                    + "); the rest keeps running");
    }

    /** A note that is the same text every time it is found. */
    public static void note(String text) { NOTES.add(text); }

    /** A note listing ids: before + the ids + after. The full list goes in one log line when it grows. */
    public static void list(String before, Collection<String> ids, String after) {
        if (ids.isEmpty()) return;
        Set<String> all = LISTS.computeIfAbsent(new Listing(before, after), k -> new ConcurrentSkipListSet<>());
        if (all.addAll(ids)) log.info(before + String.join(", ", all) + after);
    }

    /** Empties every since-start set. Tests only. */
    public static void clear() { NOTES.clear(); LISTS.clear(); BROKEN.clear(); pushed = false; }

    /** True when the server's year.drop is above tested's. Text that does not start with number.number counts as newer. */
    public static boolean newer(String server, String tested) { return drop(server) > drop(tested); }

    private static final Pattern DROP = Pattern.compile("(\\d{1,9})\\.(\\d{1,9})");

    private static long drop(String v) {
        Matcher m = DROP.matcher(v == null ? "" : v);
        return m.lookingAt() ? Long.parseLong(m.group(1)) * 1_000_000_000L + Long.parseLong(m.group(2)) : Long.MAX_VALUE;
    }

    static String versionLine(String server) {
        return "This Masthead was tested up to Minecraft " + TESTED + "; this server runs " + server + ". A newer Masthead on Hangar may handle it.";
    }

    /** The "Game content:" line of /masthead status. */
    public static String statusLine(String stoppedBy, boolean editionRan, List<String> lastNotes, String serverVersion) {
        Set<String> parts = new LinkedHashSet<>();
        List<String> now = shown(stoppedBy);
        // once this start has published, last-notes are its own notes (a preview writes none, so they stay until then);
        // a note this start found again shows once, as its own
        List<String> old = pushed ? List.of() : lastNotes.stream().filter(n -> !now.contains(n)).toList();
        if (!old.isEmpty()) parts.add("At the last paper: " + String.join(" ", old));
        parts.addAll(now);
        if (!editionRan) parts.add(HINT);
        if (parts.isEmpty()) return "Game content: nothing held back.";
        if (newer(serverVersion, TESTED)) parts.add(versionLine(serverVersion));
        return "Game content: " + String.join(" ", parts);
    }

    /**
     * A published paper's game notes: those with news since the last push, then the version line on a newer server.
     * state.yml keeps what was pushed (game-notes, started over for a new plugin version) and every note shown (last-notes).
     */
    public static List<String> push(Path data, String pluginVersion, String stoppedBy, String serverVersion) {
        YamlConfiguration st = State.load(data);
        Set<String> was = pluginVersion.equals(st.getString("game-notes-version")) ? new HashSet<>(st.getStringList("game-notes")) : Set.of();
        Set<String> now = new LinkedHashSet<>(was);
        List<String> out = new ArrayList<>();
        for (String n : plain(stoppedBy)) if (now.add(n)) out.add(n);
        for (var e : lists()) {
            Listing l = e.getKey();
            boolean news = false;
            for (String id : e.getValue()) news |= now.add(l.before + id);
            if (news) out.add(listing(l, e.getValue(), id -> was.contains(l.before + id)));
        }
        if (!out.isEmpty() && newer(serverVersion, TESTED)) out.add(versionLine(serverVersion));
        State.setAll(data, Map.of("game-notes", List.copyOf(now), "game-notes-version", pluginVersion, "last-notes", shown(stoppedBy)));
        pushed = true;
        return out;
    }

    /** Every note found since start. */
    private static List<String> shown(String stoppedBy) {
        List<String> out = plain(stoppedBy);
        for (var e : lists()) out.add(listing(e.getKey(), e.getValue(), id -> false));
        return out;
    }

    private static List<Map.Entry<Listing, Set<String>>> lists() {
        return LISTS.entrySet().stream().sorted(Comparator.comparing(e -> e.getKey().before())).toList();
    }

    private static List<String> plain(String stoppedBy) {
        List<String> out = new ArrayList<>();
        if (stoppedBy != null) out.add(Construction.stoppedLine(stoppedBy));
        out.addAll(NOTES);
        Set<String> breaks = new TreeSet<>(), errors = new TreeSet<>();
        BROKEN.forEach((part, isBreak) -> (isBreak ? breaks : errors).add(part));
        if (!breaks.isEmpty()) out.add("Part of Masthead does not work on this server version: " + String.join(", ", breaks) + ". The rest keeps running.");
        if (!errors.isEmpty()) out.add("Part of Masthead hit an error since the last start: " + String.join(", ", errors) + ". See the server log. The rest keeps running.");
        return out;
    }

    /** The first 5 ids, sorted, those not yet pushed first, then "and N more". */
    private static String listing(Listing l, Set<String> ids, Predicate<String> pushed) {
        List<String> order = new ArrayList<>(ids);   // sorted: a skip-list set
        order.sort(Comparator.comparing(pushed::test));   // stable, so each group stays sorted
        String first = String.join(", ", order.subList(0, Math.min(5, order.size())));
        return l.before + first + (order.size() > 5 ? " and " + (order.size() - 5) + " more" : "") + l.after;
    }
}
