// Proliferate tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

/** 0.3.6, player reports of the night of Dec 25. Each entry of TESTS: name, "always" or "named" (runs only when named). */
final class NightBugTests {
    private NightBugTests() {}

    static final String[][] TESTS = { { "nightAtreus", "always" }, { "nightGathering", "always" }, { "nightSquirrels", "named" }, { "nightRulebreaker", "always" } };

    static void run(String name) throws Exception {
        switch (name) {
            case "nightAtreus" -> atreus();
            case "nightGathering" -> gathering();
            case "nightSquirrels" -> squirrels();
            case "nightRulebreaker" -> rulebreaker();
            default -> throw new IllegalArgumentException("no such test " + name);
        }
    }

    private static HuntStopsTests.Seat seat(List<JsonObject> seen, String... wanted) {
        return new HuntStopsTests.Seat("{'autoEndTurn':true}", d -> {
            JsonObject k = d.deepCopy();
            k.remove("state");
            seen.add(k);
            if (BoardsQaTests.is(d, "priority")) for (String w : wanted) {
                int o = BoardsQaTests.opt(d, w);
                if (o >= 0) return BoardsQaTests.pick(d, o);
            }
            return null;
        });
    }

    /** fb-0327: five experience counters, Atreus draws five cards (and discards one). */
    static void atreus() throws Exception {
        List<JsonObject> seen = new ArrayList<>();
        boolean[] done = { false };
        int[] hand = { -1 };
        HuntStopsTests.Seat you = new HuntStopsTests.Seat("{'autoEndTurn':true}", d -> {
            if (BoardsQaTests.is(d, "priority") && !done[0]) {
                int o = BoardsQaTests.opt(d, "Atreus");
                if (o >= 0) { done[0] = true; return BoardsQaTests.pick(d, o); }
            }
            JsonObject k = d.deepCopy();
            k.remove("state");
            seen.add(k);
            return null;
        });
        HuntStopsTests.go(HuntStopsTests.board(2, "p0counters=EXPERIENCE=5", "p0battlefield=Atreus, Impulsive Son;Island;Mountain;Island;Mountain", "p0library=" + BoardsQaTests.many("Island", 20)),
                null, forge.game.GameType.Constructed, 1, you, HuntStopsTests.bot());
        LiveTests.check(done[0], "Atreus was activated");
        LiveTests.check(you.log.toString().contains("You draw five cards"), "five experience counters, five cards");
    }

    /** fb-0329: Gathering Stone's "put it into your graveyard?" says which card it looked at. */
    static void gathering() throws Exception {
        List<JsonObject> seen = new ArrayList<>();
        HuntStopsTests.Seat you = new HuntStopsTests.Seat("{'autoEndTurn':true}", d -> {
            JsonObject k = d.deepCopy();
            k.remove("state");
            seen.add(k);
            if (BoardsQaTests.is(d, "choose")) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Elf"));
            if (BoardsQaTests.is(d, "confirm") && ScriptPolicy.str(d, "prompt").contains("Reveal")) return BoardsQaTests.pick(d, 1);
            return null;
        });
        HuntStopsTests.go(HuntStopsTests.board(2, "activeplayer=p1", "p0battlefield=Gathering Stone;Island", "p0library=Grizzly Bears;Island;Island;Island"),
                null, forge.game.GameType.Constructed, 2, you, HuntStopsTests.bot());
        JsonObject q = null;
        for (JsonObject k : seen) if (BoardsQaTests.is(k, "confirm") && ScriptPolicy.str(k, "prompt").contains("graveyard")) { q = k; break; }
        System.out.println("  asked: " + (q == null ? null : ScriptPolicy.str(q, "prompt")));
        LiveTests.check(q != null && ScriptPolicy.str(q, "prompt").contains("Grizzly Bears"), "the question names the card looked at");
        LiveTests.check(q.has("card") && "Grizzly Bears".equals(q.getAsJsonObject("card").get("name").getAsString()), "and carries it, so it is shown");
    }

    /** fb-0331: how long making many Squirrels takes. */
    static void squirrels() throws Exception {
        int[] n = { 0 };
        long[] last = { System.currentTimeMillis() };
        HuntStopsTests.Seat you = new HuntStopsTests.Seat("{'autoEndTurn':true}", d -> {
            if (BoardsQaTests.is(d, "priority") && d.getAsJsonObject("state").getAsJsonArray("stack").size() == 0 && n[0] < 10) {
                int o = BoardsQaTests.opt(d, "Squirrel Girl");
                if (o >= 0) {
                    System.out.println("  activation " + n[0] + " after " + (System.currentTimeMillis() - last[0]) + " ms");
                    last[0] = System.currentTimeMillis();
                    n[0]++;
                    return BoardsQaTests.pick(d, o);
                }
            }
            if (n[0] >= 10) System.out.println("  end " + (System.currentTimeMillis() - last[0]) + " ms " + d.toString().length() + " bytes");
            return n[0] >= 10 ? BoardsQaTests.j("{'concede':true}") : null;
        });
        HuntStopsTests.go(HuntStopsTests.board(2, "p0battlefield=The Unbeatable Squirrel Girl;" + BoardsQaTests.many("Forest", 40)),
                null, forge.game.GameType.Constructed, 1, you, HuntStopsTests.bot());
    }

    /** fb-0330: Maular lets creatures of mana value 7 or more and any basic land in, whatever their colour. */
    static void rulebreaker() throws Exception {
        forge.card.CardRules maular = forge.StaticData.instance().getCommonCards().getCard("Maular, the Next Evolution").getRules();
        List<String> in = new ArrayList<>(), out = new ArrayList<>();
        for (String name : new String[] { "Zacama, Primal Calamity", "Avacyn, Angel of Hope", "Island", "Mountain", "Serra Angel", "Counterspell" }) {
            forge.card.CardRules card = forge.StaticData.instance().getCommonCards().getCard(name).getRules();
            (DeckCheck.inIdentity(card, maular.getColorIdentity().getColor(), List.of(maular)) ? in : out).add(name);
        }
        LiveTests.check(in.equals(List.of("Zacama, Primal Calamity", "Avacyn, Angel of Hope", "Island", "Mountain")) && out.equals(List.of("Serra Angel", "Counterspell")),
                "Maular: in " + in + ", out " + out);
        // and the Deck Lab's own check says the same
        String list = "Commander\n1 Maular, the Next Evolution\n\nDeck\n1 Zacama, Primal Calamity\n1 Island\n1 Serra Angel\n96 Forest\n";
        JsonObject r = FormatCheckTests.check("commander", null, list);
        String identity = "";
        for (var e : r.getAsJsonArray("issues")) if ("identity".equals(e.getAsJsonObject().get("kind").getAsString())) identity = e.getAsJsonObject().get("text").getAsString();
        LiveTests.check("Outside the commander's colour identity: Serra Angel.".equals(identity), "the deck check names only Serra Angel: " + r.getAsJsonArray("issues"));
    }
}
