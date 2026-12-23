package io.github.eastmadc.masthead.edition;

import com.google.gson.JsonObject;
import io.github.eastmadc.masthead.config.Settings;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;

import static io.github.eastmadc.masthead.edition.EditionUnitTest.t;

public final class EditorialChecksTest {
    private static final LocalDate DAY = LocalDate.of(2026, 11, 6);

    public static void main(String[] args) throws Exception {
        for (String test : args.length == 0 ? List.of("replies", "headline", "names") : List.of(args)) {
            switch (test) {
                case "replies" -> replies();
                case "headline" -> headline();
                case "names" -> names();
                default -> throw new IllegalArgumentException(test);
            }
        }
    }

    private static void replies() {
        JsonObject facts = PyJson.loads("""
                {"season_totals":{"Kai_Ore":{}, "TownFounder":{}},
                 "mailbag_candidates":[{"id":"2026-11-05-000000d1", "from":"Kai_Ore",
                    "kind":"letter", "text":"The mine stairs need a railing."}]}
                """).getAsJsonObject();
        String desk = """
                {"printed":[{"id":"2026-11-05-000000d1", "quote":"The mine stairs need a railing.",
                    "reply_html":"<p>%s</p>"}], "held":[], "concern":[]}
                """;
        for (String line : List.of("Kai_Ore should watch their step.", "TownFounder should watch his step.")) {
            var result = MailDesk.validate(facts, desk.formatted(line), true, TestSettings.coop(), DAY);
            t(result.printed.size() == 1 && result.letters.getFirst().contains(line), "valid reply held: " + result.held);
        }
        for (String[] pair : List.of(
                new String[]{"Kai_Ore should watch his step.", "Kai_Ore should watch their step."},
                new String[]{"Kai_Ore is a careful guy.", "Kai_Ore is a careful player."},
                new String[]{"You guys keep falling, so yes.", "You players keep falling, so yes."},
                new String[]{"The stairs guys have been told.", "The stairs players have been told."},
                new String[]{"Every man for themselves down there.", "Every player for themselves down there."})) {
            var result = MailDesk.validate(facts, desk.formatted(pair[0]), true, TestSettings.coop(), DAY);
            t(result.printed.size() == 1 && result.held.isEmpty() && result.letters.getFirst().contains(pair[1])
                    && result.letters.getFirst().contains("The mine stairs need a railing."), "lost or misquoted reply: " + pair[0]);
        }
        for (String line : List.of("Kai_Ore says he needs steps.", "TownFounder should watch her step.")) {
            var result = MailDesk.validate(facts, desk.formatted(line), true, TestSettings.coop(), DAY);
            t(result.held.size() == 1 && result.printed.isEmpty() && result.letters.isEmpty(), "printed a guess: " + line);
        }
    }

    private static void headline() throws Exception {
        Path dir = Files.createTempDirectory("headline");
        String paper = "<h2>Railings for the mine</h2><h3>Front page</h3>"
                + "<p>The mine stairs now have a railing. The miners can finally carry their tools with both hands.</p>";
        String draft = "Here is the corrected edition:\n" + paper + "\nI fixed the numbers.";
        var inputs = new Render.Inputs(dir.resolve("editions"), dir.resolve("stats"), dir.resolve("printed.jsonl"), null);
        var result = Render.render(TestSettings.coop(), new JsonObject(), DAY, draft, null, inputs, DAY);
        t(result.usedAi(), "the paper fell back: " + result.warnings());
        for (String page : List.of(result.archiveHtml(), result.indexHtml())) {
            t(page.contains("Railings for the mine") && page.contains("both hands."), "lost the headline or last sentence");
            t(!page.contains("Here is the corrected edition") && !page.contains("I fixed the numbers"), "printed writer chat");
        }
        for (String tail : List.of("<h3>Sign-off</h3>See you at spawn.", "<strong>Alex</strong> won.")) {
            var signoff = Render.render(TestSettings.coop(), new JsonObject(), DAY, paper + tail, null, inputs, DAY);
            t(signoff.usedAi() && signoff.archiveHtml().contains(tail) && signoff.indexHtml().contains(tail),
                    "lost the end of the article: " + tail);
        }
        for (String lead : List.of("<h1>Canal opens</h1>", "<h3>Canal opens</h3>", "<p>Canal opens</p>")) {
            var article = Render.render(TestSettings.coop(), new JsonObject(), DAY,
                    "Here is the paper:\n" + lead + "<p>First boat arrived.</p>" + paper, null, inputs, DAY);
            t(article.usedAi() && article.fragment().contains("Canal opens") && article.fragment().contains("First boat arrived.")
                    && !article.fragment().contains("Here is the paper") && !article.fragment().contains("<h1>"), "lost lead: " + lead);
        }
        var subhead = Render.render(TestSettings.coop(), new JsonObject(), DAY,
                "Here is the paper:\n" + paper.substring(paper.indexOf("<h3>")), null, inputs, DAY);
        t(subhead.usedAi() && !subhead.fragment().contains("Here is the paper"), "printed chat above an h3");
        var blocked = Render.render(Settings.defaults(), new JsonObject(), DAY,
                "Water su<strong>cked</strong> the boat under." + paper, null, inputs, DAY);
        t(!blocked.usedAi() && !blocked.gate().isEmpty(), "lost the start of a filtered word");
        var shortDraft = Render.render(TestSettings.coop(), new JsonObject(), DAY,
                "Here is the corrected edition. ".repeat(4) + "<h2>Too short</h2>", null, inputs, DAY);
        t(!shortDraft.usedAi(), "writer chat counted toward the minimum length");
    }

    private static void names() {
        var players = List.of("Ethan", "Stone");
        t(WordGate.namesIn("E t h a n visited Stone's farm.", players).equals(players), "lost spaced or possessive names");
        var bedrock = List.of(".Tin_Kettle");
        for (String line : List.of(".Tin_Kettle", "tin.kettle", "Tin Kettles farm", "T1nKettle")) {
            t(WordGate.namesIn(line, bedrock).equals(bedrock), "missed Bedrock name: " + line);
        }
        for (String line : List.of("Ask @Ethan", "@E t h a n", "Eth@n")) {
            t(WordGate.namesIn(line, players).equals(List.of("Ethan")), "missed name: " + line);
        }
        t(WordGate.namesIn("@Tin_Kettle", bedrock).equals(bedrock), "missed Bedrock mention");
        var hits = WordGate.namesIn("The wall needs more than cobblestone. Ethan123 and Red_Stone helped.", players);
        t(hits.isEmpty(), "ordinary words named hidden players: " + hits);
    }
}
