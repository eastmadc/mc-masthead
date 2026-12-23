package io.github.eastmadc.masthead.edition;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Stream;

/**
 * The golden check's comparison (tools/golden-check.sh): GoldenDump's 1.0.3 output against this tree's. JSON is compared as
 * one "path = value" line per value, a JSON line in a prompt (its DATA) the same way, HTML one tag per line, the rest line by
 * line. Every removed or added line must match a rule naming the intended change and its test. Usage: GoldenCheck OLD NEW
 */
public final class GoldenCheck {
    /**
     * An intended change: the design's bullet, the test that pins it, and the lines it may touch ("-" removed, "+" added; a
     * line may carry a prompt's "DATA." prefix). A move rule covers a line only when the same line went the other way too.
     */
    record Rule(String id, String test, String file, String line, boolean move) {
        boolean covers(String f, String l, java.util.Set<String> other) {
            return Pattern.compile(file).matcher(f).find() && Pattern.compile(line).matcher(l).find() && (!move || other.contains(l.substring(2)));
        }
    }

    static Rule r(String id, String test, String file, String line) {
        return new Rule(id, test, file, line, false);
    }

    static final String ANY = "", WEEKLY = "weekly|^render/", F = "^[-+] (DATA\\.)?", Q = "(\\\\\"|&quot;)";   // F: a facts path; Q: a quote as JSON or HTML writes it

