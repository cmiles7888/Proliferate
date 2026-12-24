// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import mtgar.bridge.HuntStopsTests.Seat;

/**
 * 0.3.6, player reports of Dec 23, 2026: fb-0256 (Treasures and Mayhem Devil)
 * Each entry of TESTS: name, "always" or "named" (runs only when named).
 */
final class Reports5Tests {
    private Reports5Tests() {}

    static final String[][] TESTS = {
        {"treasureStops", "always"}, {"treasureQuiet", "always"},
    };

    static void run(String name) throws Exception {
        switch (name) {
            case "treasureStops" -> treasureStops();
            case "treasureQuiet" -> treasureQuiet();
            default -> throw new IllegalArgumentException("no such test " + name);
        }
    }

    private static final String TREASURE = "T:c_a_treasure_sac";

    private static int treasure(JsonObject d) { return BoardsQaTests.is(d, "priority") ? BoardsQaTests.opt(d, "Tap for mana: Treasure") : -1; }

    /** The opponent's turn 2: they cast or attack as told; you sacrifice every Treasure you are offered while `use`, and aim the trigger at `aim`. */
    private static Seat theirTurn(String title, boolean use, String aim, String extra, String cast, String attacker, String... lines) throws Exception {
        List<String> bad = new ArrayList<>();
        Seat you = new Seat(extra, d -> {
            if (BoardsQaTests.turn(d) > 2) return BoardsQaTests.concede();
            int t = treasure(d);
            if (t >= 0 && !d.getAsJsonArray("options").get(t).getAsJsonObject().has("outlet")) bad.add("the Treasure isn't offered by hand");
            if (use && t >= 0 && BoardsQaTests.turn(d) == 2) return BoardsQaTests.pick(d, t);
            if (BoardsQaTests.is(d, "target")) for (JsonElement e : d.getAsJsonArray("options"))   // the player, not "Hill Giant (Opponent)"
                if (ScriptPolicy.str(e.getAsJsonObject(), "label").startsWith(aim)) return BoardsQaTests.pick(d, e.getAsJsonObject().get("id").getAsInt());
            return null;
        });
        var casts = HuntStopsTests.casts(cast.isEmpty() ? new String[0] : new String[] { cast });
        BoardsQaTests.Bot opp = new BoardsQaTests.Bot(d -> BoardsQaTests.is(d, "attack") ? attacker.isEmpty() || BoardsQaTests.opt(d, attacker) < 0 ? null
                : BoardsQaTests.pick(d, BoardsQaTests.opt(d, attacker)) : BoardsQaTests.turn(d) == 2 ? casts.apply(d) : null);
        List<String> all = new ArrayList<>(List.of("turn=2", "activeplayer=p1"));
        all.addAll(List.of(lines));
        HuntStopsTests.go(HuntStopsTests.board(2, all.toArray(new String[0])), null, forge.game.GameType.Constructed, 2, you, opp);
        you.show(title);
        LiveTests.check(bad.isEmpty(), title + ": " + bad);
        return you;
    }

    /** fb-0256: a Treasure is a free ability while Mayhem Devil, Disciple of the Vault or Marionette Master is there: you're asked when it can matter. */
    static void treasureStops() throws Exception {
        String two = ";" + TREASURE + ";" + TREASURE;
        String[][] rows = {   // title, your creature, the trigger's target, what they cast, who attacks, their creature, the stop, what the log says then
            { "removal at the Devil", "Mayhem Devil", "Opponent", "Murder>Mayhem Devil", "", "Hill Giant", "targets your Mayhem Devil", "" },
            { "a pump on a 2/2", "Mayhem Devil", "Grizzly Bears", "Giant Growth>Grizzly Bears", "", "Grizzly Bears", "your Treasure Token can respond", "" },
            { "attacked", "Mayhem Devil", "Opponent", "", "Hill Giant", "Hill Giant", "attacks you", "" },
            { "Disciple of the Vault, the last end step", "Disciple of the Vault", "Opponent", "", "", "Hill Giant", "Last chance before your turn", "" },
            { "Marionette Master, a wipe", "Marionette Master", "Opponent", "Damnation", "", "Hill Giant", "affects everyone", "" },
        };
        List<String> bad = new ArrayList<>();
        for (String[] w : rows) {
            Seat you = theirTurn(w[0], true, w[2], "{'autoEndTurn':true}", w[3], w[4], "p0battlefield=" + w[1] + two,
                    "p1battlefield=" + w[5] + ";Swamp;Swamp;Swamp;Swamp;Forest", "p1hand=" + w[3].split(">")[0]);
            if (!you.asked("T2", w[6])) bad.add(w[0] + ": no stop " + w[6] + ": " + you.asks);
            JsonObject end = you.gameOver == null ? you.lastState : you.gameOver.getAsJsonObject("state"), foe = BoardsQaTests.player(end, "Opponent");
            boolean hit = w[2].equals("Opponent") ? foe != null && foe.get("life").getAsInt() < 30 : BoardsQaTests.count(end, "Opponent", "graveyard", w[2]) == 1;
            if (!hit) bad.add(w[0] + ": the Treasures did nothing: " + foe);
            if (BoardsQaTests.count(end, "You", "battlefield", "Treasure") > 0) bad.add(w[0] + ": Treasures left");
        }
        LiveTests.check(bad.isEmpty(), String.join(" || ", bad));
    }

    /** fb-0256: the stops stay few: no payoff, nothing the damage would kill, End turn. */
    static void treasureQuiet() throws Exception {
        String two = ";" + TREASURE + ";" + TREASURE;
        String[][] rows = {   // title, your battlefield, what they cast, who attacks, extra settings
            { "Treasures alone, removal and an attack", "Hill Giant" + two, "Murder>Hill Giant", "Grizzly Bears", "{'autoEndTurn':true}" },
            { "Mayhem Devil without a Treasure", "Mayhem Devil", "Giant Growth>Grizzly Bears", "", "{'autoEndTurn':true}" },
            { "a pump on a creature too big", "Mayhem Devil" + two, "Giant Growth>Craw Wurm", "", "{'autoEndTurn':true,'stopBeforeMyTurn':false}" },
            { "a creature spell", "Mayhem Devil" + two, "Grizzly Bears", "", "{'autoEndTurn':true,'stopBeforeMyTurn':false}" },
        };
        List<String> bad = new ArrayList<>();
        for (String[] w : rows) {
            Seat you = theirTurn("quiet: " + w[0], false, "-", w[4], w[2], w[3], "p0battlefield=" + w[1],
                    "p1battlefield=Craw Wurm;Grizzly Bears;Swamp;Swamp;Swamp;Forest", "p1hand=" + w[2].split(">")[0]);
            if (!you.asks.isEmpty()) bad.add(w[0] + ": " + you.asks);
        }
        LiveTests.check(bad.isEmpty(), String.join(" || ", bad));
    }
}
