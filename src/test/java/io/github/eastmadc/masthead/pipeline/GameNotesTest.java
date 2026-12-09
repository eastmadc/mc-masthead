package io.github.eastmadc.masthead.pipeline;

import io.github.eastmadc.masthead.construction.Construction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Handler;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

/** K1: GameNotes' failure wordings, listing rule, pushing, year.drop rule and status line. Plain main(). */
public final class GameNotesTest {
    static int checks = 0;
    static final List<String> LOG = new ArrayList<>();
    static final String DEATHS = "Death types Masthead does not know are counted, but never scored as goofy deaths: ", AFTER = ".";

    public static void main(String[] args) throws Exception {
        Logger l = Logger.getAnonymousLogger();
        l.setUseParentHandlers(false);
        l.addHandler(new Handler() {
            @Override public void publish(LogRecord r) { LOG.add(r.getMessage()); }
            @Override public void flush() { }
            @Override public void close() { }
        });
        GameNotes.log = l;
        broken();
        listing();
        pushing(Files.createTempDirectory("mh-gamenotes"));
        status();
        versions();
        words();
        deathWords();
        System.out.println("GameNotesTest PASS (" + checks + " checks)");
    }

    static void broken() {
        GameNotes.clear();
        GameNotes.broken("bed counting", new NoSuchMethodError("secretA"));
        String s = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(s.contains("Part of Masthead does not work on this server version: bed counting. The rest keeps running.") && !s.contains("hit an error"), "a LinkageError is a version break: " + s);
        GameNotes.clear();
        LOG.clear();
        GameNotes.broken("advancement titles", new NullPointerException("secretB"));
        GameNotes.broken("advancement titles", new NoSuchMethodError("secretC"));
        s = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(s.contains("Part of Masthead hit an error since the last start: advancement titles. See the server log. The rest keeps running.")
                && !s.contains("does not work"), "any other cause is an error: " + s);
        check(LOG.size() == 1 && LOG.get(0).contains("advancement titles hit an error (java.lang.NullPointerException)") && !LOG.get(0).contains("secret"),
                "one part reported twice logs once, with the class and no message: " + LOG);
        GameNotes.note("Note A.");
        GameNotes.list(DEATHS, List.of("death.attack.laser"), AFTER);
        GameNotes.clear();
        check(GameNotes.statusLine(null, true, List.of(), "26.4").equals("Game content: nothing held back."), "clear() empties every set");
    }

    static void listing() {
        GameNotes.clear();
        LOG.clear();
        List<String> seven = List.of("death.attack.g", "death.attack.a", "death.attack.f", "death.attack.b", "death.attack.e", "death.attack.c", "death.attack.d");
        GameNotes.list(DEATHS, seven, AFTER);
        String s = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(s.contains(DEATHS + "death.attack.a, death.attack.b, death.attack.c, death.attack.d, death.attack.e and 2 more" + AFTER)
                && !s.contains("death.attack.f"), "7 bases show the first 5, sorted, then 'and 2 more': " + s);
        check(LOG.size() == 1 && seven.stream().allMatch(LOG.get(0)::contains), "the log line holds all 7: " + LOG);
        GameNotes.list(DEATHS, List.of("death.attack.a"), AFTER);
        check(LOG.size() == 1, "nothing new, no new log line: " + LOG);
    }

    static void pushing(Path data) {
        GameNotes.clear();
        GameNotes.list(DEATHS, List.of("a", "b", "c", "d", "e", "f"), AFTER);
        List<String> first = GameNotes.push(data, "1.1.0", null, "26.4");
        check(first.equals(List.of(DEATHS + "a, b, c, d, e and 1 more" + AFTER)), "the first push: " + first);
        GameNotes.list(DEATHS, List.of("zzz"), AFTER);
        List<String> second = GameNotes.push(data, "1.1.0", null, "26.4");
        check(second.equals(List.of(DEATHS + "zzz, a, b, c, d and 2 more" + AFTER)), "6 pushed ids plus zzz: zzz comes first: " + second);
        check(GameNotes.push(data, "1.1.0", null, "26.4").isEmpty(), "no new id: nothing pushed");
        check(State.load(data).getStringList("last-notes").equals(List.of(DEATHS + "a, b, c, d, e and 2 more" + AFTER)), "last-notes lists the note, sorted");
        GameNotes.list(DEATHS, List.of("0"), AFTER);
        List<String> third = GameNotes.push(data, "1.1.0", null, "26.4");
        check(third.equals(List.of(DEATHS + "0, a, b, c, d and 3 more" + AFTER)), "a new id that sorts before the pushed ones is pushed, first: " + third);
    }