    /** Section 5's intended changes as GoldenDump's made-up server shows them. */
    static final List<Rule> RULES = List.of(
            r("E1 no longer goofy: lines with no dk, onFire", "AwardsTest.goofy, RecorderFlowTest",
                    ANY, "^- .*died in a goofy way \\((burned|fall damage)\\): " + Q + "TownFounder (burned to death|fell from a high place)" + Q),
            r("E1 no longer goofy: the winner's reasons line", "AwardsTest.goofy", ANY,
                    "^[-+] (<p>|sections\\[\\]\\.p\\[\\] = \")TownFounder: killed 6 iron golems(; died in a goofy way \\((burned|fall damage)\\): " + Q
                            + "TownFounder (burned to death|fell from a high place|hit the ground too hard)" + Q + ")*(</p>|\")$"),
            r("F1 advancement scores: an unpriced vanilla challenge scores 50", "AwardsTest (price)",
                    WEEKLY, F + "awards\\.golden_egg\\.runners_up\\[\\] = \\[\"Dee_4\",\"unlocked the achievement \\[Very Very Frightening\\]\"\\]$"),
            r("F1 advancement scores: pushed out of the top 3 by them", "AwardsTest (price)",
                    WEEKLY, "^- (DATA\\.)?awards\\.golden_egg\\.runners_up\\[\\] = \\[\"Cara_3\",\"made 25 villager trades\"\\]$"),
            r("D1 friendly-kill reasons for copper_golem and happy_ghast", "ReviewRound2FactsTest (D1 reasons)",
                    "daily", "^\\+ (DATA\\.)?awards\\.headless_chicken\\.runners_up\\[\\] = \\[\"Bob_22\",\"killed (4 happy ghasts|5 copper golems)\"\\]$"),
            r("D1 friendly-kill reasons: pushed out of the top 3 by them", "ReviewRound2FactsTest (D1 reasons)",
                    "daily", "^- (DATA\\.)?awards\\.headless_chicken\\.runners_up\\[\\] = \\[\"(Cara_3\",\"died 3 times|Bob_22\",\"killed Cara_3's wolf)\"\\]$"),
            r("C4 award reasons use StylePrompt.plural", "ReviewRound2FactsTest",
                    ANY, F + "awards\\.headless_chicken\\.runners_up\\[\\] = \\[\"Alice_1\",\"killed 2 (wolfs|wolves)\"\\]$"),
            r("underscores in ride and pet reasons", "AwardsTest (skeleton horse)",
                    WEEKLY, F + "awards\\.headless_chicken\\.runners_up\\[\\] = \\[\"Alice_1\",\"killed Bob_22's tropical[_ ]fish\"\\]$"),
            r("G12 the broke_build meaning", "EditionUnitTest (G12)", "^prompt-", "^[-+] broke_build: (a broke blocks of b's build|blocks of b's build were broken by a, maybe by accident) \\(n = about how many, x = what the Commission thinks it was\\)$"),
            r("G12 the hard-line exception", "EditionUnitTest (G12), ConstructionGateTest", "^prompt-",
                    "^[-+] - Builds are creative work: .* except a \"broke_build\" Police Blotter line,? in its usual friends-messing-around voice(, never saying it was on purpose)?\\.$"),
            r("A9 eggs thrown counts blue and brown eggs", "ReviewRound2FactsTest, EditionUnitTest, MailroomTest",
                    ANY, F + "((today|week|season_totals)\\.Alice_1\\.eggs|chicken_watch\\.(season|today)\\.eggs_thrown|chicken_watch\\.today\\.by_player\\.Alice_1\\.eggs_thrown) = \\d+$"),
            r("A9 eggs thrown: the egg boards", "ReviewRound2FactsTest", ANY, F + "leaders(_today)?\\.eggs\\[\\] = \\[\"Alice_1\",\\d+\\]$"),
            r("A9 eggs thrown: the Egg Lord card", "EditionUnitTest", "^render/players\\.html$", "^[-+] <dd>(920|1,570) <span class=\"rk\">#2</span>$"),
            r("A1, A2 new key killed_by_mob", "UpgradeTest (A2)", ANY, "^\\+ (DATA\\.)?((today|week)\\.[A-Za-z0-9_]+\\.killed_by_mob|owner\\.today\\.killed_by_mob|owner\\.season\\.top_killed_by_mob)(\\.[a-z_]+)? = "),
            r("A1, A5 new key other_stats", "UpgradeTest (A1, A5)", ANY, "^\\+ (DATA\\.)?(today|week)\\.Alice_1\\.other_stats\\.(damage_dealt|open_chest|pot_flower) = \\d+$"),
            new Rule("A5 top-15 order, ties by key", "UpgradeTest (A5)", ANY, F + "(today|week)\\.[A-Za-z0-9_]+\\.(killed|mined|used|crafted|broken)\\.[a-z_]+ = \\d+$", true),
            r("U1 rebased named numbers left out", "UpgradeTest (U1 m1)", WEEKLY, "^- (DATA\\.)?(today|week)\\.Dee_4\\.(blocks_mined|mined_[a-z_]+) = -?\\d+$"),
            r("U1 rebased named numbers left out: their boards", "UpgradeTest (U1 fakes)", WEEKLY, "^- (DATA\\.)?leaders_today\\.(blocks_mined|mined_[a-z_]+)\\[\\] = \\[\"[A-Za-z0-9_]+\",\\d+\\]$"),
            r("U1 \"-\" in Highlights", "UpgradeTest (U1 m1 Highlights)", WEEKLY,"^(- <td>-1060</td>|\\+ <td>-</td>)$"),
            r("U1 stat reasons skipped on rebase days", "UpgradeTest (U1 Awards on a rebase day)", WEEKLY, "^- (DATA\\.)?(awards\\.golden_egg|coolest)\\.reasons\\[\\] = \"mined 7 diamond ore\"$"),
            r("U1 stat reasons skipped: the next reason moves up", "UpgradeTest (U1 Awards on a rebase day)", WEEKLY, "^\\+ (DATA\\.)?(awards\\.golden_egg|coolest)\\.reasons\\[\\] = \"flew 1,500 m with an elytra\"$"),
            r("U1 stat reasons skipped: the winner's reasons line", "UpgradeTest (U1 Awards on a rebase day)", WEEKLY,
                    "^[-+] (<p>|sections\\[\\]\\.p\\[\\] = \")Alice_1: unlocked the achievement \\[Sky(&#x27;|')s the Limit\\]; (mined 7 diamond ore; killed 104 mobs|killed 104 mobs; flew 1,500 m with an elytra)(</p>|\")$"),
            r("1.1.3 links back to index.html", "EditionUnitTest (back to the paper)", "^render/(owner|players)\\.html$",
                    "^(- <a href=\"\\./\"|\\+ <a href=\"index\\.html\")>←&nbsp;back to The Daily Cluck</a>$"),
            r("A6 the owner Other kills row", "EditionUnitTest (A6)", "^render/owner\\.html$", "^\\+ (<tr>|</tr>|<td>Other kills</td>|<td>iron golem 82, rabbit 34</td>)$"),
            r("C3, C4 the watch animal's plural and capitals", "EditionUnitTest (Wanted by the, watchTitle)", "-fish\\.txt$",
                    "^[-+] .*(Tropical_fish Watch|Tropical Fish Watch|happened to (tropical_fishes|tropical fish) today)"),
            r("I1 the maps line (the default voice; the classic voice since the update-day reading)", "VoiceTest (snapshot), EditionUnitTest", "^prompt-", "^[-+] - \"killed\", .* are top lists: a missing item (or number )?is unknown, not zero\\.$"),
            r("D5 the rode_horse meaning", "EditionUnitTest, VoiceTest (snapshot)", "^prompt-", "^[-+] rode_horse: a rode b's (horse \\(x = horse/donkey/\\.\\.\\.\\)|tamed animal \\(x = which one: horse, donkey, nautilus\\.\\.\\.\\))$"),
            r("D3 the kinds desk's three mob-farm lines", "KindDeskTest (D3 lines)", "^kinds-", "^[-+] - (zombie_farm|skeleton_farm|raid_farm): a farm for "),
            r("I3 non-block used items no longer pushed out", "UpgradeTest (I3)", ANY, "^(- (DATA\\.)?(today|week)\\.Bob_22\\.used = \\{\\}|\\+ (DATA\\.)?(today|week)\\.Bob_22\\.used\\.(ender_pearl|bow|fishing_rod) = \\d+)$"),
            r("I3 non-block used items: the game word their ender pearls bring", "UpgradeTest (I3), ReviewRound2FactsTest (PRIV-R2-3)", "^prompt-", "^\\+ - pearled: threw an ender pearl$"),
            r("F2 the tech-tree read matches the real title", "EditionUnitTest (backers tech-tree)", "^prompt-weekly-",
                    "^\\+ - a tech-tree day \\(gear advancements plus better pickaxes\\): Cara_3: \"Isn't It Iron Pick\\?\", iron pickaxe crafted 1$"),
            r("A7 the owner's Diamond spear row", "EditionUnitTest (diamond_spear)", "^render/owner\\.html$", "^\\+ (<td>Diamond spear</td>|<td class=\"n\">85</td>)$"));

