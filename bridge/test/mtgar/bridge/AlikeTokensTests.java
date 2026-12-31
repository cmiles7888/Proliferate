package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.many;

import java.util.ArrayList;
import java.util.List;

/** fb-0648: on a big board one payment check holds for all tokens like it: the same list, sooner. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class AlikeTokensTests {
    static void run() throws Exception {
        List<String> bad = new ArrayList<>();
        String food = "T:c_a_food_sac", clue = "T:c_a_clue_draw", blood = "T:c_a_blood_draw", treasure = "T:c_a_treasure_sac";
        String[][] boards = {
            { "Food Fight", many(food, 200) + ";Food Fight;Sam, Loyal Attendant;" + many("Forest", 6) },
            { "one land", many(food, 60) + ";" + many(clue, 30) + ";Forest" },
            { "two lands, one tapped", many(food, 60) + ";" + many(clue, 30) + ";Forest;Forest|Tapped" },
            { "no land", many(food, 60) + ";" + many(clue, 30) + ";Food Fight" },
            { "tapped and untapped", many(food, 30) + ";" + many(food + "|Tapped", 30) + ";Food Fight;Forest;Forest" },
            { "one with a counter, one enchanted", many(food, 40) + ";" + food + "|Counters:P1P1=1;" + many(clue, 10) + ";Food Fight;Forest;Forest" },
            { "Treasures among them", many(food, 40) + ";" + many(treasure, 3) + ";" + many(blood, 10) + ";Krark-Clan Ironworks" },
            { "they are mana themselves", many(food, 40) + ";" + many(clue, 5) + ";Urza, Lord High Artificer;Food Fight" },
            { "creatures", many(food, 45) + ";March of the Machines;Forest;Forest" },
            { "Null Rod", many(food, 45) + ";Null Rod;Forest;Forest" },
        };
        try {
            for (String[] b : boards) {
                List<String> each = new ArrayList<>(), shared = new ArrayList<>();
                long[] ms = new long[2];
                AiChoiceTests.ask = g -> {
                    BridgeController c = (BridgeController) g.getRegisteredPlayers().get(0).getController();
                    for (int round = 0; round < 4; round++) for (int way = 0; way < 2; way++) {
                        BridgeController.shareAlike = way == 1;
                        long t = System.nanoTime();
                        List<BridgeController.Playable> l = c.playableAbilities();
                        if (round > 0) ms[way] += System.nanoTime() - t;
                        if (round == 3) for (BridgeController.Playable p : l) (way == 0 ? each : shared).add(p.sa().getHostCard().getId() + " " + p.sa().getHostCard().getName() + "/" + p.sa().getPayCosts() + "/" + p.affordable() + "/" + p.chain()
                                + "/" + p.onlyZero() + "/" + p.zeroPays() + "/" + p.price());
                    }
                };
                AiChoiceTests.board(2, 1, d -> null, "p0hand=Lightning Bolt;Craw Wurm;Deadly Dispute", "p0battlefield=" + b[1], "p1battlefield=Grizzly Bears;Hill Giant");
                System.out.println("  ALIKE " + b[0] + ": " + each.size() + " options, each " + ms[0] / 3_000_000 + " ms, shared " + ms[1] / 3_000_000 + " ms, " + each.stream().filter(s -> s.contains("/true/")).count() + " can be paid");
                List<String> only = new ArrayList<>();
                for (int i = 0; i < Math.max(each.size(), shared.size()); i++)
                    if (i >= each.size() || i >= shared.size() || !each.get(i).equals(shared.get(i))) only.add((i < each.size() ? each.get(i) : "-") + " <> " + (i < shared.size() ? shared.get(i) : "-"));
                if (each.isEmpty() || !only.isEmpty()) bad.add(b[0] + ": not the same list: " + only.stream().limit(3).toList());
                if (b[0].equals("Food Fight") && ms[1] * 3 > ms[0]) bad.add(b[0] + ": not quicker: " + ms[0] / 3_000_000 + " and " + ms[1] / 3_000_000 + " ms");
            }
        } finally { BridgeController.shareAlike = true; }
        LiveTests.check(bad.isEmpty(), String.join("; ", bad));
    }
}
