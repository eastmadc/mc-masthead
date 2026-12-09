import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.SharedConstants;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.Bootstrap;
import net.minecraft.stats.ServerStatsCounter;
import net.minecraft.stats.StatFormatter;
import net.minecraft.stats.Stats;
import net.minecraft.util.datafix.DataFixers;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/**
 * The fixer probe (DESIGN.md, 'New game content and Minecraft updates'): runs every stats file in inputs.json through this server jar's own stats loader
 * (its DataFixer, then its codec) and saver, offline, and records how the jar's formatter prints each custom stat.
 * tools/content.sh compiles it against the extracted server jar and runs it from an empty folder; build.sh and CI never do.
 *   FixProbe <inputs.json> <registries.json> <out folder>   writes outputs.json and units.json there
 */
public final class FixProbe {
    public static void main(String[] a) throws Exception {
        SharedConstants.tryDetectVersion();
        Bootstrap.bootStrap();
        JsonObject in = JsonParser.parseString(Files.readString(Path.of(a[0]))).getAsJsonObject(), out = new JsonObject();
        for (Map.Entry<String, JsonElement> e : in.entrySet()) {
            Counter c = new Counter();
            c.parse(DataFixers.getDataFixer(), e.getValue());
            out.add(e.getKey(), c.json());
        }
        JsonObject formatters = new JsonObject(), stats = new JsonObject(), units = new JsonObject();
        Map.of("DEFAULT", StatFormatter.DEFAULT, "DIVIDE_BY_TEN", StatFormatter.DIVIDE_BY_TEN, "DISTANCE", StatFormatter.DISTANCE, "TIME", StatFormatter.TIME)
                .forEach((k, f) -> formatters.addProperty(k, f.format(123457)));
        JsonObject reg = JsonParser.parseString(Files.readString(Path.of(a[1]))).getAsJsonObject();
        for (String id : reg.getAsJsonObject("minecraft:custom_stat").getAsJsonObject("entries").keySet()) {
            Identifier key = BuiltInRegistries.CUSTOM_STAT.getValue(Identifier.parse(id));   // the registered instance: StatType keys by identity
            if (key == null || !Stats.CUSTOM.contains(key)) throw new IllegalStateException("registries.json lists " + id + ", but Stats.CUSTOM has no such stat");
            stats.addProperty(id, Stats.CUSTOM.get(key).format(123457));
        }
        units.add("formatters", formatters);
        units.add("stats", stats);
        Path dir = Path.of(a[2]);
        Files.writeString(dir.resolve("outputs.json"), new GsonBuilder().create().toJson(out));
        Files.writeString(dir.resolve("units.json"), new GsonBuilder().create().toJson(units));
    }

    /** The game's own counter with its save form opened up. The file it names does not exist, so it starts empty. */
    static final class Counter extends ServerStatsCounter {
        Counter() { super(null, Path.of("no-such-stats-file.json")); }

        JsonElement json() { return toJson(); }
    }
}
