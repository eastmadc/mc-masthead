package io.github.eastmadc.masthead.construction;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import io.github.eastmadc.masthead.collect.Mobs;
import io.github.eastmadc.masthead.config.Settings;
import io.github.eastmadc.masthead.content.Fixtures;
import io.github.eastmadc.masthead.edition.GoldenTool;
import io.github.eastmadc.masthead.writer.Spend;
import io.github.eastmadc.masthead.writer.Writer;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static io.github.eastmadc.masthead.construction.ConstructionTest.ALEX;
import static io.github.eastmadc.masthead.construction.ConstructionTest.STEVE;
import static io.github.eastmadc.masthead.construction.ConstructionTest.X;
import static io.github.eastmadc.masthead.construction.ConstructionTest.Y;
import static io.github.eastmadc.masthead.construction.ConstructionTest.Z;

/**
 * The kinds desk (AI build kinds) and how the fold uses its answers: parsing, vetoes, the 30-card cap, the card's privacy,
 * the label > AI > rules > guess order, the two-edition wait, the cache on the site, and a regression fixture of 22
 * builds (numbers and block keys only) with recorded AI answers. Plain main(), a stub writer, no network.
 */
public final class KindDeskTest {
    static int ok = 0;

    static void t(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
        ok++;
    }

    /** A writer that answers from a string (or fails), and remembers what it was sent. */
    static final class Stub implements Writer {
        String reply;
        Exception fail;
        int calls;
        String system, user;

        Stub(String reply) { this.reply = reply; }

        @Override public String name() { return "stub"; }

        @Override public String write(String system, String user, Duration timeout) throws Exception {
            calls++;
            this.system = system;
            this.user = user;
            if (fail != null) throw fail;
            return reply;
        }
    }

    public static void main(String[] args) throws Exception {
        ids();
        parsing();
        foldOrder();
        cardsAndPrivacy();
        previewNeverSaves();
        reprintAfterListChange();
        kindsNeverBuild();
        budget();
        fixture();
        mobFarms();
        reAsk();
        throughFoldAndAnalyze();
        newMobCards();
        siteCards();
        System.out.println("KindDeskTest: " + ok + " checks passed");
    }

    static final Path GOLDEN = Path.of("src/test/golden/kinds");

    /**
     * The 22 fixture cards, in order (ids A..V), with key info as the server would give it. Never regenerated from a server's
     * folder: they hold the public export's made-up numbers, which p4-r1, p4-r2 and run1 answered. G1, G2, G6, G10 and G13 change
     * no block's class in them; how the new key info changes real cards is read at release, in the re-ask's site-cards before and after.
     */
    static List<KindDesk.Card> fixtureCards() throws Exception {
        JsonArray a = JsonParser.parseString(Files.readString(GOLDEN.resolve("cards.json"))).getAsJsonArray();
        Map<String, Integer> ki = new HashMap<>();
        List<KindDesk.Card> out = new ArrayList<>();
        for (int i = 0; i < a.size(); i++) {
            JsonObject j = a.get(i).getAsJsonObject().deepCopy();
            t(j.remove("id").getAsString().equals(KindDesk.id(i)), "fixture ids are the desk's stand-in ids");
            for (String k : j.getAsJsonObject("materials_net").keySet())
                ki.put(k, KeyRules.info(k, Set.of("wheat", "carrots", "potatoes", "beetroots", "melon_stem", "pumpkin_stem").contains(k) ? Set.of("crops") : Set.of()));
            out.add(KindDesk.card(100 + i, j, ki));
        }
        return out;
    }

    // ------------------------------------------------------------ the answer
    static void parsing() throws Exception {
        List<KindDesk.Card> cards = fixtureCards();
        for (String junk : new String[] {null, "", "I can't help with that.", "{not json", "[1,2]", "{\"A\":\"house\"}"})
            t(KindDesk.read(junk, cards, Map.of()).isEmpty(), "junk answer: nothing kept: " + junk);
        var got = KindDesk.read("Here you go:\n```json\n{\"A\": {\"kind\": \"Mob_Farm \", \"second\": \"tower\", \"confidence\": \"high\"}}\n```\nDone.", cards, Map.of());
        t(got.size() == 1 && got.get(100).kind().equals("mob_farm") && got.get(100).confidence().equals("high"), "fenced JSON, any case: " + got);
        got = KindDesk.read("{\"A\":{\"kind\":\"palace\",\"second\":\"tower\",\"confidence\":\"high\"},\"E\":{\"kind\":\"mine_tunnel\",\"second\":\"build\"},"
                + "\"ZZ\":{\"kind\":\"house\"},\"W\":{\"kind\":\"house\"}}", cards, Map.of());
        t(got.size() == 1 && got.get(100).kind().equals("tower") && got.get(100).confidence().equals("low"), "off-list kind: second, at low confidence: " + got);
        t(!got.containsKey(104), "off-list kind and second (\"build\"): no AI kind");
        // vetoes: one builder is never a base; 8 chests are not storage; a 9-high build is no tower
        got = KindDesk.read("{\"D\":{\"kind\":\"base\",\"second\":\"house\",\"confidence\":\"medium\"},\"E\":{\"kind\":\"base\",\"second\":\"storage\"},"
                + "\"I\":{\"kind\":\"tower\",\"second\":\"farm\",\"confidence\":\"sure\"},\"K\":{\"kind\":\"bee_farm\"},\"P\":{\"kind\":\"bee_farm\"},"
                + "\"R\":{\"kind\":\"farm\",\"second\":\"decoration\"},\"G\":{\"kind\":\"villager_breeder\"},\"B\":{\"kind\":\"base\"}}", cards, Map.of());
        t(got.get(103).kind().equals("house") && got.get(103).confidence().equals("low"), "base veto -> second: " + got.get(103));
        t(!got.containsKey(104), "base veto, storage veto -> the rules decide");
        t(got.get(108).kind().equals("farm") && got.get(110).kind().equals("bee_farm") && !got.containsKey(115), "tower and bee farm vetoes");
        t(got.get(117).kind().equals("decoration") && got.get(106).kind().equals("villager_breeder") && got.get(101).kind().equals("base"), "crop veto; villagers never vetoed; 5 builders make a base");
        // the call: one write, every card, a failure is a note
        Stub w = new Stub("{\"A\":{\"kind\":\"mob_farm\",\"second\":\"tower\",\"confidence\":\"medium\"}}");
        List<String> notes = new ArrayList<>();
        Map<String, List<String>> adds = SiteCards.adds();
        var ask = KindDesk.ask(w, cards, Duration.ofSeconds(150), notes, adds);
        t(adds.get("zombie_farm").contains("frostbite") && w.calls == 1 && w.system.equals(KindDesk.rules(adds)) && w.user.startsWith("BUILDS:\n[") && w.user.contains("\"id\":\"V\"") && ask.size() == 1,
                "one call for every card: " + ask);
        t(notes.equals(List.of("build kinds: AI named 1 of 22 builds; rules used for the rest")), "a short answer is a note: " + notes);
        w.fail = new java.io.IOException("timeout");
        notes.clear();
        t(KindDesk.ask(w, cards, Duration.ofSeconds(150), notes, Map.of()).isEmpty() && notes.equals(List.of("build kinds: AI unavailable (IOException); rules used")), "failure: a note");
        t(KindDesk.ask(w, List.of(), Duration.ofSeconds(150), notes, Map.of()).isEmpty() && w.calls == 2, "no cards: no call");
        for (String k : Kinds.ALL) t(KindDesk.RULES.contains("\n- " + k + ": "), "the prompt defines " + k);
        t(!KindDesk.RULES.contains("tunnel") && !KindDesk.RULES.contains("flying_machine") && !KindDesk.RULES.contains("evidence"), "R10/R11: dropped kinds, no evidence");
    }