    /** Section 5's bullets these outputs cannot show, and where each is checked instead. */
    static final List<String> ELSEWHERE = List.of(
            "construction card and kind goldens from fixture tags, G1-G6, the ground lines and D3's adds: ConstructionTest, KindDeskTest, CaptureTest",
            "every saved kinds answer asked once more (D3): KindDeskTest",
            "the explosion and non-builder alert texts (G7, G12): ConstructionTest",
            "the resume reply after a stop (G0): ConstructionTest, MailroomTest");

    public static void main(String[] a) throws Exception {
        selfCheck();
        Path old = Path.of(a[0]), now = Path.of(a[1]);
        TreeSet<String> files = new TreeSet<>(names(old));
        files.addAll(names(now));
        int unlisted = 0, changed = 0;
        int[] used = new int[RULES.size()];
        for (String f : files) {
            List<String> d = diff(lines(old.resolve(f), f), lines(now.resolve(f), f));
            if (d.isEmpty()) { System.out.println("same     " + f); continue; }
            System.out.println("changed  " + f + " (" + d.size() + " lines)");
            java.util.Set<String> minus = new java.util.HashSet<>(), plus = new java.util.HashSet<>();
            for (String l : d) (l.startsWith("-") ? minus : plus).add(l.substring(2));
            for (String l : d) {
                changed++;
                List<Integer> hit = new ArrayList<>();
                for (int i = 0; i < RULES.size(); i++) if (RULES.get(i).covers(f, l, l.startsWith("-") ? plus : minus)) { hit.add(i); used[i]++; }
                if (hit.isEmpty()) unlisted++;
                System.out.println("  " + (hit.isEmpty() ? "UNLISTED" : RULES.get(hit.get(0)).id()) + "  " + cut(l));
            }
        }
        System.out.println();
        for (int i = 0; i < RULES.size(); i++)
            System.out.println("rule " + RULES.get(i).id() + " (" + RULES.get(i).test() + "): " + used[i] + " lines" + (used[i] == 0 ? ", not reached by the made-up server" : ""));
        for (String e : ELSEWHERE) System.out.println("not in these outputs: " + e);
        System.out.println(files.size() + " files, " + changed + " changed lines, " + unlisted + " unlisted");
        System.out.println(unlisted == 0 ? "PASS golden check: every other key and line keeps its exact value" : "FAIL golden check: " + unlisted + " unlisted changes");
        System.exit(unlisted == 0 ? 0 : 1);
    }

    /** The relative file names under a dump folder. */
    static List<String> names(Path dir) throws Exception {
        try (Stream<Path> s = Files.walk(dir)) {
            return s.filter(Files::isRegularFile).map(p -> dir.relativize(p).toString()).toList();
        }
    }

