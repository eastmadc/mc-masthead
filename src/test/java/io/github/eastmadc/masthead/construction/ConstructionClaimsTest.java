package io.github.eastmadc.masthead.construction;

import io.github.eastmadc.masthead.config.Settings;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.entity.Player;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static io.github.eastmadc.masthead.construction.ConstructionTest.*;

/** What the paper can attribute to a builder, and what a builder can hide. */
public final class ConstructionClaimsTest {
    public static void main(String[] args) throws Exception {
        List<String> cases = args.length == 0 ? List.of("old", "mixed", "tnt", "alert", "earlier", "shared", "fresh",
                "secret", "unsecret", "creative") : List.of(args);
        for (String name : cases) switch (name) {
            case "old" -> oldWall();
            case "mixed", "tnt", "alert" -> sharedCube(name);
            case "earlier", "shared", "fresh" -> firstHome(name);
            case "secret", "unsecret" -> missingPosition(name);
            case "creative" -> creative();
            default -> throw new IllegalArgumentException(name);
        }
        System.out.println("ConstructionClaimsTest: " + ok + " checks passed");
    }

    static void oldWall() {
        Sc s = new Sc().notice(STEVE, ALEX);
        // An extension against an untracked wall at Z. Another old wall at Z+2 shares the extension's cubes.
        for (int x = X; x < X + 20; x++) for (int y = Y; y < Y + 10; y++) {
            MinuteMaps.Acc a = s.place(STEVE, "oak_planks", x, y, Z + 1);
            MinuteMaps.against(a, s.w, x, y, Z + 1, x, y, Z);
        }
        s.fold();
        t(s.idx.sites.size() == 1 && s.idx.sites.firstEntry().getValue().existing, "extension to an old build");
        s.boxBreak(ALEX, "oak_planks", X, Y, Z + 2, X + 19, Y + 9, Z + 2, 25);
        s.fold();
        t(s.blotter().isEmpty(), "old blocks attributed to the extension's builder: " + s.blotter());
    }

    static void sharedCube(String cause) {
        Sc s = new Sc().notice(STEVE, ALEX, SAM);
        s.box(STEVE, "oak_planks", X, Y, Z, X + 9, Y + 5, Z + 9);
        // The roof and the layer beneath occupy the same cubes. Steve placed the lower layer first.
        s.box(ALEX, "oak_planks", X, Y + 6, Z, X + 9, Y + 6, Z + 9);
        s.fold();
        int count = cause.equals("alert") ? 100 : 25;
        for (int i = 0; i < count; i++) {
            if (cause.equals("tnt")) s.lose("tnt", SAM, "oak_planks", X + i % 10, Y + 6, Z + i / 10);
            else s.brk(SAM, "oak_planks", X + i % 10, Y + 6, Z + i / 10);
        }
        s.fold();
        t(s.blotter().isEmpty(), cause + ": Alex's roof attributed to Steve: " + s.blotter());
        if (count == 100) t(s.alerts().size() == 1, "large damage still reaches the owner");
    }

    static void firstHome(String who) {
        Sc s = new Sc().notice(STEVE, ALEX);
        if (who.equals("earlier")) s.prefs.opened = "2026-10-02";
        if (who.equals("shared")) s.prefs.get(s.id(STEVE).toString()).hadSite = true;
        house(s, STEVE, X, Y, Z);
        if (!who.equals("earlier")) s.box(ALEX, "oak_planks", X, Y - 1, Z, X + 10, Y - 1, Z + 8);
        s.fold();
        t(s.entries().size() == 1 && s.entry(0).getAsJsonArray("builders").size() == (who.equals("earlier") ? 1 : 2),
                "one house with the expected builders: " + s.entries());
        boolean fresh = who.equals("fresh");
        t(s.entry(0).get("tag").getAsString().equals(fresh ? "new_resident" : "permit")
                && s.awards().size() == (fresh ? 2 : 0), who + ": " + s.entries() + " awards " + s.awards());
    }

    static void missingPosition(String op) {
        Sc s = new Sc().notice(STEVE);
        house(s, STEVE, X, Y, Z);
        boolean secret = op.equals("unsecret");
        if (secret) s.reqAt(STEVE, "secret", X + 2, Y + 1, Z + 2);
        s.fold();
        SiteIndex.Site site = s.idx.sites.firstEntry().getValue();
        t(site.secretBy.contains(s.id(STEVE).toString()) == secret, "initial visibility");
        s.req(STEVE, op, null);
        s.fold();
        t(site.secretBy.contains(s.id(STEVE).toString()) == secret, op + " without a position changed the last build");
    }

    static void creative() throws Exception {
        ConstructionIOTest.Rig r = new ConstructionIOTest.Rig();
        Construction c = ProductionTest.bare(r.io);
        Settings d = Settings.defaults();
        ProductionTest.set(c, "settings", new Settings(d.paper(), d.tone(), d.owner(), d.privacy(), d.schedule(), d.writer(), d.web(),
                new Settings.Features(false, true, false, true, 3, "", false, true), d.alerts()));
        List<String> replies = new ArrayList<>();
        Player p = (Player) Proxy.newProxyInstance(Player.class.getClassLoader(), new Class<?>[]{Player.class},
                (proxy, method, values) -> switch (method.getName()) {
                    case "getName" -> STEVE;
                    case "getUniqueId" -> r.sc.id(STEVE);
                    case "hasMetadata" -> false;
                    case "getGameMode" -> GameMode.CREATIVE;
                    case "sendMessage" -> { replies.add(PlainTextComponentSerializer.plainText().serialize((Component) values[0])); yield null; }
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        for (String op : List.of("secret", "unsecret")) new BuildCommands(c).command(p, new String[]{op});
        t(r.io.drain(5000, 5000), "requests drained");
        t(replies.size() == 2 && replies.stream().allMatch(msg -> msg.contains("survival")) && r.read("requests.jsonl") == null,
                "creative should explain how to retry without queuing a request: " + replies);
    }
}
