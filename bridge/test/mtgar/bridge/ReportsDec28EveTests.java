// Proliferate: reports of Dec 28, 2026, afternoon.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

/** Positions from players' reports of Dec 28, 2026, 11 AM to 3 PM. */
final class ReportsDec28EveTests {
    private ReportsDec28EveTests() {}

    static final String[] TESTS = { "r28Yuma", "r28SelflessSpirit", "r28GauntletFlash" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "r28Yuma" -> yuma(f);
            case "r28SelflessSpirit" -> spirit(f);
            case "r28GauntletFlash" -> gauntlet(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    /** fb-0552: the AI attacks with Yuma ("you may sacrifice a land. If you do, draw a card"): the land that gives something when it goes, goes. */
    private static void yuma(AiChoiceTests.Findings f) throws Exception {
        land(f, "Yuma, Proud Protector", "Desert of the True;Forest;Forest;Forest;Forest;Forest;Plains;Mountain", "Desert of the True", "plenty of lands");
        land(f, "Yuma, Proud Protector", "Desert of the True;Forest;Forest;Plains;Mountain", "Desert of the True", "six lands");
        land(f, "Yuma, Proud Protector;Titania, Protector of Argoth", "Forest;Forest;Forest;Plains;Mountain", "Forest", "a creature for any land");
        land(f, "Yuma, Proud Protector", "Forest;Forest;Forest;Forest;Forest;Forest;Plains;Mountain", "Forest", "no Desert, plenty of lands: as before");
        land(f, "Yuma, Proud Protector", "Desert of the True;Plains;Mountain", null, "four lands: it needs them");
        land(f, "Yuma, Proud Protector", "Desert of the True;Forest;Forest;Plains;Mountain", "Desert of the True", "six lands, a ten-drop in the library", DEAR);
        land(f, "Yuma, Proud Protector", "Forest;Forest;Forest;Plains;Mountain", null, "the same without a Desert: it keeps them, as before", DEAR);
    }

    private static final String DEAR = "p1library=" + "Wastes;".repeat(6) + "Ulamog, the Ceaseless Hunger;" + "Wastes;".repeat(5) + "Wastes";

    private static void land(AiChoiceTests.Findings f, String board, String lands, String goes, String why, String... more) throws Exception {
        List<String> lines = new ArrayList<>(List.of("p1battlefield=" + board + ";" + lands, "p1hand="));
        lines.addAll(List.of(more));
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> null, lines.toArray(new String[0]));
        String z = zones(s);
        System.out.println("  YUMA " + why + " -> " + z);
        f.check(s.has("ATTACK Opponent"), "it attacks: " + s.log);
        f.check(z.contains(goes == null ? "graveyard []" : "graveyard [" + goes + ", ]"), why + ": " + (goes == null ? "nothing" : goes) + " goes, but " + z);
    }

    private static String zones(AiChoiceTests.Seat s) {
        JsonObject p = BoardsQaTests.player(s.seen, "Opponent");
        StringBuilder o = new StringBuilder();
        for (String z : new String[] { "battlefield", "graveyard" }) {
            o.append(z).append(" [");
            if (p.has(z)) for (var x : p.getAsJsonArray(z)) o.append(x.getAsJsonObject().get("name").getAsString()).append(", ");
            o.append("] ");
        }
        return o.append("hand ").append(p.has("handCount") ? p.get("handCount") : p.has("handSize") ? p.get("handSize") : p.get("hand")).toString();
    }

    /** fb-0550: a creature that is sacrificed to make the others indestructible is used when that saves more than it costs. */
    private static void spirit(AiChoiceTests.Findings f) throws Exception {
        String angel = "Serra Angel;Hill Giant;Plains;Plains";
        save(f, true, "Selfless Spirit|Tapped;" + angel, "Colossal Dreadmaw;Colossal Dreadmaw", "Selfless Spirit", "Serra Angel");
        save(f, true, "Dauntless Escort|Tapped;" + angel, "Colossal Dreadmaw;Colossal Dreadmaw", "Dauntless Escort", "Serra Angel");
        save(f, true, "Selfless Savior|Tapped;" + angel, "Colossal Dreadmaw;Colossal Dreadmaw", "Selfless Savior", "Serra Angel");
        save(f, false, "Selfless Spirit|Tapped;Serra Angel;Plains", "Grizzly Bears", "Selfless Spirit", null);   // nothing of it dies
        save(f, false, "Selfless Spirit|Tapped;Memnite;Plains", "Colossal Dreadmaw", "Selfless Spirit", null);   // a 1/1 isn't worth it
    }

    private static void save(AiChoiceTests.Findings f, boolean uses, String theirs, String mine, String saver, String saved) throws Exception {
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, AiChoiceTests.attackAll(), "p0battlefield=" + mine, "p1battlefield=" + theirs, "p1life=11");
        System.out.println("  SPIRIT " + saver + " against " + mine + " -> life " + s.life("Opponent") + ", " + zones(s) + " log " + s.log);
        boolean cast = false;
        for (String x : s.log) cast |= x.startsWith("CAST Opponent " + saver) && x.contains("turn 1 ");
        f.check(cast == uses, saver + (uses ? " is used" : " is kept") + " against " + mine + ": " + s.log);
        if (saved != null) f.check(s.on("Opponent", saved) == 1, saved + " lives: " + zones(s));
    }

    /** fb-0549: Sigarda's Aid gives Assassin Gauntlet flash: it counts as something you can cast in an opponent's turn. */
    private static void gauntlet(AiChoiceTests.Findings f) throws Exception {
        List<String> stops = new ArrayList<>();
        AiChoiceTests.board(4, 5, d -> {
            if (!BoardsQaTests.is(d, "priority")) return null;
            boolean can = BoardsQaTests.opt(d, "Assassin Gauntlet") >= 0;
            stops.add("turn " + BoardsQaTests.turn(d) + " " + BoardsQaTests.phase(d) + (can ? " can cast it" : " can't"));
            return null;
        }, "p0hand=Assassin Gauntlet", "p0battlefield=Sigarda's Aid;Arna Kennerud, Skycaptain;Island;Island;Island;Island", "p1battlefield=Craw Wurm;Craw Wurm", "p2battlefield=Hill Giant");
        boolean other = false;
        for (String x : stops) { System.out.println("  GAUNTLET " + x); other |= x.startsWith("turn 2 ") && x.contains("can cast it"); }
        f.check(other, "it can be cast in an opponent's turn: " + stops);
    }
}
