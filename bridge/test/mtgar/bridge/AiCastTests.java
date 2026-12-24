// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.many;

import java.util.List;

import forge.ai.SmartAi;

/**
 * 0.3.6: cards marked "not for the AI" that it plays now (engine/patches SmartCasts, switch "casts").
 *   aiCastOutlet    Goblin Bombardment: for a creature that is lost anyway, a win, a better creature; not for nothing
 *   aiCastWelder    Goblin Welder trades the small artifact for the big one
 *   aiCastGift      Beast Within, Curse of the Swine: for what is worth clearly more than the creature they give back
 *   aiCastWipe      Toxic Deluge, Black Sun's Zenith: the X that kills theirs and spares its own; never X = 0
 *   aiCastCharm     Rakdos Charm: a real artifact or the win, not a Sol Ring and not a graveyard alone
 *   aiCastRecruiter Goblin Recruiter: the best Goblin it can cast next turn comes first
 */
final class AiCastTests {
    private AiCastTests() {}

    static final String[][] TESTS = { { "aiCastOutlet", "always" }, { "aiCastWelder", "always" },
            { "aiCastGift", "always" }, { "aiCastWipe", "always" }, { "aiCastCharm", "always" }, { "aiCastRecruiter", "always" } };

    static void run(String name) throws Exception {
        try {
            switch (name) {
                case "aiCastOutlet" -> outlet();
                case "aiCastWelder" -> welder();
                case "aiCastGift" -> gift();
                case "aiCastWipe" -> wipe();
                case "aiCastCharm" -> charm();
                case "aiCastRecruiter" -> recruiter();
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

    private static void gift() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String bw = "Beast Within", cs = "Curse of the Swine", forests = many("Forest", 3), islands = many("Island", 5);
        AiChoiceTests.Seat a = play(f, bw, 3, null, "p1hand=" + bw, "p1battlefield=" + forests, "p0battlefield=Forest;Wurmcoil Engine;Hill Giant");
        f.check(a.cast("Opponent", bw).size() == 1 && a.on("You", "Wurmcoil Engine") == 0 && a.on("You", "Hill Giant") == 1, bw + " on the Wurmcoil Engine: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + bw, "p1battlefield=" + forests, "p0battlefield=Forest;Hill Giant;Sol Ring");
        f.check(b.cast("Opponent", bw).isEmpty(), "not on a Hill Giant or a Sol Ring: " + b.cast("Opponent", bw));
        AiChoiceTests.Seat c = play(f, cs, 3, null, "p1hand=" + cs, "p1battlefield=" + islands, "p0battlefield=Forest;Wurmcoil Engine;Serra Angel;Llanowar Elves");
        f.check(c.cast("Opponent", cs).size() == 1 && c.on("You", "Wurmcoil Engine") + c.on("You", "Serra Angel") == 0 && c.on("You", "Llanowar Elves") == 1, cs + " on the two big ones only: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1hand=" + cs, "p1battlefield=" + islands, "p0battlefield=Forest;Grizzly Bears;Llanowar Elves");
        f.check(d.cast("Opponent", cs).isEmpty(), "not on small creatures: " + d.cast("Opponent", cs));
        f.done();
    }

    private static void wipe() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String td = "Toxic Deluge", bz = "Black Sun's Zenith", lands = many("Swamp", 5);
        AiChoiceTests.Seat a = play(f, td, 3, null, "p1hand=" + td, "p1battlefield=" + lands + ";Wurmcoil Engine", "p0battlefield=Forest;" + many("Hill Giant", 4));
        f.check(a.cast("Opponent", td).size() == 1 && a.on("You", "Hill Giant") == 0 && a.on("Opponent", "Wurmcoil Engine") == 1 && a.has("X=3"), td + " with X = 3: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + td, "p1battlefield=" + lands + ";" + many("Hill Giant", 3), "p0battlefield=Forest;" + many("Hill Giant", 3));
        f.check(b.cast("Opponent", td).isEmpty(), "three against three: it keeps the card " + b.cast("Opponent", td));
        AiChoiceTests.Seat c = play(f, bz, 3, null, "p1hand=" + bz, "p1battlefield=" + lands + ";Hill Giant", "p0battlefield=Forest;" + many("Grizzly Bears", 4));
        f.check(c.cast("Opponent", bz).size() == 1 && c.on("You", "Grizzly Bears") == 0 && c.on("Opponent", "Hill Giant") == 1, bz + " with X = 2: " + c.log);
        f.done();
    }

    private static void charm() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String rc = "Rakdos Charm", lands = "Swamp;Mountain";
        AiChoiceTests.Seat a = play(f, rc, 3, null, "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;Sol Ring;Wurmcoil Engine");
        f.check(a.cast("Opponent", rc).size() == 1 && a.on("You", "Wurmcoil Engine") == 0, rc + " on the Wurmcoil Engine: " + a.log);
        AiChoiceTests.Seat b = play(f, rc, 3, null, "p0life=4", "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;" + many("Wall of Wood", 5));
        f.check(b.cast("Opponent", rc).size() == 1 && b.game.getPhaseHandler().getTurn() == 1, "5 creatures and 4 life: it wins: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 3, null, "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;Sol Ring;Grizzly Bears", "p0graveyard=Shock");
        f.check(c.cast("Opponent", rc).isEmpty(), "not for a Sol Ring or one card in a graveyard: " + c.cast("Opponent", rc));
        f.done();
    }

    private static void recruiter() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String gr = "Goblin Recruiter";
        AiChoiceTests.Seat a = play(f, gr, 5, null, "p1hand=" + gr, "p1battlefield=" + many("Mountain", 4), "p0battlefield=Forest;" + many("Wall of Wood", 3),
                "p1library=Mountain;Mountain;Raging Goblin;Mountain;Siege-Gang Commander;Mountain;Goblin Chieftain;Mountain");
        f.check(a.cast("Opponent", gr).size() >= 1 && !a.cast("Opponent", "Siege-Gang Commander").isEmpty(), gr + ", then a strong Goblin next turn: " + a.log);
        f.done();
    }

    private static void welder() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        AiChoiceTests.Seat a = play(f, "Goblin Welder", 5, null, "p1battlefield=Goblin Welder;Pilgrim's Eye;Mountain", "p1graveyard=Wurmcoil Engine", "p0battlefield=Forest;Wall of Wood");
        f.check(a.on("Opponent", "Wurmcoil Engine") == 1, "Goblin Welder: Pilgrim's Eye for the Wurmcoil Engine: " + a.log);
        f.done();
    }
}
