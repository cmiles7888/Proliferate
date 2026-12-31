package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.concede;
import static mtgar.bridge.BoardsQaTests.is;
import static mtgar.bridge.BoardsQaTests.phase;
import static mtgar.bridge.BoardsQaTests.turn;

import forge.game.GameType;
import java.util.ArrayList;
import java.util.List;

/** GitHub 63: a step ticked in the stop settings while nothing can be paid. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class TickedStepTests {
    static void run() throws Exception {
        List<String> bad = new ArrayList<>();
        tickedTapped(bad);
        LiveTests.check(bad.isEmpty(), String.join("; ", bad));
    }

    /** GitHub 63: a ticked step passes when nothing at all can be done or paid, and stops as before when it isn't certain. */
    private static void tickedTapped(List<String> bad) throws Exception {
        String[][] boards = {   // hand, in play, asked in their upkeep?
            { "Lightning Bolt", "Mountain|Tapped;Mountain|Tapped", "" },
            { "Lightning Bolt", "Mountain|Tapped;Mountain", "yes" },
            { "Heroic Intervention", "Forest;Forest|Tapped", "yes" },   // (one land short: not paid now, but there is mana to tap)
            { "Lightning Bolt", "Mountain|Tapped;Sol Ring", "yes" },
            { "Lightning Bolt", "Mountain|Tapped;Mogg Fanatic", "yes" },
            { "Fierce Guardianship;Force of Will;Counterspell", "Island|Tapped", "" },   // (nothing to counter in an upkeep)
            { "Gut Shot", "Mountain|Tapped", "yes" },   // Phyrexian mana: life pays
        };
        for (String[] b : boards) for (boolean mine : new boolean[] { false, true }) {
            if (mine && b[1].contains("Forest")) continue;
            List<String> stops = new ArrayList<>();
            int at = mine ? 1 : 2;
            HuntStopsTests.Seat you = new HuntStopsTests.Seat(mine ? "{'myStops':['MAIN1','MAIN2','COMBAT_BEGIN'],'autoEndTurn':false}" : "{'theirStops':['UPKEEP']}", d -> {
                if (turn(d) > at) return concede();
                if (is(d, "priority") && turn(d) == at) stops.add(phase(d));
                return null;
            });
            HuntStopsTests.go(HuntStopsTests.board(2, "p0hand=" + b[0], "p0battlefield=" + b[1], "p1hand="), null, GameType.Constructed, 2, you, HuntStopsTests.bot());
            String step = mine ? "COMBAT_BEGIN" : "UPKEEP", line = b[0] + " with " + b[1] + ", ticked " + step + (mine ? " of yours: " : " of theirs: ") + stops;
            System.out.println("  TICKED " + line);
            if (stops.contains(step) != b[2].equals("yes")) bad.add(line);
            if (mine && !b[0].contains("Counterspell") && !(stops.contains("MAIN1") && stops.contains("MAIN2"))) bad.add("your main phases still stop: " + line);
        }
    }
}
