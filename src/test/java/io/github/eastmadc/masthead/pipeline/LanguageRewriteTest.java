package io.github.eastmadc.masthead.pipeline;

import java.nio.file.Files;
import java.nio.file.Path;

import static io.github.eastmadc.masthead.pipeline.PipelineTest.check;
import static io.github.eastmadc.masthead.pipeline.PipelineTest.lastTry;

public final class LanguageRewriteTest {
    public static void main(String[] args) throws Exception {
        Path root = Files.createTempDirectory("language-rewrite");
        String good = "<h2>The Test Post</h2><h3>Front page</h3>"
                + "<p>Alice_1 logged in and did a few things today, and the cows are nervous about it all.</p>";
        String first = good + "<p>Water sucked the boat under.</p>";
        String fixed = good + "<p>Water pulled the boat under.</p>";
        String chat = "I removed 4,321 and the word sucked.\n";
        String[] direct = lastTry(root.resolve("direct"), false, chat + good, fixed);
        check(direct[0].startsWith("AI") && direct[3].equals("1") && !direct[1].contains("4,321")
                && !direct[1].contains("sucked"), "writer chat triggered a rewrite: " + direct[2]);
        String[] rewrite = lastTry(root.resolve("rewrite"), false, first, chat + fixed);
        String[] salvage = lastTry(root.resolve("salvage"), false, first, first);
        check(rewrite[0].startsWith("AI") && rewrite[3].equals("2") && rewrite[1].contains("Water pulled")
                && !rewrite[1].contains("sucked"), "expected the clean rewrite after two drafts: " + rewrite[0] + " drafts=" + rewrite[3]);
        check(rewrite[2].contains("word filter") && !rewrite[2].contains("sucked"), "unsafe or missing filter notice: " + rewrite[2]);
        check(salvage[0].startsWith("AI") && salvage[3].equals("3") && salvage[1].contains("the cows are nervous")
                && !salvage[1].contains("the boat"), "expected only the bad line cut after three drafts: " + salvage[0] + " drafts=" + salvage[3]);
    }
}