    static void status() {
        GameNotes.clear();
        String why = "block tags look different on this server (grass_block is not ground); a datapack that changes block tags can cause this";
        String s = GameNotes.statusLine(why, false, List.of(), "26.4");
        check(s.contains(Construction.stoppedLine(why)) && s.contains(GameNotes.HINT) && !s.contains("nothing held back"), "a note found at start shows at once, with the hint: " + s);
        check(GameNotes.statusLine(null, true, List.of(), "26.4").equals("Game content: nothing held back."), "after a run with no note: nothing held back");
        s = GameNotes.statusLine(null, false, List.of(), "26.4");
        check(s.equals("Game content: " + GameNotes.HINT) && s.contains("about one day's paper"), "before any run: the hint and the preview cost: " + s);
        s = GameNotes.statusLine(null, false, List.of("Note A."), "26.4");
        check(s.equals("Game content: At the last paper: Note A. " + GameNotes.HINT), "after a restart: the last paper's notes, then the hint: " + s);
        GameNotes.note("Note A.");   // found again at start: once, as this start's own
        s = GameNotes.statusLine(null, false, List.of("Note A.", "Note C."), "26.4");
        check(s.equals("Game content: At the last paper: Note C. Note A. " + GameNotes.HINT), "a note found again after a restart shows once: " + s);
        GameNotes.list("Blocks: ", List.of("frost_brick"), ".");
        s = GameNotes.statusLine(null, false, List.of("Blocks: frost_brick."), "26.4");
        check(s.equals("Game content: Note A. Blocks: frost_brick. " + GameNotes.HINT), "nothing left from the last paper: no 'At the last paper': " + s);
        GameNotes.clear();
        // newer server: the version line once, after the notes and the hint, and only when one of them shows
        check(GameNotes.statusLine(null, true, List.of(), "26.5").equals("Game content: nothing held back."), "no notes and no hint: no version line");
        s = GameNotes.statusLine(null, false, List.of(), "26.5");
        check(s.equals("Game content: " + GameNotes.HINT + " " + GameNotes.versionLine("26.5")), "the hint alone gives the version line once, after it: " + s);
        GameNotes.note("Note A.");
        GameNotes.note("Note B.");
        for (String v : List.of("26.5", "26.5-rc-1", "26.5 Release Candidate 1", "Banana Fork")) {
            s = GameNotes.statusLine(null, true, List.of(), v);
            check(s.equals("Game content: Note A. Note B. " + GameNotes.versionLine(v)), "two notes on " + v + ": the version line once, after them: " + s);
        }
        for (String v : List.of("26.4", "26.4.1", "26.4.2", "26.4 Release Candidate 3", "1.21.11", "1.21.8"))
            check(!GameNotes.statusLine(null, false, List.of(), v).contains("tested up to"), "no version line on " + v);
    }

    static void versions() {
        check(GameNotes.TESTED.equals("26.4"), "tested-up-to.txt reads 26.4: " + GameNotes.TESTED);
        for (String v : List.of("26.5", "26.5-rc-1", "26.5 Release Candidate 1", "Banana Fork", "", "27.0"))
            check(GameNotes.newer(v, "26.4"), v + " is newer than 26.4");
        for (String v : List.of("26.4", "26.4.1", "26.4.2", "26.4-rc-2", "26.4 Release Candidate 3", "1.21.11", "1.21.8", "26.3"))
            check(!GameNotes.newer(v, "26.4"), v + " is not newer than 26.4");
        check(GameNotes.newer("26.10", "26.9") && !GameNotes.newer("26.9", "26.10"), "26.10 is newer than 26.9 (numbers, not text)");
    }

    /** No note offers a setting to hide it or tells the owner to remove a datapack. */
    static void words() {
        GameNotes.clear();
        GameNotes.broken("bed counting", new NoSuchMethodError());
        GameNotes.broken("advancement titles", new IllegalStateException());
        for (String why : List.of("block tags look different on this server (grass_block is not ground); a datapack that changes block tags can cause this",
                Construction.stopReason(new NoSuchMethodError()), Construction.stopReason(new IllegalStateException()))) {
            String s = GameNotes.statusLine(why, false, List.of(), "26.5");
            check(!s.contains("features.construction") && !s.matches("(?is).*remove.{0,60}datapack.*|.*datapack.{0,60}remove.*"), "no hide setting, no 'remove the datapack': " + s);
        }
        // U10: with one file in a layout Masthead cannot read, the note is the fixed text: no count before a plural noun
        GameNotes.clear();
        io.github.eastmadc.masthead.facts.Stats.Seen one = new io.github.eastmadc.masthead.facts.Stats.Seen();
        one.files = 1;
        one.layout = 1;
        LOG.clear();
        EditionJob.statsNotes(one, 0, true, GameNotes.log);
        String s = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(s.equals("Game content: Some player stats files are in a layout Masthead cannot read, so those players are left out of the paper.") && !s.contains("1 player stats files"),
                "the layout note with a count of 1: " + s);
        check(LOG.contains("stats files in an unreadable layout: 1"), "the count goes to the log: " + LOG);
        GameNotes.clear();
    }

    /** E1's notes: the ids right after "goofy deaths:", none in the Kill-feed sentence; the skipped sentence names nothing. */
    static void deathWords() {
        GameNotes.clear();
        GameNotes.list(GameNotes.DEATH_TYPES, List.of("death.attack.laser"), GameNotes.DEATH_TYPES_AFTER);
        String s = GameNotes.statusLine(null, true, List.of(), "26.4");
        check(s.contains("goofy deaths: death.attack.laser. Any of them") && GameNotes.DEATH_TYPES_AFTER.contains("Kill feed")
                && !GameNotes.DEATH_TYPES_AFTER.contains("death."), "the death-types note: " + s);
        check(GameNotes.PLUGIN_DEATHS.endsWith("no coordinates or other private details."), "the plugin-death note ends on private details");
        check(!GameNotes.DEATH_NAMES.matches(".*[0-9].*|.*death\\..*"), "the skipped sentence holds no id and no digit");
        GameNotes.clear();
    }

    static void check(boolean ok, String what) {
        checks++;
        if (!ok) throw new AssertionError(what);
    }
}