    static KindDesk.Ask ask(String kind, SiteIndex.Site s) {
        return new KindDesk.Ask(kind, "medium", s.net, KindDesk.top5(s.mats), "");
    }

    // ------------------------------------------------------------ label > AI > rules > guess, and the waits
    static void foldOrder() throws Exception {
        ConstructionTest.Sc s = new ConstructionTest.Sc().notice(STEVE);
        ConstructionTest.house(s, STEVE, X, Y, Z);
        s.fold();
        SiteIndex.Site site = s.idx.sites.firstEntry().getValue();
        t(site.permit != null && site.kind.equals("house") && site.aiKind == null, "printed, rules say house");
        s.ai = Map.of(site.id, ask("base", site));
        s.fold();
        t(site.kind.equals("base") && site.aiKind.equals("base") && site.aiAsked.equals("2026-11-03") && site.aiTop5.size() == 5,
                "R3: the first AI kind applies at once, even on a printed build");
        t(!"high".equals(s.fr.out.get(site.id).confidence), "R1: an AI kind the rules don't back is hedged");
        s.ai = Map.of(site.id, ask("storage", site));
        s.fold();
        t(site.kind.equals("base") && "storage".equals(site.kindPending) && site.aiKind.equals("storage"), "R3: a later AI change waits");
        s.ai = Map.of();   // the re-ask failed: the saved AI kind still counts
        s.fold();
        t(site.kind.equals("storage") && site.aiKind.equals("storage"), "R3: it applies after two editions");
        // only a mob kind whose own mob is the top death, at medium or high confidence, skips the wait; these all wait
        List<String> top5 = KindDesk.top5(site.mats);
        for (KindDesk.Ask shut : List.of(new KindDesk.Ask("hoglin_farm", "medium", site.net, top5, ""),   // no deaths
                new KindDesk.Ask("mob_farm", "high", site.net, top5, "zombie"),                          // no death proves the general kind
                new KindDesk.Ask("hoglin_farm", "low", site.net, top5, "hoglin"),                        // a low answer
                new KindDesk.Ask("iron_farm", "high", site.net, top5, "cow"),
                new KindDesk.Ask("zombie_farm", "high", site.net, top5, "hoglin"),                       // another mob's deaths
                new KindDesk.Ask("house", "high", site.net, top5, "hoglin"))) {                          // not a farm
            s.ai = Map.of(site.id, shut);
            s.fold();
            t(site.kind.equals("storage") && shut.kind().equals(site.kindPending), "this answer waits two papers: " + shut + " printed " + site.kind);
        }
        // a printed build where hoglins die in numbers does not keep its old kind for one more paper
        s.ai = Map.of(site.id, new KindDesk.Ask("hoglin_farm", "medium", site.net, top5, "hoglin"));
        s.fold();
        t(site.kind.equals("hoglin_farm") && site.kindPending == null, "a mob farm kind its deaths show applies at once: " + site.kind);
        s.ai = Map.of(site.id, ask("storage", site));
        s.fold();
        s.ai = Map.of();
        s.fold();
        t(site.kind.equals("storage"), "back to storage for the checks below");
        s.fold();
        t(site.kind.equals("storage"), "R3: a failed re-ask keeps the old AI kind, never the rules'");
        s.req(STEVE, "kind", "tower");
        s.ai = Map.of(site.id, ask("garden", site));
        s.fold();
        t(site.kind.equals("tower") && "high".equals(s.fr.out.get(site.id).confidence) && site.aiKind.equals("storage"), "the builder's label beats the AI");
        s.ai = Map.of();

        // R9: an answer for a different build is ignored
        s = new ConstructionTest.Sc().notice(STEVE);
        ConstructionTest.house(s, STEVE, X, Y, Z);
        s.fold();
        site = s.idx.sites.firstEntry().getValue();
        s.ai = Map.of(site.id, new KindDesk.Ask("base", "high", site.net * 2, KindDesk.top5(site.mats), ""));
        s.fold();
        t(site.aiKind == null && site.kind.equals("house"), "R9: net more than 25% off: ignored");
        s.ai = Map.of(site.id, new KindDesk.Ask("base", "high", site.net, List.of("a", "b", "c", "d", "oak_planks"), ""));
        s.fold();
        t(site.aiKind == null && site.kind.equals("house"), "R9: under 3 of the top 5 materials the same: ignored");
        // R1: an AI kind the rules back at 1.5x for 2 folds is high
        s.ai = Map.of(site.id, ask("house", site));
        s.fold();
        s.ai = Map.of();
        s.fold();
        t(site.aiKind.equals("house") && "high".equals(s.fr.out.get(site.id).confidence), "R1: AI and rules agree: high");
        // F1: the AI's own "low" is kept, on the day of the answer and after
        s.ai = Map.of(site.id, new KindDesk.Ask("house", "low", site.net, KindDesk.top5(site.mats), ""));
        s.fold();
        String lowDay = s.fr.out.get(site.id).confidence;
        s.ai = Map.of();
        s.fold();
        t(site.kind.equals("house") && "low".equals(lowDay) && "low".equals(s.fr.out.get(site.id).confidence), "F1: a low AI answer stays low: " + lowDay + ", "
                + s.fr.out.get(site.id).confidence);

        // R4: a stored "build" is no kind; a shape guess is low
        s = new ConstructionTest.Sc().notice(STEVE);
        s.box(STEVE, "oak_planks", X, Y, Z, X + 9, Y + 5, Z + 9);
        s.fold();
        site = s.idx.sites.firstEntry().getValue();
        t(site.kind.equals("house") && "low".equals(s.fr.out.get(site.id).confidence) && s.entry(0).get("kind").getAsString().equals("house"),
                "no rule: the shape's guess, at low confidence: " + site.kind);
        site.kind = "build";
        site.kindStreak = 7;
        site.kindPending = null;
        s.fold();
        t(site.kind.equals("house") && site.kindStreak == 1, "R4: a saved \"build\" counts as no kind");

        // R8: a taken-down build is never sent, and keeps its last kind
        s = new ConstructionTest.Sc().notice(STEVE);
        s.box(STEVE, "oak_planks", X, Y, Z, X + 9, Y + 5, Z + 9);
        s.fold();
        site = s.idx.sites.firstEntry().getValue();
        s.boxBreak(STEVE, "oak_planks", X, Y, Z, X + 9, Y + 5, Z + 9, 500);
        s.fold();
        t(site.retired && site.kind.equals("house"), "taken down, kind kept");
        t(KindDesk.cards(s.idx, s.prefs, s.fr, cfg(s)).isEmpty(), "R8: a retired build is never sent");
        s.fold();
        t(s.fr.out.get(site.id).demolitionNow && s.entry(0).get("tag").getAsString().equals("demolition") && s.entry(0).get("kind").getAsString().equals("house")
                && KindDesk.cards(s.idx, s.prefs, s.fr, cfg(s)).isEmpty(), "R8: nor on its demolition notice, which keeps its kind");
    }

