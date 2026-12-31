package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.concede;
import static mtgar.bridge.BoardsQaTests.is;
import static mtgar.bridge.BoardsQaTests.many;
import static mtgar.bridge.BoardsQaTests.opt;
import static mtgar.bridge.BoardsQaTests.pick;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.game.GameType;
import java.util.ArrayList;
import java.util.List;

/** fb-0665: a payment that lacks one mana says of which color, and which land can't make both. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class MissingManaTests {
    private MissingManaTests() {}

    static void missing() throws Exception {
        String plain = "Not enough mana: Forge finds no way to pay this with your untapped mana. Cancel takes it back.", thanos = "Thanos, the Mad Titan";
        String lands = many("Swamp", 3) + ";" + many("Mountain", 3) + ";Forest;Forest;Plains;The Mind Stone;";
        String[][] boards = {   // what to play, hand, battlefield, the payment's reason ("" = it can be paid), the reason before the click
            { "Activate " + thanos, "", lands + "Hidden Lair;" + thanos, "Not enough mana: you are 1 blue or colorless mana short. Hidden Lair can only make one of them. Cancel takes it back.", "" },
            { "Activate " + thanos, "", lands + "Hidden Lair;Island;" + thanos, "", "" },
            { "Activate " + thanos, "", lands + "Island;" + thanos, "Not enough mana: you are 1 colorless mana short. Cancel takes it back.", "" },
            { "Cast Deputy of Acquittals", "Deputy of Acquittals", "Tundra;Mountain;Mountain", "Not enough mana: you are 1 white or blue mana short. Tundra can only make one of them. Cancel takes it back.", "of the right colors (needs 1 more, white or blue)" },
            { "Cast Deputy of Acquittals", "Deputy of Acquittals", "Tundra;Tundra", "", "" },
            { "Cast Breaker of Creation", "Breaker of Creation", "Wastes;" + many("Mountain", 7), "Not enough mana: you are 1 colorless mana short. Cancel takes it back.", "(needs 1 more, colorless)" },
            { "Cast Air Elemental", "Air Elemental", "Island;" + many("Mountain", 5), "Not enough mana: you are 1 blue mana short. Cancel takes it back.", "of the right colors (needs 1 more, blue)" },
            { "Cast Air Elemental", "Air Elemental", many("Mountain", 6), plain, "" },        // two are missing
            { "Cast Hill Giant", "Hill Giant", many("Mountain", 3), plain, "(needs 1 more)" } };   // any mana would do
        List<String> bad = new ArrayList<>();
        for (String[] b : boards) {
            String[] why = { "", "" };
            HuntStopsTests.Seat you = new HuntStopsTests.Seat("{'autoEndTurn':false}", d -> {
                if (is(d, "payMana")) { why[1] = d.has("reason") ? ScriptPolicy.str(d, "reason") : ""; return concede(); }
                if (!is(d, "priority")) return null;
                int o = opt(d, b[0]);
                if (o < 0) { why[1] = "not offered"; return concede(); }
                for (JsonElement e : d.getAsJsonArray("options")) if (e.getAsJsonObject().get("id").getAsInt() == o && e.getAsJsonObject().has("reason")) why[0] = ScriptPolicy.str(e.getAsJsonObject(), "reason");
                return pick(d, o);
            });
            HuntStopsTests.go(HuntStopsTests.board(2, "p0hand=" + b[1], "p0battlefield=" + b[2]), null, GameType.Constructed, 1, you, HuntStopsTests.bot());
            System.out.println("  MISSING " + b[0] + " | " + b[2] + ": before \"" + why[0] + "\", paying \"" + why[1] + "\"");
            if (!why[1].equals(b[3])) bad.add(b[0] + " | " + b[2] + ": " + why[1]);
            if (!why[0].endsWith(b[4])) bad.add(b[0] + " | " + b[2] + ", before: " + why[0]);
        }
        LiveTests.check(bad.isEmpty(), "the missing color: " + bad);
    }
}
