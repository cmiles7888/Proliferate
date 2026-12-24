// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/** Deck Builder: wishes that can't work, odd input, the player's own choices, swaps. No game, no network, no price data needed. */
public final class BuilderTests {
    private BuilderTests() {}
    private static int ok, bad;
    private static BracketAnalyzer.Data data;

    private static void check(String what, boolean yes, Object got) { if (yes) ok++; else { bad++; System.out.println("FAIL " + what + ": " + got); } }
    private static JsonObject call(String route, String json) { return BuilderApi.call(route, JsonParser.parseString(json.replace('\'', '"').replace('`', '\'')).getAsJsonObject(), data); }
    private static void cant(String what, String json, String word) {
        JsonObject o = call("build", json);
        boolean yes = !o.get("ok").getAsBoolean() && o.has("cant") && o.get("error").getAsString().toLowerCase().contains(word.toLowerCase());
        check(what, yes, o.has("error") ? o.get("error") : "a deck");
        if (yes) System.out.println("  " + what + " -> " + o.get("error").getAsString());
    }
    private static List<String> names(JsonObject o) { List<String> l = new ArrayList<>(); for (JsonElement e : o.getAsJsonArray("cards")) l.add(e.getAsJsonObject().get("name").getAsString()); return l; }
    private static int total(JsonObject o) { return o.has("total") ? o.get("total").getAsInt() : -1; }

    public static void main(String[] a) throws Exception {
        LiveGame.initForge();
        LiveTests.bridge = Path.of(a[0]);
        CurveStats.appDir = LiveTests.bridge.resolve("web").resolve("app");
        data = OptimizerTests.data();
        // plain refusals
        cant("no commander", "{}", "commander");
        cant("unknown commander", "{'commander':'Krenkoo Mob Bosss'}", "Krenkoo");
        cant("not a commander", "{'commander':'Llanowar Elves'}", "Llanowar Elves");
        cant("two that can't lead together", "{'commanders':['Krenko, Mob Boss','Talrand, Sky Summoner']}", "together");
        cant("banned card kept", "{'commander':'Krenko, Mob Boss','keep':['Black Lotus']}", "Black Lotus");
        cant("kept card in another colour", "{'commander':'Krenko, Mob Boss','keep':['Counterspell']}", "Counterspell");
        cant("too many slots", "{'commander':'Krenko, Mob Boss','slots':{'lands':40,'ramp':30,'draw':30,'removal':30}}", "");
        cant("only my cards, none there", "{'commander':'Krenko, Mob Boss','budget':0,'owned':{}}", "");
        cant("only my cards, ten there", "{'commander':'Krenko, Mob Boss','budget':0,'owned':{'Krenko, Mob Boss':1,'Sol Ring':1,'Shock':1,'Goblin King':1}}", "");
        cant("bracket 9", "{'commander':'Krenko, Mob Boss','bracket':9}", "bracket");
        cant("words for a number", "{'commander':'Krenko, Mob Boss','slots':{'ramp':'many'}}", "ramp");
        cant("unknown slot", "{'commander':'Krenko, Mob Boss','slots':{'tutors':4}}", "tutors");
        cant("unknown type", "{'commander':'Krenko, Mob Boss','style':'tribal','tribe':'Blorbs'}", "Blorb");
        cant("game changers over the bracket", "{'commander':'Krenko, Mob Boss','bracket':2,'keep':['The One Ring']}", "The One Ring");
        // the player's own choices
        JsonObject o = call("build", "{'commander':'krenko, mob boss','keep':['Shivan Dragon','Lava Spike'],'never':['Sol Ring','Goblin King'],'slots':{'lands':34,'ramp':8}}");
        check("kept cards are in, refused ones aren't", total(o) == 100 && names(o).contains("Shivan Dragon") && names(o).contains("Lava Spike") && !names(o).contains("Sol Ring") && !names(o).contains("Goblin King"), o.has("error") ? o : names(o));
        JsonObject again = call("build", "{'commander':'krenko, mob boss','keep':['Shivan Dragon','Lava Spike'],'never':['Sol Ring','Goblin King'],'slots':{'lands':34,'ramp':8}}");
        check("the same wishes give the same deck", o.get("text").equals(again.get("text")), "");
        JsonObject v1 = call("build", "{'commander':'Krenko, Mob Boss'}"), v2 = call("build", "{'commander':'Krenko, Mob Boss','version':1}");
        List<String> both = names(v1); both.retainAll(names(v2));
        check("another version is another deck", total(v2) == 100 && both.size() < names(v1).size() - 5, both.size() + " of " + names(v1).size() + " the same");
        System.out.println("  version 2 keeps " + both.size() + " of " + names(v1).size() + " names");
        // special commanders
        for (String c : new String[] { "'commanders':['Thrasios, Triton Hero','Tymna the Weaver']", "'commander':'Kozilek, the Great Distortion'", "'commander':'Jasmine Boreal'", "'commander':'Esika, God of the Tree'", "'commander':'Grist, the Hunger Tide'" }) {
            JsonObject p = call("build", "{" + c + "}");
            check("a deck for " + c, total(p) == 100, p.get("error"));
        }
        // replacements
        boolean three = true, fresh = true;
        for (JsonElement e : v1.getAsJsonArray("cards")) { if (e.getAsJsonObject().getAsJsonArray("instead").size() < 3) System.out.println("  fewer than three: " + e.getAsJsonObject().get("name")); three &= e.getAsJsonObject().getAsJsonArray("instead").size() == 3 || e.getAsJsonObject().get("name").getAsString().equals("Mountain"); for (JsonElement i : e.getAsJsonObject().getAsJsonArray("instead")) fresh &= !names(v1).contains(i.getAsJsonObject().get("name").getAsString()); }
        check("three replacements for every card", three, "fewer somewhere");
        check("replacements aren't in the deck yet", fresh, "");
        JsonObject q = new JsonObject(), deck = new JsonObject();
        for (JsonElement e : v1.getAsJsonArray("cards")) deck.add(e.getAsJsonObject().get("name").getAsString(), e.getAsJsonObject().get("count"));
        q.addProperty("commander", "Krenko, Mob Boss"); q.add("deck", deck); q.addProperty("out", "Sol Ring");
        JsonObject s = BuilderApi.call("swap", q, data);
        check("swap", s.has("instead") && s.getAsJsonArray("instead").size() == 3, s);
        System.out.println("  instead of Sol Ring: " + s.get("instead"));
        check("unknown call", BuilderApi.call("nothing", q, data) == null, "");
        // suggestions
        for (String c : new String[] { "{}", "{'colours':'W','style':'lifegain'}", "{'tribe':'elves'}", "{'colours':'C'}", "{'colours':'WUBRG','style':'voltron','bracket':3}", "{'beginner':true}" }) {
            JsonObject p = call("suggest", c);
            check("suggest " + c, p.has("commanders") && p.getAsJsonArray("commanders").size() == 5, p);
            StringBuilder b = new StringBuilder("  suggest " + c + ":");
            if (p.has("commanders")) for (JsonElement e : p.getAsJsonArray("commanders")) b.append("\n     ").append(e.getAsJsonObject().get("name").getAsString()).append(" - ").append(e.getAsJsonObject().get("why").getAsString());
            System.out.println(b);
        }
        System.out.println(bad == 0 ? "ALL " + ok + " DECK BUILDER CHECKS PASSED" : bad + " FAILED, " + ok + " passed");
        System.exit(bad == 0 ? 0 : 1);
    }
}
