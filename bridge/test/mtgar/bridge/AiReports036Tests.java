// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.List;
import java.util.function.Function;

import com.google.gson.JsonObject;

/** 0.3.6: small AI mistakes players reported, each on Standard and on Strong, each with the case where the play is right. */
final class AiReports036Tests {
    private AiReports036Tests() {}

    private static AiChoiceTests.Seat board(boolean strong, int until, String... lines) throws Exception {
        AiChoiceTests.ask = g -> { if (strong) { g.AI_FLAT_MONTE_CARLO = true; g.AI_FLAT_MONTE_CARLO_MAX = true; } };
        Function<JsonObject, JsonObject> brain = d -> BoardsQaTests.is(d, "attack") ? BoardsQaTests.pick(d) : null;
        try { return AiChoiceTests.board(2, until, brain, lines); } finally { AiChoiceTests.ask = null; }
    }

    /** fb-0254: Final Showdown was cast on an empty board ("choose a creature you control"); against a big board it still wipes. */
    static void showdownWaits() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String hand = "p1hand=Final Showdown", lands = BoardsQaTests.many("Plains", 7);
        for (boolean strong : new boolean[] { false, true }) {
            String who = strong ? "Strong: " : "Standard: ";
            AiChoiceTests.Seat empty = board(strong, 5, hand, "p1battlefield=" + lands, "p0battlefield=Island");
            f.check(empty.cast("Opponent", "Final Showdown").isEmpty(), who + "nobody has a creature: it is kept " + empty.cast("Opponent", "Final Showdown"));
            AiChoiceTests.Seat own = board(strong, 5, hand, "p1battlefield=" + lands + ";Colossal Dreadmaw", "p0battlefield=Island");
            f.check(own.cast("Opponent", "Final Showdown").isEmpty(), who + "only the AI has a creature and nothing threatens it: it is kept " + own.cast("Opponent", "Final Showdown"));
            AiChoiceTests.Seat big = board(strong, 5, hand, "p1battlefield=" + lands, "p0battlefield=Island;Colossal Dreadmaw;Serra Angel;Hill Giant");
            f.check(!big.cast("Opponent", "Final Showdown").isEmpty() && big.on("You", "Colossal Dreadmaw") == 0, who + "you have three creatures, the AI none: it destroys them");
        }
        f.done();
    }
}
