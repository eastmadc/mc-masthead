package io.github.eastmadc.masthead.edition;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Reads one stats snapshot folder (vanilla world/stats/*.json + usercache.json) into per-player season rows
 * (port of load_stats). Used by the player-cards and owner pages; pure file reading, no server needed.
 */
public final class StatsReader {
    private StatsReader() {}

    /** One player's season numbers. Scalars are Long (counts) or Double (scaled: minutes, meters, damage). */
    public static final class Row {
        public final Map<String, Number> v = new LinkedHashMap<>();
        public final Map<String, Long> killed = new LinkedHashMap<>(), mined = new LinkedHashMap<>(), used = new LinkedHashMap<>(),
                crafted = new LinkedHashMap<>();

        public double d(String k) {
            Number n = v.get(k);
            return n == null ? 0 : n.doubleValue();
        }

        public boolean isFloat(String k) {
            return v.get(k) instanceof Double;
        }
    }

    /** As load(dir), without the players in privacy.hide-players (any case): they are on no page and in no ranking. */
    public static Map<String, Row> load(Path dir, java.util.Collection<String> hidden) {
        Map<String, Row> out = load(dir);
        java.util.Set<String> h = new java.util.HashSet<>();
        for (String n : hidden) h.add(n.toLowerCase(java.util.Locale.ROOT));
        out.keySet().removeIf(n -> h.contains(n.toLowerCase(java.util.Locale.ROOT)));
        return out;
    }

    /** The snapshot's name cache (usercache.json): UUID -> the name the player had when it was taken. */
    public static Map<String, String> names(Path dir) {
        Map<String, String> names = new LinkedHashMap<>();
        try {
            String t = MailDesk.readText(dir.resolve("usercache.json"));
            if (t != null) {
                for (JsonElement u : PyJson.loads(t).getAsJsonArray()) {
                    if (!u.isJsonObject()) continue;
                    JsonObject o = u.getAsJsonObject();
                    String n = PyJson.strOr(o.get("name"), "");
                    if (Py.isName(n) && PyJson.isStr(o.get("uuid"))) names.put(o.get("uuid").getAsString(), n);
                }
            }
        } catch (RuntimeException e) {
            // like Python: no names, no rows
        }
        return names;
    }

    /** Through the facts' own reader (Stats.load), so the cards, the facts and offline /stats agree. */
    public static Map<String, Row> load(Path dir) {
        Map<String, Row> out = new LinkedHashMap<>();
        io.github.eastmadc.masthead.facts.Stats.load(dir).forEach((n, s) -> {
            Row r = new Row();
            r.v.putAll(s.nums);
            r.killed.putAll(s.maps.get("killed"));
            r.mined.putAll(s.maps.get("mined"));
            r.used.putAll(s.maps.get("used"));
            r.crafted.putAll(s.maps.get("crafted"));
            out.put(n, r);
        });
        return out;
    }
}