    static Fold.Cfg cfg(ConstructionTest.Sc s) {
        return new Fold.Cfg(s.c, s.hidden, s.day.minusDays(1), ConstructionTest.KEY_INFO);   // the date of the fold just run
    }

    // ------------------------------------------------------------ which builds, in what order, and what the card holds
    static void cardsAndPrivacy() throws Exception {
        ConstructionTest.Sc s = new ConstructionTest.Sc();
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 35; i++) names.add(String.format("Stand_In%02d", i));
        s.notice(names.toArray(new String[0]));
        for (int i = 0; i < 35; i++) ConstructionTest.hut(s, names.get(i), X + 40 * i, Y, Z, "oak_planks");
        s.fold();
        List<KindDesk.Card> cards = KindDesk.cards(s.idx, s.prefs, s.fr, cfg(s));
        t(s.idx.sites.size() == 35 && cards.size() == KindDesk.MAX_CARDS, "R10: at most 30 cards: " + cards.size());
        Stub w = new Stub("{}");
        KindDesk.ask(w, cards, Duration.ofSeconds(1), new ArrayList<>(), Map.of());
        t(w.user.contains("\"id\":\"AD\"") && !w.user.contains("\"id\":\"AE\""), "R10: ids A..AD");
        // a build asked recently is not due; one that grew a lot is
        SiteIndex.Site one = s.idx.sites.firstEntry().getValue();
        one.aiKind = "house"; one.aiConf = "high"; one.aiNet = one.net; one.aiTop5 = KindDesk.top5(one.mats); one.aiAsked = s.day.minusDays(1).toString();
        LocalDate today = s.day;
        t(KindDesk.due(one, one.net, today), "an answer from the old 20-kind list is asked again");
        one.aiList = Kinds.LIST;
        t(!KindDesk.due(one, one.net, today) && KindDesk.due(one, one.net * 2, today) && KindDesk.due(one, one.net / 2, today), "R8: re-ask on 25% growth or shrinkage");
        t(!KindDesk.due(one, one.net, today.plusDays(12)) && KindDesk.due(one, one.net, today.plusDays(13)), "R8: re-ask after 14 days");
        one.aiConf = "low";
        t(KindDesk.due(one, one.net, today), "R8: a low answer is re-asked after a day");
        one.aiConf = "high";
        one.aiTop5 = List.of("oak_planks", "a", "b", "c", "d");
        t(KindDesk.due(one, one.net, today), "R8: re-ask when 2 of the top 5 materials changed");
        // a same-day reprint reuses today's answers, but not one from an older kinds list (it is asked again)
        one.aiAsked = today.toString();
        t(KindDesk.today(s.idx, today.toString(), Map.of(), true).containsKey(one.id), "a reprint reuses today's answer");
        one.aiList = Kinds.LIST - 1;
        t(!KindDesk.today(s.idx, today.toString(), Map.of(), true).containsKey(one.id), "a reprint asks again after the kinds list changed");
        t(KindDesk.today(s.idx, today.toString(), Map.of(), false).get(one.id).list() == Kinds.LIST - 1, "the real fold keeps that answer, under its own list");
        one.aiList = Kinds.LIST;

