// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.many;

import java.util.List;

import forge.ai.SmartAi;

/**
 * 0.3.6: cards marked "not for the AI" that it plays now (engine/patches SmartCasts, switch "casts").
 *   aiCastOutlet    Goblin Bombardment: for a creature that is lost anyway, a win, a better creature; not for nothing
 *   aiCastWelder    Goblin Welder trades the small artifact for the big one
 */
final class AiCastTests {
    private AiCastTests() {}

    static final String[][] TESTS = { { "aiCastOutlet", "always" }, { "aiCastWelder", "always" } };

    static void run(String name) throws Exception {
        try {
            switch (name) {
                case "aiCastOutlet" -> outlet();
                case "aiCastWelder" -> welder();
                default -> throw new IllegalArgumentException("no such test " + name);
            }
        } finally { SmartAi.test = null; }
    }

    /** What you do: made anew for each game, "cast it once" remembers that it did. */
    private interface Brain { java.util.function.Function<com.google.gson.JsonObject, com.google.gson.JsonObject> make(); }

    /** The new AI's game, after the old AI's on the same board: that one must not have used the card. */
    private static AiChoiceTests.Seat play(AiChoiceTests.Findings f, String card, int until, Brain you, String... lines) throws Exception {
        SmartAi.test = (p, piece) -> !SmartAi.CASTS.equals(piece);
        List<String> old = AiChoiceTests.board(2, until, you == null ? null : you.make(), lines).cast("Opponent", card);
        f.check(old.isEmpty(), "before: " + card + " isn't used " + old);
        SmartAi.test = null;
        return AiChoiceTests.board(2, until, you == null ? null : you.make(), lines);
    }

    private static void outlet() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String gb = "Goblin Bombardment";
        AiChoiceTests.Seat a = play(f, gb, 2, () -> AiChoiceTests.castAt("Doom Blade", "Hill Giant"), "p0hand=Doom Blade", "p0battlefield=Swamp;Swamp;Llanowar Elves", "p1battlefield=" + gb + ";Hill Giant;Grizzly Bears");
        f.check(a.cast("Opponent", gb).size() == 1 && a.on("Opponent", "Hill Giant") == 0 && a.on("Opponent", "Grizzly Bears") == 1 && a.on("You", "Llanowar Elves") == 0,
                "Doom Blade on the Hill Giant: that one pays and kills the Llanowar Elves: " + a.log);
        AiChoiceTests.Seat b = play(f, gb, 3, null, "p0life=3", "p0battlefield=Forest;" + many("Wall of Wood", 3), "p1battlefield=" + gb + ";" + many("Grizzly Bears", 3));
        f.check(b.cast("Opponent", gb).size() == 3, "3 life and three Bears: it wins: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 3, null, "p0life=20", "p0battlefield=Forest;" + many("Wall of Wood", 3), "p1battlefield=" + gb + ";" + many("Grizzly Bears", 3));
        f.check(c.cast("Opponent", gb).isEmpty(), "20 life and nothing worth it: no creature is thrown away: " + c.cast("Opponent", gb));
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1hand=" + gb, "p1battlefield=Mountain;Mountain;Grizzly Bears");
        f.check(d.on("Opponent", gb) == 1, "it is cast");
        f.done();
    }

    private static void welder() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        AiChoiceTests.Seat a = play(f, "Goblin Welder", 5, null, "p1battlefield=Goblin Welder;Pilgrim's Eye;Mountain", "p1graveyard=Wurmcoil Engine", "p0battlefield=Forest;Wall of Wood");
        f.check(a.on("Opponent", "Wurmcoil Engine") == 1, "Goblin Welder: Pilgrim's Eye for the Wurmcoil Engine: " + a.log);
        f.done();
    }
}