    /** A file as compared lines (a missing file has none). */
    static List<String> lines(Path p, String name) throws Exception {
        if (!Files.exists(p)) return List.of();
        String text = Files.readString(p, StandardCharsets.UTF_8);
        List<String> out = new ArrayList<>();
        if (name.endsWith(".json")) flat("", JsonParser.parseString(text), out);
        else if (name.endsWith(".html")) out.addAll(List.of(text.replace("><", ">\n<").split("\n")));
        else for (String l : text.split("\n", -1)) {   // a prompt's DATA line as JSON; other lines split at "; ", so a list item shows alone
            JsonElement j = l.startsWith("{") ? parse(l) : null;
            if (j != null && j.isJsonObject()) flat("DATA", j, out); else out.addAll(List.of(l.split("; ")));
        }
        return out;
    }

    static JsonElement parse(String s) {
        try { return JsonParser.parseString(s); } catch (RuntimeException e) { return null; }
    }

    /** One "path = value" line per leaf, in the file's own key order. */
    static void flat(String path, JsonElement e, List<String> out) {
        if (e.isJsonObject() && !e.getAsJsonObject().isEmpty())
            for (var x : e.getAsJsonObject().entrySet()) flat(path.isEmpty() ? x.getKey() : path + "." + x.getKey(), x.getValue(), out);
        else if (e.isJsonArray() && !e.getAsJsonArray().isEmpty())   // no index, so a list that loses one item shows that item only
            for (JsonElement x : e.getAsJsonArray()) if (x.isJsonObject()) flat(path + "[]", x, out); else out.add(path + "[] = " + x);
        else out.add(path + " = " + e);
    }

    /** The removed ("-") and added ("+") lines of a longest-common-subsequence diff, in order. */
    static List<String> diff(List<String> a, List<String> b) {
        int s = 0, ea = a.size(), eb = b.size();
        while (s < ea && s < eb && a.get(s).equals(b.get(s))) s++;
        while (ea > s && eb > s && a.get(ea - 1).equals(b.get(eb - 1))) { ea--; eb--; }
        int n = ea - s, m = eb - s;
        int[][] l = new int[n + 1][m + 1];
        for (int i = n - 1; i >= 0; i--)
            for (int j = m - 1; j >= 0; j--)
                l[i][j] = a.get(s + i).equals(b.get(s + j)) ? l[i + 1][j + 1] + 1 : Math.max(l[i + 1][j], l[i][j + 1]);
        List<String> out = new ArrayList<>();
        int i = 0, j = 0;
        while (i < n || j < m) {
            if (i < n && j < m && a.get(s + i).equals(b.get(s + j))) { i++; j++; }
            else if (i < n && (j == m || l[i + 1][j] >= l[i][j + 1])) out.add("- " + a.get(s + i++));
            else out.add("+ " + b.get(s + j++));
        }
        return out;
    }

    static String cut(String s) {
        return s.length() > 400 ? s.substring(0, 400) + " [...]" : s;
    }

    /** The comparison itself: a moved key and a changed value show, an equal file shows nothing. */
    static void selfCheck() {
        List<String> a = new ArrayList<>(), b = new ArrayList<>(), c = new ArrayList<>();
        flat("", JsonParser.parseString("{\"x\":{\"p\":1,\"q\":[2,3]},\"y\":\"s\"}"), a);
        flat("", JsonParser.parseString("{\"x\":{\"p\":1,\"q\":[2,4]},\"y\":\"s\"}"), b);
        flat("", JsonParser.parseString("{\"x\":{\"q\":[2,3],\"p\":1},\"y\":\"s\"}"), c);
        if (!diff(a, a).isEmpty() || !diff(a, b).equals(List.of("- x.q[] = 3", "+ x.q[] = 4")) || diff(a, c).isEmpty())
            throw new AssertionError("GoldenCheck self-check: " + diff(a, b) + " " + diff(a, c));
        // a listed change passes; an unlisted one, a changed top-list value and a move with no other half do not
        java.util.function.BiPredicate<String, java.util.Set<String>> listed = (l, o) -> RULES.stream().anyMatch(x -> x.covers("facts-daily.json", l, o));
        if (!listed.test("+ today.Alice_1.eggs = 110", java.util.Set.of()) || listed.test("+ today.Alice_1.deaths = 3", java.util.Set.of("today.Alice_1.deaths = 3"))
                || listed.test("+ today.Alice_1.killed.slime = 4", java.util.Set.of("today.Alice_1.killed.slime = 3")) || !listed.test("+ today.Alice_1.killed.slime = 3", java.util.Set.of("today.Alice_1.killed.slime = 3")))
            throw new AssertionError("GoldenCheck self-check: the rules");
    }
}
