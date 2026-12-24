// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder: the server calls (docs/APP-API.md "Deck Builder"). call() needs no HTTP, so the tests use it as the page does. */
final class BuilderApi {
    private BuilderApi() {}

    private static final AtomicBoolean WARMING = new AtomicBoolean();
    private static volatile boolean warm;

    static JsonObject api(HttpCall ex, String path, String method, BracketAnalyzer.Data data, Path dataDir) throws Exception {
        OptimizerPrices.setDir(dataDir);
        ScryfallBulk.setDir(dataDir);
        if (!LiveGame.forgeReady()) {
            JsonObject o = AppServer.error("the card database is still loading; try again in a few seconds");
            o.addProperty("loading", true);
            return o;
        }
        JsonObject q = new JsonObject();
        if (method.equals("POST")) {
            String body = new String(IoCompat.readAll(ex.getRequestBody()), StandardCharsets.UTF_8);
            try { if (!body.isBlank()) q = JsonParser.parseString(body).getAsJsonObject(); }
            catch (RuntimeException e) { return AppServer.error("the body is not valid JSON"); }
        } else if (!path.equals("/api/builder/options")) return AppServer.error("this call needs POST");
        return call(path.substring("/api/builder/".length()), q, data);
    }

    /** null = no such call. */
    static JsonObject call(String route, JsonObject q, BracketAnalyzer.Data data) {
        try {
            return switch (route) {
                case "options" -> options();
                case "suggest" -> CommanderPick.suggest(req(q, data), str(q, "colours"), yes(q, "beginner"), 5);
                case "build" -> DeckBuilder.build(req(q, data));
                case "swap" -> swap(q, data);
                case "trim" -> DeckBuilder.trim(req(q, data), deck(q));
                default -> null;
            };
        } catch (DeckBuilder.Cant c) {
            JsonObject o = AppServer.error(c.getMessage());
            o.addProperty("cant", true);
            return o;
        }
    }

    /** The styles and what is loaded; also gets everything ready in the background, so the first build is quick too. */
    private static JsonObject options() {
        if (!warm && WARMING.compareAndSet(false, true)) {
            Thread t = new Thread(() -> { try { BuilderPool.warm(); warm = true; } catch (RuntimeException e) { System.err.println("Deck Builder: " + e); } finally { WARMING.set(false); } }, "deck-builder");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY);
            t.start();
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("ready", warm);
        o.add("styles", BuilderStyles.catalog());
        o.addProperty("prices", ScryfallBulk.hasCards());
        return o;
    }

    private static JsonObject swap(JsonObject q, BracketAnalyzer.Data data) {
        Map<String, Integer> cards = deck(q);
        BuilderPool.Card out = BuilderPool.find(str(q, "out") == null ? "" : str(q, "out"));
        if (out == null || cards.isEmpty()) throw new DeckBuilder.Cant("Say which card should go (\"out\") and send the deck as it is now (\"deck\").");
        DeckBuilder.Req r = req(q, data);
        r.keep = new ArrayList<>();
        DeckBuilder.State s = DeckBuilder.resume(r, cards);
        JsonArray a = new JsonArray();
        for (BuilderPool.Card c : DeckBuilder.instead(s, out, 3)) a.add(BuilderAnswer.card(s, c, c.pile(), 1, BuilderAnswer.why(s, c)));
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("out", out.name);
        o.add("instead", a);
        return o;
    }

    private static Map<String, Integer> deck(JsonObject q) {
        Map<String, Integer> cards = new LinkedHashMap<>();
        if (q.has("deck") && q.get("deck").isJsonObject()) for (Map.Entry<String, JsonElement> e : q.getAsJsonObject("deck").entrySet()) cards.put(e.getKey(), Math.max(1, Math.min(300, whole(e.getValue(), "deck"))));
        return cards;
    }

    static DeckBuilder.Req req(JsonObject q, BracketAnalyzer.Data data) {
        DeckBuilder.Req r = new DeckBuilder.Req();
        r.data = data;
        r.commanders = names(q, "commanders");
        if (str(q, "commander") != null) r.commanders.add(str(q, "commander"));
        r.style = str(q, "style"); if ("auto".equals(r.style)) r.style = null;
        r.style2 = str(q, "style2");
        r.tribe = str(q, "tribe");
        r.name = str(q, "name");
        if (has(q, "bracket")) r.bracket = whole(q.get("bracket"), "bracket");
        if (r.bracket < 1 || r.bracket > 5) throw new DeckBuilder.Cant("The bracket is a number from 1 to 5.");
        r.asked = r.bracket;
        if (r.bracket == 1) r.bracket = 2;   // the same limits; the rest of Bracket 1 is the player's own idea of the deck
        if (has(q, "version")) r.version = Math.max(0, whole(q.get("version"), "version"));
        if (has(q, "budget")) {
            try { r.budget = q.get("budget").getAsDouble(); } catch (RuntimeException e) { throw new DeckBuilder.Cant("The budget is an amount of dollars."); }
            if (r.budget.isNaN() || r.budget < 0 || r.budget > 1_000_000) throw new DeckBuilder.Cant("The budget is an amount of dollars.");
        }
        if (has(q, "slots") && q.get("slots").isJsonObject()) for (Map.Entry<String, JsonElement> e : q.getAsJsonObject("slots").entrySet()) {
            if (e.getValue().isJsonNull()) continue;   // auto
            if (!e.getKey().equals("lands") && !DeckBuilder.PILES.contains(e.getKey())) throw new DeckBuilder.Cant("I don't know the slot \"" + e.getKey() + "\".");
            int n = whole(e.getValue(), e.getKey());
            if (n < 0 || n > 70) throw new DeckBuilder.Cant(n + " cards for \"" + e.getKey() + "\" can't work.");
            r.slots.put(e.getKey(), n);
        }
        if (has(q, "owned") && q.get("owned").isJsonObject()) {
            r.owned = new HashMap<>();
            for (Map.Entry<String, JsonElement> e : q.getAsJsonObject("owned").entrySet()) own(r.owned, e.getKey(), whole(e.getValue(), e.getKey()));
        }
        r.keep = names(q, "keep");
        r.never = names(q, "never");
        return r;
    }

    /** Counts under the name the builder uses, whether the list says "Fire // Ice", "Fire" or "fire / ice". */
    static void own(Map<String, Integer> owned, String name, int free) {
        if (free <= 0) return;
        BuilderPool.Card c = BuilderPool.find(name);
        owned.merge(BuilderPool.key(c == null ? name : c.name), free, Integer::sum);
    }

    private static boolean has(JsonObject o, String k) { return o.has(k) && !o.get(k).isJsonNull(); }
    private static String str(JsonObject o, String k) { return has(o, k) && o.get(k).isJsonPrimitive() && !o.get(k).getAsString().isBlank() ? o.get(k).getAsString().trim() : null; }
    private static boolean yes(JsonObject o, String k) { return "true".equals(str(o, k)); }
    private static int whole(JsonElement e, String what) {
        try { return e.getAsInt(); } catch (RuntimeException x) { throw new DeckBuilder.Cant("\"" + what + "\" has to be a whole number."); }
    }
    private static List<String> names(JsonObject o, String k) {
        List<String> l = new ArrayList<>();
        if (has(o, k) && o.get(k).isJsonArray()) for (JsonElement e : o.getAsJsonArray(k)) if (e.isJsonPrimitive() && l.size() < 200 && !e.getAsString().isBlank()) l.add(e.getAsString().trim());
        return l;
    }
}
