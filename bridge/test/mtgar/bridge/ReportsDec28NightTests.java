// Proliferate: reports of Dec 28, 2026, evening.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

/** Positions from players' reports of Dec 28, 2026, 3 PM to 7 PM. */
final class ReportsDec28NightTests {
    private ReportsDec28NightTests() {}

    static final String[] TESTS = { "r28CantBlock", "r28Beacon", "r28Ardenn" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "r28CantBlock" -> cantBlock(f);
            case "r28Beacon" -> beacon(f);
            case "r28Ardenn" -> ardenn(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    /** fb-0569: Command Beacon puts the commander into your hand; whoever says yes to every question gets it too. */
    private static void beacon(AiChoiceTests.Findings f) throws Exception {
        String lands = many("Forest", 4) + ";" + many("Swamp", 4), miirym = "p0command=Miirym, Sentinel Wyrm|IsCommander";
        for (String card : new String[] { "Command Beacon", "Netherborn Altar" }) {
            List<String> asked = new ArrayList<>();
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> yes(d, card, null, asked), "p0battlefield=" + card + ";" + lands, miirym, "p1battlefield=Craw Wurm");
            f.check(s.cast("You", card).size() == 1, card + " is used: " + s.log);
            f.check(BoardsQaTests.count(s.seen, "You", "hand", "Miirym, Sentinel Wyrm") == 1, card + ": the commander is in your hand; asked: " + asked);
            f.check(asked.stream().noneMatch(q -> q.contains("command zone instead")), card + ": no question to undo it: " + asked);
        }
        // from the battlefield it is your call, as before
        List<String> asked = new ArrayList<>();
        AiChoiceTests.board(2, 2, d -> yes(d, "Unsummon", "Miirym", asked), "p0hand=Unsummon", "p0battlefield=Miirym, Sentinel Wyrm|IsCommander;Island;Island;Island;Island", "p1battlefield=Craw Wurm");
        f.check(asked.stream().anyMatch(q -> q.contains("command zone instead")), "Unsummon on your commander still asks: " + asked);
    }

    /** fb-0570: Ardenn attaches to a creature or a player; what can't go on the target isn't asked about, and one line says so. */
    private static void ardenn(AiChoiceTests.Findings f) throws Exception {
        String[] b = { "p0battlefield=Ardenn, Intrepid Archaeologist;Grizzly Bears;Lightning Greaves;Colossus Hammer;Curse of Opulence|EnchantingPlayer:P1;Plains", "p1battlefield=Craw Wurm" };
        //          target, questions "Do you want to attach", how many end up on it, what the one line says
        Object[][] cases = { { "Grizzly Bears", 2, 2, "Curse of Opulence can't be attached to Grizzly Bears" }, { "Lightning Greaves", 0, 0, "Nothing you have can be attached to Lightning Greaves" },
                { "Plains", 0, 0, "Nothing you have can be attached to Plains" } };
        for (Object[] c : cases) {
            List<String> asked = new ArrayList<>();
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> yes(d, null, (String) c[0], asked), b);
            long n = asked.stream().filter(q -> q.contains("want to attach")).count();
            f.check(n == (int) c[1], c[0] + ": asked " + n + " times, not " + c[1] + ": " + asked);
            int on = 0;
            for (String e : new String[] { "Lightning Greaves", "Colossus Hammer" }) for (var x : BoardsQaTests.player(s.seen, "You").getAsJsonArray("battlefield"))
                if (ScriptPolicy.str(x.getAsJsonObject(), "name").equals(e) && x.getAsJsonObject().has("attachedTo") && !x.getAsJsonObject().get("attachedTo").isJsonNull()) on++;
            f.check(on == (int) c[2], c[0] + ": " + on + " attached, not " + c[2]);
            int told = 0;
            for (var m : s.kept) if (ScriptPolicy.str(m, "text").contains((String) c[3])) told++;
            f.check(told == 1, c[0] + ": said once: " + s.kept);
        }
    }