        // through the real practice fold: today's news first; the card holds numbers and block keys only
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        LocalDate d1 = ConstructionIOTest.D1, d2 = ConstructionIOTest.D2;
        r.req(STEVE, "noticed", null);
        r.req(ALEX, "noticed", null);
        ConstructionTest.house(r.sc, STEVE, X, Y, Z);
        r.req(STEVE, "name", "Castle Grayskull");
        ConstructionTest.hut(r.sc, ALEX, X + 200, Y, Z + 300, "oak_planks");
        r.flush(d1);
        r.fold(d1, true);
        for (int i = 0; i < 20; i++) r.sc.place(STEVE, "oak_planks", X + i % 10, Y + 6, Z + 1 + i / 10);   // the house grows, with no news
        r.req(ALEX, "done", null);                                                                       // the hut has news (a ribbon)
        r.flush(d2);
        cards = practice(r, d2);
        SiteIndex idx = r.sites();
        t(cards.size() == 2 && idx.sites.get(cards.get(0).site()).crew.contains(r.sc.id(ALEX).toString()), "today's news first, before a later-grown build");
        t("Castle Grayskull".equals(idx.sites.get(cards.get(1).site()).name), "the house has a name");
        String text = KindDesk.prompt(cards.stream().map(KindDesk.Card::shown).toList(), Map.of());
        for (String bad : List.of(STEVE, ALEX, "Grayskull", String.valueOf(X), String.valueOf(Z), String.valueOf(X + 200), r.sc.id(STEVE).toString()))
            t(!text.contains(bad), "the card never holds " + bad);
        t(cards.get(1).shown().keySet().equals(Set.of("net_blocks", "height_blocks", "footprint_blocks", "occupied_4x4_columns", "dimension", "builders",
                "building_days", "pct_placed_blocks_in_slime_chunks", "blocks_placed_over_air_or_fluid", "water_buckets_poured", "materials_net")), "card keys");
        // a labelled build or a private builder's build is never sent
        r.req(STEVE, "kind", "house");
        r.req(ALEX, "private", null);
        t(practice(r, d2).isEmpty(), "labelled and private builds are not sent");
    }

    /** The kinds desk's practice fold on the real files (it writes nothing). */
    static List<KindDesk.Card> practice(ConstructionIOTest.Rig r, LocalDate d) {
        List<KindDesk.Card> cards = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        t(r.io.analyze(job(r, d, false, Map.of(), cards), notes) == null && notes.isEmpty(), "practice fold: " + notes);
        return cards;
    }

    // ------------------------------------------------------------ the files: a practice fold and a preview save nothing
    static void previewNeverSaves() throws Exception {
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        r.req(STEVE, "noticed", null);
        ConstructionTest.house(r.sc, STEVE, X, Y, Z);
        LocalDate d1 = ConstructionIOTest.D1;
        r.flush(d1);
        List<KindDesk.Card> cards = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        t(r.io.analyze(job(r, d1, false, Map.of(), cards), notes) == null && cards.size() == 1 && notes.isEmpty(), "practice fold: one card");
        t(r.read("sites.json") == null && !Files.exists(r.dir.resolve("out").resolve("preview.json")), "practice fold: nothing written");
        Map<Integer, KindDesk.Ask> ai = KindDesk.ask(new Stub("{\"A\":{\"kind\":\"villager_breeder\",\"second\":\"house\",\"confidence\":\"medium\"}}"),
                cards, Duration.ofSeconds(1), notes, Map.of());
        Path pv = r.io.analyze(job(r, d1, false, ai, null), notes);
        t(Files.readString(pv).contains("\"kind\":\"villager_breeder\"") && r.read("sites.json") == null, "a preview prints the answer but saves nothing");
        Path out = r.io.analyze(job(r, d1, true, ai, null), notes);
        String saved = r.read("sites.json");
        t(Files.readString(out).contains("\"kind\":\"villager_breeder\"") && saved.contains("\"ai_kind\":\"villager_breeder\"") && saved.contains("\"ai_asked\":\"" + d1 + "\""),
                "the published fold saves the AI kind on the build");
        r.req(STEVE, "done", null);   // a ribbon, so the next paper has an entry that shows the kind
        Path pv2 = r.io.analyze(job(r, d1.plusDays(1), false, Map.of(), null), notes);
        t(r.read("sites.json").equals(saved) && Files.readString(pv2).contains("villager_breeder"), "the next preview reads the saved kind and changes no file");
    }

    // ------------------------------------------------------------ a same-day reprint after the kinds list grew
    static void reprintAfterListChange() throws Exception {
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        r.req(STEVE, "noticed", null);
        ConstructionTest.house(r.sc, STEVE, X, Y, Z);
        LocalDate d1 = ConstructionIOTest.D1;
        r.flush(d1);
        List<KindDesk.Card> cards = new ArrayList<>();
        List<String> notes = new ArrayList<>();
        r.io.analyze(job(r, d1, false, Map.of(), cards), notes);
        r.io.analyze(job(r, d1, true, KindDesk.read("{\"A\":{\"kind\":\"villager_breeder\",\"confidence\":\"medium\"}}", cards, Map.of()), null), notes);
        String saved = r.read("sites.json"), now = "\"ai_list\":" + Kinds.LIST, old = "\"ai_list\":" + (Kinds.LIST - 1);
        t(saved.contains(now), "the morning paper saves the list it asked from");
        Files.writeString(r.dir.resolve("sites.json"), saved.replace(now, old));   // the plugin was updated: the morning's answer is from the older list
        cards.clear();
        r.io.analyze(job(r, d1, false, Map.of(), cards), notes);
        t(cards.size() == 1, "the reprint asks the build again: " + cards.size());
        Path out = r.io.analyze(job(r, d1, true, Map.of(), null), notes);   // no new answer came (the AI call failed)
        saved = r.read("sites.json");
        t(Files.readString(out).contains("\"kind\":\"villager_breeder\"") && saved.contains("\"ai_kind\":\"villager_breeder\""), "the reprint keeps the morning's kind");
        t(saved.contains(old), "still under the older list, so the build is asked again tomorrow");
        out = r.io.analyze(job(r, d1, true, KindDesk.read("{\"A\":{\"kind\":\"trading_hall\",\"confidence\":\"medium\"}}", cards, Map.of()), null), notes);
        saved = r.read("sites.json");
        t(Files.readString(out).contains("\"kind\":\"trading_hall\"") && saved.contains("\"ai_kind\":\"trading_hall\"") && saved.contains(now), "a new answer wins, under the new list");
        t(notes.isEmpty(), "no notes: " + notes);
    }

    static ConstructionIO.Job job(ConstructionIOTest.Rig r, LocalDate d, boolean publish, Map<Integer, KindDesk.Ask> ai, List<KindDesk.Card> cards) {
        return job(r, d, publish, ai, cards, Map.of());
    }

    // ------------------------------------------------------------ "build" never leaves Kinds
    static void kindsNeverBuild() {
        Random rnd = new Random(7);
        for (int i = 0; i < 20000; i++) {
            int[] v = new int[26];
            for (int j = 0; j < v.length; j++) v[j] = rnd.nextInt(j == 0 ? 6000 : 400);
            Kinds.M m = new Kinds.M(v[0] + 1, v[1], v[2], v[3], v[4], v[5], v[6], v[7], v[8], v[9], v[10], v[11], v[12], v[13], v[14], v[15], v[16], v[17],
                    v[18], v[19], v[20], v[21], v[22], v[23], v[24], v[25] % 101);
            String f = Kinds.fallback(m), k = Kinds.kind(m);
            if (!Kinds.ALL.contains(f) || !(k.equals("build") || Kinds.ALL.contains(k))) t(false, "a kind outside the list: " + f + " / " + k + " for " + m);
        }
        t(true, "fallback: always a listed kind");
        for (String k : Kinds.ALL) t(!Kinds.display(k).matches("(?i).*\\b(build|structure)\\b.*"), "display " + k);
    }

    // ------------------------------------------------------------ R7: a paid writer skips the kinds call when money is short
    static void budget() throws Exception {
        Path f = Files.createTempDirectory("spend").resolve("spend.json");
        Spend sp = new Spend(f, 10, m -> { });
        t(!sp.low() && !new Spend(f, 0, m -> { }).low(), "no ledger yet: room left; no budget: never low");
        Files.writeString(f, "{\"month\":\"" + YearMonth.now() + "\",\"usd\":8.99}");
        t(!sp.low(), "over 10% left");
        Files.writeString(f, "{\"month\":\"" + YearMonth.now() + "\",\"usd\":9.01}");
        t(sp.low(), "under 10% left");
        Files.writeString(f, "{\"month\":\"" + YearMonth.now() + "\",\"usd\":1,\"pending\":true}");
        t(sp.low(), "an unsettled request");
        Files.writeString(f, "broken");
        t(sp.low(), "an unreadable ledger");
    }

    // ------------------------------------------------------------ the 22 fixture builds (invented), with sample AI answers
    static void fixture() throws Exception {
        List<KindDesk.Card> cards = fixtureCards();
        // the sample answers use the first list's names; these four were renamed, the dropped ones (mine_tunnel, flying_machine) stay
        Map<String, String> renamed = Map.of("crop_farm", "farm", "villager_trading_hall", "trading_hall", "flower_garden", "garden", "redstone_machine", "redstone");
        Map<String, String> expect = Map.of(
                "run1.txt", "mob_farm base storage house house house house trading_hall farm auto_farm bee_farm mob_farm auto_farm farm bridge garden auto_farm "
                        + "decoration slime_farm decoration redstone decoration",
                "p4-r1.txt", "mob_farm base storage house house house trading_hall trading_hall farm auto_farm bee_farm item_collector auto_farm farm bridge garden "
                        + "auto_farm trading_hall slime_farm decoration redstone decoration",
                "p4-r2.txt", "mob_farm base storage house house house house trading_hall farm auto_farm bee_farm slime_farm auto_farm farm bridge garden auto_farm "
                        + "trading_hall slime_farm decoration redstone decoration");
        for (Map.Entry<String, String> e : expect.entrySet()) {
            String raw = Files.readString(GOLDEN.resolve(e.getKey()));
            for (Map.Entry<String, String> n : renamed.entrySet()) raw = raw.replace("\"" + n.getKey() + "\"", "\"" + n.getValue() + "\"");
            Map<Integer, KindDesk.Ask> got = KindDesk.read(raw, cards, Map.of());
            List<String> kinds = new ArrayList<>();
            for (KindDesk.Card c : cards) kinds.add(got.containsKey(c.site()) ? got.get(c.site()).kind() : "-");
            t(String.join(" ", kinds).equals(e.getValue()), e.getKey() + ": " + kinds);
        }
        // the hard cases: a big one-builder home, the shared base, the chest hall
        Map<Integer, KindDesk.Ask> run1 = KindDesk.read(Files.readString(GOLDEN.resolve("run1.txt")), cards, Map.of());
        t(run1.get(103).kind().equals("house") && cards.get(3).crew() == 1 && cards.get(3).net() == 1623, "1-builder 1623-block home: base vetoed, house");
        t(run1.get(101).kind().equals("base") && cards.get(1).crew() >= 3, "shared build: base");
        t(run1.get(102).kind().equals("storage") && cards.get(2).chests() >= 173, "173-chest build: storage");
        // G4: a room of 20 copper chests is storage, and copper chests reach the card's notable blocks
        KindDesk.Card copper = KindDesk.card(200, JsonParser.parseString("{\"net_blocks\":300,\"builders\":1,\"height_blocks\":5,"
                + "\"materials_net\":{\"oak_planks\":280,\"copper_chest\":20}}").getAsJsonObject(), Map.of());
        Map<Integer, KindDesk.Ask> cs = KindDesk.read("{\"A\":{\"kind\":\"storage\",\"second\":\"house\",\"confidence\":\"high\"}}", List.of(copper), Map.of());
        t(cs.get(200).kind().equals("storage") && cs.get(200).confidence().equals("high"), "G4: 20 copper chests: storage (high): " + cs);
        t(KindDesk.notable("weathered_copper_chest", KeyRules.BUILT), "G4: a copper chest is a notable block");
        // the operator's check: GoldenTool kinds prints this exact prompt, with the mob-farm lines the plugin sends on the newest fixture
        List<JsonObject> shown = cards.stream().map(KindDesk.Card::shown).toList();
        JsonArray file = new JsonArray();
        shown.forEach(file::add);
        Path f = Files.createTempFile("cards", ".json");
        Files.writeString(f, file.toString());
        String printed = printed(() -> GoldenTool.main(new String[] {"kinds", f.toString()}));
        String p = KindDesk.prompt(shown, SiteCards.adds());
        t(printed.equals(p + System.lineSeparator()), "GoldenTool kinds prints the prompt the plugin sends");
        t(p.startsWith(KindDesk.rules(SiteCards.adds()) + "\n\nBUILDS:\n[{\"id\":\"A\",\"net_blocks\":2868,") && p.contains("{\"id\":\"V\",") && !p.contains("\"id\":\"W\""), "the production prompt");
        t(line(p, "zombie_farm").contains("frostbite"), "the operator sees frostbite in the zombie_farm line: " + line(p, "zombie_farm"));
    }

    interface Run { void run() throws Exception; }

    /** What r prints on System.out. */
    static String printed(Run r) throws Exception {
        PrintStream was = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try { r.run(); } finally { System.setOut(was); }
        return out.toString(StandardCharsets.UTF_8);
    }

    /** The prompt's line for kind ("- zombie_farm: ..."). */
    static String line(String prompt, String kind) {
        for (String l : prompt.split("\n")) if (l.startsWith("- " + kind + ": ")) return l;
        return "";
    }

    // ------------------------------------------------------------ D3: mobs the server's tags add to the mob-farm kinds
    /** Every real mob these cases name; each must be in the newest fixture, so a typo cannot pass as "not on this version". */
    static final List<String> NAMED = List.of("zombie", "frostbite", "parched", "zoglin", "wither_skeleton", "illusioner", "zombified_piglin", "zombie_horse",
            "camel_husk", "zombie_nautilus");

    /**
     * J1(b): every hand set of game ids in construction is in some committed fixture (the MOB_KIND seeds: mobFarms, D0).
     * J1(e): from each older fixture to the newest, no natural block turns built and no mob loses a group.
     */
    static void ids() throws Exception {
        List<String> p = new ArrayList<>(io.github.eastmadc.masthead.content.Ids.check("block", KindDesk.NOTABLE, "KindDesk.NOTABLE"));
        for (Field f : KeyRules.class.getDeclaredFields())   // every key set, a new one too; TAGS holds tag names (J1(c))
            if (java.lang.reflect.Modifier.isStatic(f.getModifiers()) && f.getType() == Set.class && !f.getName().equals("TAGS")) {
                f.setAccessible(true);
                @SuppressWarnings("unchecked") Set<String> keys = (Set<String>) f.get(null);
                p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", keys, "KeyRules." + f.getName()));
            }
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("entity_type", Features.SPAWNER_MOBS, "Features.SPAWNER_MOBS"));
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", Features.CROPS.values().stream().flatMap(List::stream).toList(), "Features.CROPS"));
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", Features.SHARED, "Features.SHARED"));
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", Features.STATION.keySet(), "Features.STATION"));
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", Families.KNOWN_WOODS.stream().map(w -> w + "_planks").toList(), "Families.KNOWN_WOODS"));
        p.addAll(io.github.eastmadc.masthead.content.Ids.check("block", Families.ODD.keySet(), "Families.ODD"));
        t(p.isEmpty(), String.join("\n", p));
        List<JsonObject> all = Fixtures.each();
        JsonObject newest = all.get(all.size() - 1);
        Map<String, Integer> now = ConstructionTest.info(ConstructionTest.names(newest));
        Map<String, Set<String>> groups = ConstructionTest.groups(newest);
        for (JsonObject f : all.subList(0, all.size() - 1)) {
            ConstructionTest.info(ConstructionTest.names(f)).forEach((k, was) -> {
                if (natural(was) && now.containsKey(k)) t(natural(now.get(k)), "J1(e): " + k + " was natural on " + ConstructionTest.ver(f) + " and counts as built on " + ConstructionTest.ver(newest));
            });
            ConstructionTest.groups(f).forEach((m, g) -> {
                if (groups.containsKey(m)) t(groups.get(m).containsAll(g), "J1(e): " + m + " was " + g + " on " + ConstructionTest.ver(f) + " and is " + groups.get(m) + " on " + ConstructionTest.ver(newest));
            });
        }
    }

    /** J2 (facts.UpgradeTest.futureContent): what construction makes of made-up new mobs and blocks. */
    public record Future(boolean walkerFarm, String zombieLine, boolean soilGround, boolean mossPlant, List<String> crystalBreaks) {}

    /**
     * rime_walker x300 against the mob-farm kinds and the zombie_farm prompt line, from these mob groups; frozen_soil,
     * rime_moss and rime_crystal through the plugin's block loop, with fixture f's tags and known-blocks.txt plus these lines;
     * and the Blotter after someone digs 30 rime_crystal under another player's build.
     */
    public static Future future(JsonObject f, Map<String, Set<String>> groups, Map<String, String> moreKnown) {
        Map<String, List<String>> adds = Materials.mobAdds(groups);
        Map<String, String> known = new HashMap<>(Materials.known());
        known.putAll(moreKnown);
        Map<String, Set<String>> hits = ConstructionTest.hits(f);
        Map<String, Set<String>> n = Materials.infos(List.of("frozen_soil", "rime_moss", "rime_crystal"), k -> hits.getOrDefault(k, Set.of()), k -> false, known);
        ConstructionTest.KEY_INFO.put("rime_crystal", KeyRules.info("rime_crystal", n.get("rime_crystal")));
        ConstructionTest.Sc s = new ConstructionTest.Sc().notice(STEVE, ALEX);
        s.box(STEVE, "oak_planks", X, Y, Z, X + 9, Y + 5, Z + 9);
        s.fold();
        s.boxBreak(ALEX, "rime_crystal", X, Y - 1, Z, X + 9, Y - 1, Z + 2, 30);
        s.fold();
        ConstructionTest.use(Fixtures.newest());
        return new Future(fitting(died("{\"rime_walker\":300}"), adds).equals(List.of("zombie_farm")), line(KindDesk.rules(adds), "zombie_farm"),
                (KeyRules.info("frozen_soil", n.get("frozen_soil")) & KeyRules.GROUND) != 0, KeyRules.cls(KeyRules.info("rime_moss", n.get("rime_moss"))) == KeyRules.PLANT,
                s.blotter().asList().stream().map(Object::toString).toList());
    }

    /** Not a block Masthead counts as someone's build. */
    static boolean natural(int info) { return KeyRules.cls(info) != KeyRules.BUILT || (info & KeyRules.GROUND) != 0; }

    /** A card whose deaths are the JSON given (biggest first) over a spawning floor. */
    static KindDesk.Card died(String deaths) {
        return KindDesk.card(300, JsonParser.parseString("{\"net_blocks\":400,\"builders\":1,\"height_blocks\":12,"
                + "\"materials_net\":{\"cobblestone\":300,\"cobblestone_slab\":100},\"mobs_died_here_7d\":" + deaths + "}").getAsJsonObject(), Map.of());
    }

    /** The mob kinds a card fits. */
    static List<String> fitting(KindDesk.Card c, Map<String, List<String>> adds) {
        return KindDesk.MOB_KIND.keySet().stream().filter(k -> KindDesk.fits(k, c, adds)).sorted().toList();
    }

    static void mobFarms() {
        Set<String> newest = ConstructionTest.groups(Fixtures.newest()).keySet(), seeds = new HashSet<>();
        for (String m : NAMED) t(newest.contains(m), "D3: " + m + " is a mob in the newest fixture");
        KindDesk.MOB_KIND.values().forEach(seeds::addAll);
        // J1(b): a seed the newest game dropped stays for older servers (a kept line); only a typo fails
        List<String> p = io.github.eastmadc.masthead.content.Ids.check("entity_type", seeds, "KindDesk.MOB_KIND seeds");
        t(p.isEmpty(), String.join("\n", p));
        List<String> markers = List.of("{zombie_farm}", "{skeleton_farm}", "{raid_farm}");
        List<Map<String, List<String>>> maps = new ArrayList<>(List.of(Map.of()));
        int exact = 0;
        for (JsonObject f : Fixtures.each()) {
            String v = ConstructionTest.ver(f);
            Set<String> mobs = ConstructionTest.groups(f).keySet();
            Map<String, List<String>> adds = Materials.mobAdds(ConstructionTest.groups(f));
            maps.add(adds);
            for (String[] c : new String[][] {{"frostbite", "zombie_farm"}, {"parched", "skeleton_farm"}, {"zoglin", "zombie_farm"}, {"wither_skeleton", "skeleton_farm"}}) {
                if (!mobs.contains(c[0])) continue;
                KindDesk.Card card = died("{\"" + c[0] + "\":300}");
                t(!seeds.contains(c[0]) && fitting(card, adds).equals(List.of(c[1])), "D3 on " + v + ": " + c[0] + " x300 fits " + c[1] + ": " + fitting(card, adds));
                t(KindDesk.shownByDeaths(new KindDesk.Ask(c[1], "medium", 400, card.top5(), c[0]), adds), "D3 on " + v + ": " + c[0] + " deaths show " + c[1]);
            }
            if (mobs.contains("frostbite")) {
                t(fitting(died("{\"zombie\":200,\"frostbite\":150}"), adds).equals(List.of("zombie_farm")), "D3 on " + v + ": zombie 200 + frostbite 150 is a zombie farm");
                Map<Integer, KindDesk.Ask> got = KindDesk.read("{\"A\":{\"kind\":\"zombie_farm\",\"second\":\"tower\",\"confidence\":\"high\"}}",
                        List.of(died("{\"frostbite\":300}")), adds);
                t(got.get(300).kind().equals("zombie_farm") && got.get(300).confidence().equals("high"), "D3 on " + v + ": the answer for a frostbite farm stands: " + got);
            }
            t(fitting(died("{\"zombified_piglin\":300}"), adds).equals(List.of("gold_farm")), "D3 on " + v + ": zombified_piglin stays with gold_farm");
            for (String m : List.of("zombie_horse", "camel_husk", "zombie_nautilus"))
                if (mobs.contains(m)) t(fitting(died("{\"" + m + "\":300}"), adds).isEmpty(), "D3 on " + v + ": " + m + " fits no mob farm");
            // the prompt's lines
            String rules = KindDesk.rules(adds);
            for (String[] c : new String[][] {{"zombie_farm", "frostbite"}, {"zombie_farm", "zoglin"}, {"skeleton_farm", "parched"}, {"skeleton_farm", "wither_skeleton"},
                    {"raid_farm", "illusioner"}})
                if (mobs.contains(c[1])) t(line(rules, c[0]).contains(c[1].replace('_', ' ')), "D3 on " + v + ": the " + c[0] + " line names " + c[1] + ": " + line(rules, c[0]));
            if (v.equals("26.4")) {
                exact++;
                t(line(rules, "zombie_farm").equals("- zombie_farm: a farm for zombie, husk, drowned, zombie villager, frostbite or zoglin"),
                        "D3 on 26.4: the exact zombie_farm line: " + line(rules, "zombie_farm"));
            }
        }
        t(exact == 1, "D3: the 26.4 fixture's line was checked");
        // no adds (and Mobs.NONE, where the groups could not be read): the seeds alone
        Map<String, List<String>> none = Materials.mobAdds(Mobs.NONE);
        t(none.isEmpty(), "D3: Mobs.NONE adds nothing: " + none);
        t(fitting(died("{\"zombie\":300}"), none).equals(List.of("zombie_farm")), "D3: with no adds a zombie is still a zombie farm");
        for (String m : List.of("frostbite", "rime_walker")) t(fitting(died("{\"" + m + "\":300}"), none).isEmpty(), "D3: with no adds " + m + " fits no mob farm");
        String zf = line(KindDesk.rules(none), "zombie_farm");
        t(zf.equals("- zombie_farm: a farm for zombie, husk, drowned or zombie villager") && !zf.contains("frostbite") && !zf.contains("zoglin"), "D3: no adds, seeds only: " + zf);
        String[] base = KindDesk.RULES.split("\n");
        for (Map<String, List<String>> m : maps) {
            String[] got = KindDesk.rules(m).split("\n");
            t(got.length == base.length, "D3: the same lines");
            for (int i = 0; i < base.length; i++) {
                String b = base[i];
                t(markers.stream().noneMatch(got[i]::contains), "D3: no marker left: " + got[i]);
                t(markers.stream().anyMatch(b::contains) || got[i].equals(b), "D3: every other line is RULES': " + got[i]);
            }
        }
    }

    /** A 1.0.3 answer is asked once more: list 3 is older than 4, with nothing else changed. */
    static void reAsk() {
        ConstructionTest.Sc s = new ConstructionTest.Sc().notice(STEVE);
        ConstructionTest.house(s, STEVE, X, Y, Z);
        s.fold();
        SiteIndex.Site a = s.idx.sites.firstEntry().getValue();
        a.mobsDied = Production.add(null, s.day.minusDays(1).toString(), Map.of("frostbite", 200));
        a.aiKind = "mob_farm"; a.aiConf = "high"; a.aiNet = a.net; a.aiTop5 = KindDesk.top5(a.mats); a.aiProd = "frostbite"; a.aiAsked = s.day.minusDays(1).toString();
        a.aiList = 3;
        t(KindDesk.due(a, a.net, s.day), "D3: a 1.0.3 answer (list 3) is asked again");
        a.aiList = 4;
        t(!KindDesk.due(a, a.net, s.day), "D3: a list-4 answer with nothing changed is not");
    }

    /**
     * A printed build with a 1.0.3 answer (house, high, list 3) where frostbite die: quiet otherwise, so only the list bump makes
     * it due. Built on day d - 1, folded and published, then the answer is saved and the deaths land on day d.
     */
    static ConstructionIOTest.Rig frostbiteHouse(LocalDate d) throws Exception {
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        r.req(STEVE, "noticed", null);
        ConstructionTest.house(r.sc, STEVE, X, Y, Z);
        r.flush(d.minusDays(1));
        r.fold(d.minusDays(1), true);
        SiteIndex idx = r.sites();
        SiteIndex.Site a = idx.sites.firstEntry().getValue();
        t(a.permit != null, "D3: the house is printed");
        a.aiKind = "house"; a.aiConf = "high"; a.aiList = 3; a.aiProd = "frostbite"; a.aiAsked = d.minusDays(1).toString(); a.aiNet = a.net; a.aiTop5 = KindDesk.top5(a.mats);
        Files.writeString(r.dir.resolve("sites.json"), idx.write());
        r.io.appendRaw(Production.line(Map.of((long) a.id << 20, new int[] {200}), new String[] {"frostbite"}), d);
        return r;
    }

    static ConstructionIO.Job job(ConstructionIOTest.Rig r, LocalDate d, boolean publish, Map<Integer, KindDesk.Ask> ai, List<KindDesk.Card> cards,
                                  Map<String, List<String>> adds) {
        return new ConstructionIO.Job(d, publish, r.c, r.hidden, ConstructionTest.KEY_INFO, d, new AtomicInteger(ConstructionIO.RUNNING), Map.of(), ai, cards, adds);
    }

    /** The adds reach the desk and the fold on the real path: Construction.fold, ConstructionIO.analyze's Cfg, and Construction.analyze. */
    static void throughFoldAndAnalyze() throws Exception {
        Map<String, List<String>> adds = SiteCards.adds();
        LocalDate d = ConstructionIOTest.D2;
        ConstructionIOTest.Rig r = frostbiteHouse(d);
        Stub w = new Stub("{\"A\":{\"kind\":\"zombie_farm\",\"confidence\":\"medium\"}}");
        List<String> notes = new ArrayList<>();
        Construction.fold(r.io, job(r, d, true, Map.of(), null, adds), w, Duration.ofSeconds(1), notes);
        SiteIndex.Site a = r.sites().sites.firstEntry().getValue();
        t(w.calls == 1 && w.system.equals(KindDesk.rules(adds)) && notes.isEmpty(), "D3 fold: the desk is sent rules(adds): " + notes);
        t("zombie_farm".equals(a.kind) && a.kindPending == null && a.aiList == Kinds.LIST, "D3 fold: the frostbite farm is a zombie farm at once: " + a.kind + " pending " + a.kindPending);

        // Construction.analyze builds the Job from its Materials, which carry the adds
        d = Construction.editionDate(Settings.defaults());   // analyze's Job takes today from the clock
        r = frostbiteHouse(d);
        Field uf = Class.forName("sun.misc.Unsafe").getDeclaredField("theUnsafe");
        uf.setAccessible(true);
        Object unsafe = uf.get(null);
        Construction c = (Construction) unsafe.getClass().getMethod("allocateInstance", Class.class).invoke(unsafe, Construction.class);
        Materials m = new Materials();
        m.keyInfo = ConstructionTest.KEY_INFO;
        m.mobAdds = adds;
        ProductionTest.set(c, "folderOk", true);
        ProductionTest.set(c, "mat", m);
        ProductionTest.set(c, "io", r.io);
        ProductionTest.set(c, "slimeSeeds", Map.of());
        Settings sd = Settings.defaults();
        Settings on = new Settings(sd.paper(), sd.tone(), sd.owner(), sd.privacy(), sd.schedule(), sd.writer(), sd.web(), new Settings.Features(true, true, false, true, 3, "", false, true),
                sd.alerts(), r.c);
        w = new Stub("{\"A\":{\"kind\":\"zombie_farm\",\"confidence\":\"medium\"}}");
        c.analyze(on, d, true, notes, w);
        t(w.calls == 1 && w.system.equals(KindDesk.rules(adds)) && notes.isEmpty(), "D3 analyze: the desk is sent rules(adds): " + notes);
        t("zombie_farm".equals(r.sites().sites.firstEntry().getValue().kind), "D3 analyze: a zombie farm");
    }

    /** The release reading's cards (GoldenTool kinds new-mobs.json) look like the plugin's: no key a card cannot carry, and deaths. */
    static void newMobCards() throws Exception {
        Set<String> keys = new HashSet<>(Set.of("mobs_died_here_7d"));
        for (var e : JsonParser.parseString(Files.readString(GOLDEN.resolve("cards.json"))).getAsJsonArray()) keys.addAll(e.getAsJsonObject().keySet());
        JsonArray a = JsonParser.parseString(Files.readString(GOLDEN.resolve("new-mobs.json"))).getAsJsonArray();
        t(a.size() == 3, "D3: three release cards");
        for (var e : a) t(keys.containsAll(e.getAsJsonObject().keySet()) && e.getAsJsonObject().has("mobs_died_here_7d"), "D3: a release card's keys: " + e.getAsJsonObject().keySet());
    }

    /** SiteCards folds as the plugin does: the hide list with state.yml's other names, and keyInfo through the shared loop. */
    static void siteCards() throws Exception {
        // Kai renamed to Kai2 and built before the owner copied the new name into config.yml
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        r.req("Kai2", "noticed", null);
        r.req("fellow_kai", "noticed", null);
        ConstructionTest.house(r.sc, "Kai2", X, Y, Z);
        ConstructionTest.house(r.sc, "fellow_kai", X + 200, Y, Z + 300);
        r.flush(ConstructionIOTest.D1);
        Path data = r.dir.getParent();
        Files.writeString(data.resolve("config.yml"), "privacy:\n  hide-players: [Kai]\nconstruction:\n  default-level: public\n");
        Files.writeString(data.resolve("state.yml"), "hidden-uuids:\n  " + r.sc.id("Kai2") + ": [Kai, Kai2]\n");
        SiteCards.Out out = SiteCards.run(r.dir, ConstructionIOTest.D1, Map.of());
        t(out.lines().stream().filter(l -> l.contains(" = build ")).count() == 1, "SiteCards: a hidden player's new name gives no card: " + out.lines());

        // a cobblestone shelter whose only home block is a straw bed: a home through the shared loop's bed shape, so not "utility"
        r = new ConstructionIOTest.Rig();
        r.req(STEVE, "noticed", null);
        r.sc.box(STEVE, "cobblestone", X, Y, Z, X + 9, Y + 2, Z + 9);
        r.sc.place(STEVE, "straw_bed", X + 4, Y + 3, Z + 4);
        r.flush(ConstructionIOTest.D1);
        Files.writeString(r.dir.getParent().resolve("config.yml"), "construction:\n  default-level: public\n");
        out = SiteCards.run(r.dir, ConstructionIOTest.D1, Map.of());
        t(out.lines().stream().filter(l -> l.contains(" = build ")).count() == 1 && out.prompt().contains("\"straw_bed\":1"), "SiteCards: a straw-bed shelter gives a card with its bed: " + out.lines());
    }
}
