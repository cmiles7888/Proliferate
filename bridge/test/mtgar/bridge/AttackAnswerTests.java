package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.concede;
import static mtgar.bridge.BoardsQaTests.is;
import static mtgar.bridge.BoardsQaTests.many;
import static mtgar.bridge.BoardsQaTests.opt;
import static mtgar.bridge.BoardsQaTests.phase;
import static mtgar.bridge.BoardsQaTests.pick;
import static mtgar.bridge.BoardsQaTests.turn;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import forge.game.GameType;
import java.util.ArrayList;
import java.util.List;

/** fb-0644: an answer to all attackers in hand while somebody else is attacked. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class AttackAnswerTests {
    static void run() throws Exception {
        List<String> bad = new ArrayList<>();
        attackAnswer(bad);
        LiveTests.check(bad.isEmpty(), String.join("; ", bad));
    }

    private static JsonObject attack(JsonObject d, String who, String whom) {
        if (!is(d, "attack")) return null;
        JsonArray o = d.getAsJsonArray("options");
        for (int i = 0; i < o.size(); i++) if (o.get(i).toString().contains(who) && whom.equals(ScriptPolicy.str(o.get(i).getAsJsonObject(), "defender"))) return pick(d, i);
        return null;
    }

    /** fb-0644, fb-0580: somebody else is attacked: asked with an answer to all attackers in hand that can be paid, and only then. */
    private static void attackAnswer(List<String> bad) throws Exception {
        String[][] boards = {   // hand, lands, settings, the attacker, asked?
            { "Aetherize", many("Island", 4), "{}", "Craw Wurm", "yes" },
            { "Aetherize", many("Island", 3), "{}", "Craw Wurm", "" },
            { "Aetherize", many("Island", 4), "{'stopWhenAttacked':false}", "Craw Wurm", "" },
            { "Fog", "Forest", "{}", "Craw Wurm", "" },
            { "Dawn Charm", "Plains;Plains", "{}", "Craw Wurm", "" },
            { "Aetherspouts", many("Island", 5), "{}", "Craw Wurm", "yes" },
            { "Settle the Wreckage", many("Plains", 4), "{}", "Craw Wurm", "yes" },
            { "Arachnogenesis", many("Forest", 3), "{}", "Craw Wurm", "" },
            { "Inkshield", many("Plains", 3) + ";Swamp;Swamp", "{}", "Craw Wurm", "" },
            { "Trumpet Blast", many("Mountain", 3), "{}", "Craw Wurm", "" },
            { "Murder;Counterspell;Lightning Bolt", "Swamp;Swamp;Swamp;Island;Island;Mountain", "{}", "Craw Wurm", "" },
        };
        for (String[] b : boards) {
            List<String> stops = new ArrayList<>();
            boolean[] attacked = { false }, cast = { false };
            HuntStopsTests.Seat you = new HuntStopsTests.Seat(b[2], d -> {
                if (turn(d) > 2) return concede();
                if (is(d, "priority") && turn(d) == 2 && phase(d).equals("COMBAT_DECLARE_ATTACKERS")) {
                    stops.add(ScriptPolicy.str(d, "stop"));
                    int o = b[0].equals("Aetherize") ? opt(d, "Cast Aetherize") : -1;
                    if (o >= 0 && !cast[0]) { cast[0] = true; return pick(d, o); }
                }
                return null;
            });
            HuntStopsTests.Seat rival = new HuntStopsTests.Seat("{}", d -> {
                JsonObject a = turn(d) == 2 ? attack(d, b[3], "Rival1") : null;
                attacked[0] |= a != null;
                return a;
            });
            HuntStopsTests.go(HuntStopsTests.board(4, "p0hand=" + b[0], "p0battlefield=" + b[1], "p1battlefield=Forest;" + b[3]), null, GameType.Constructed, 3, you, rival, HuntStopsTests.bot(), HuntStopsTests.bot());
            String line = b[0] + " with " + b[1] + " " + b[2] + ", " + b[3] + " attacks somebody else: " + stops;
            System.out.println("  ATTACK " + line);
            if (!attacked[0]) bad.add("no attack: " + line);
            if (stops.isEmpty() == b[4].equals("yes") || b[4].equals("yes") && !stops.get(0).contains("you can cast " + b[0])) bad.add(line);
            if (b[4].equals("yes") && b[0].equals("Aetherize") && BoardsQaTests.count(you.lastState, "Ally", "battlefield", b[3]) != 0) bad.add("not returned: " + line);
        }
    }
}