    /** Uses `card` once, picks `target` where it is offered, and says Yes to everything else. */
    private static com.google.gson.JsonObject yes(com.google.gson.JsonObject d, String card, String target, List<String> asked) {
        if (BoardsQaTests.is(d, "priority")) {
            if (card == null || asked.contains("used") || !BoardsQaTests.stackEmpty(d)) return null;
            for (var e : d.getAsJsonArray("options")) {
                String l = ScriptPolicy.str(e.getAsJsonObject(), "label");
                if (l.contains(card) && !l.startsWith("Tap for mana")) { asked.add("used"); return BoardsQaTests.pick(d, e.getAsJsonObject().get("id").getAsInt()); }
            }
            return null;
        }
        asked.add(ScriptPolicy.str(d, "prompt").replace("\n", " "));
        if (!d.has("options")) return null;
        if (target != null && BoardsQaTests.is(d, "target") && BoardsQaTests.opt(d, target) >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, target));
        return BoardsQaTests.opt(d, "Yes") >= 0 ? BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Yes")) : null;
    }

    /** fb-0563: "target creature can't block this turn" is only paid for on a creature whose controller is attacked. */
    private static void cantBlock(AiChoiceTests.Findings f) throws Exception {
        for (String[] c : new String[][] { { "Pia Nalaar", "Pia Nalaar;T:c_a_clue_draw;T:c_a_clue_draw;T:c_a_clue_draw;" + many("Mountain", 4) },
                { "Lambholt Harrier", "Lambholt Harrier;" + many("Mountain", 8) } }) {
            String card = c[0], own = c[1] + ";";
            // the report: your creature is stopped, and the attack goes at somebody else
            pays(f, false, 3, card, own + "Colossal Dreadmaw;Hill Giant", "p0battlefield=Craw Wurm", "p2battlefield=Plains", "p2life=6");
            pays(f, false, 4, card, own + "Colossal Dreadmaw;Colossal Dreadmaw", "p0battlefield=Craw Wurm;Hill Giant", "p2battlefield=Plains", "p3battlefield=Grizzly Bears", "p2life=5");
            pays(f, false, 3, card, own + "Serra Angel", "p0battlefield=Craw Wurm", "p2battlefield=Plains");   // nobody can block her anyway
            // and it is still used where it does something
            pays(f, true, 2, card, own + "Colossal Dreadmaw;Hill Giant", "p0battlefield=Craw Wurm", "p0life=8");
            pays(f, true, 2, card, own + "Colossal Dreadmaw", "p0battlefield=Craw Wurm");
            pays(f, null, 2, card, own + "Hill Giant;Hill Giant", "p0battlefield=Craw Wurm");
            pays(f, null, 3, card, own + "Hill Giant;Hill Giant", "p0battlefield=Craw Wurm", "p2battlefield=Colossal Dreadmaw");
            pays(f, true, 3, card, own + "Colossal Dreadmaw", "p0battlefield=Craw Wurm", "p0life=5", "p2battlefield=Enormous Baloth;Colossal Dreadmaw");
        }
        // it taps for it, so it isn't one of the attackers itself
        pays(f, false, 3, "Zirda, the Dawnwaker", "Zirda, the Dawnwaker;" + many("Mountain", 3), "p0battlefield=Craw Wurm", "p2battlefield=Colossal Dreadmaw");
        pays(f, null, 3, "Zirda, the Dawnwaker", "Zirda, the Dawnwaker;Colossal Dreadmaw;" + many("Mountain", 3), "p0battlefield=Craw Wurm", "p2battlefield=Plains", "p2life=6");
        // a trigger that has to stop somebody: the blocker of the player it attacks
        pays(f, true, 3, "Goblin Heelcutter", "Goblin Heelcutter;Colossal Dreadmaw;Hill Giant;Hill Giant", "p0battlefield=Craw Wurm;Enormous Baloth", "p2battlefield=Grizzly Bears", "p2life=6");
    }

    private static String many(String card, int n) { return String.join(";", java.util.Collections.nCopies(n, card)); }

    /** Plays the AI's turn 2. uses: true = it must use it, null = only never for nothing. */
    private static void pays(AiChoiceTests.Findings f, Boolean uses, int players, String card, String theirs, String... more) throws Exception {
        List<String> lines = new ArrayList<>(List.of("p1battlefield=" + theirs));
        lines.addAll(List.of(more));
        AiChoiceTests.Seat s = AiChoiceTests.board(players, 3, d -> null, lines.toArray(new String[0]));
        int used = 0;
        for (String c : s.cast("Opponent", card)) {
            if (!c.contains("@ turn 2 ")) continue;
            used++;
            String target = c.substring(c.indexOf(" -> ") + 4).replace("[", "");
            String owner = null;
            for (int i = 0; i < more.length; i++) if (more[i].contains("battlefield="))
                for (String x : more[i].substring(more[i].indexOf('=') + 1).split(";")) if (target.startsWith(x)) owner = new String[] { "You", "Opponent", "Third", "Fourth" }[more[i].charAt(1) - '0'];
            f.check(owner != null && s.has("ATTACK Opponent -> " + owner + ":"), "stops " + target + " and attacks " + owner + ": " + s.log);
        }
        System.out.println("  CANTBLOCK used " + used + " time(s)");
        if (uses != null) f.check(used > 0 == uses, card + (uses ? " is used" : " is kept") + ": " + s.log);
    }
}
