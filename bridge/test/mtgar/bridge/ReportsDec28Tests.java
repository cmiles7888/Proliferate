// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.List;

import com.google.gson.JsonObject;

import forge.game.card.Card;
import forge.game.card.CounterEnumType;
import forge.game.zone.ZoneType;

/** The player reports of Dec 28, 2026. */
final class ReportsDec28Tests {
    private ReportsDec28Tests() {}

    static final String[] TESTS = { "r28Inspirit", "r28Worldslayer", "r28Arachno", "r28FaceOfBoe", "r28OozeElder", "r28WalkerCancel", "r28HasteFirst", "r28AthreosFaces", "r28Nils" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "r28Inspirit" -> inspirit(f);
            case "r28Worldslayer" -> worldslayer(f);
            case "r28Arachno" -> arachno(f);
            case "r28FaceOfBoe" -> faceOfBoe(f);
            case "r28OozeElder" -> oozeElder(f);
            case "r28WalkerCancel" -> walkerCancel(f);
            case "r28HasteFirst" -> hasteFirst(f);
            case "r28AthreosFaces" -> athreosFaces(f);
            case "r28Nils" -> nils(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    /** fb-0506: the AI's Inspirit, Flagship Vessel puts its counters somewhere at the beginning of combat. */
    private static void inspirit(AiChoiceTests.Findings f) throws Exception {
        String ship = "p1battlefield=Inspirit, Flagship Vessel|Counters:CHARGE=1;";
        Card cannon = after(ship + "Lux Cannon", "Lux Cannon");
        f.check(cannon.getCounters(CounterEnumType.CHARGE) >= 2, "Lux Cannon gets two charge counters: " + cannon.getCounters());
        Card memnite = after(ship + "Memnite;Mind Stone", "Memnite");
        f.check(memnite.getCounters(CounterEnumType.P1P1) == 1 && memnite.getCounters(CounterEnumType.CHARGE) == 0, "only a creature can use one: Memnite gets the +1/+1 counter: " + memnite.getCounters());
        Card chalice = after(ship + "Chalice of the Void|Counters:CHARGE=1", "Chalice of the Void");
        f.check(chalice.getCounters(CounterEnumType.CHARGE) == 1, "Chalice of the Void keeps its number: " + chalice.getCounters());
        Card yours = after(ship + "Mind Stone", "Lux Cannon", "p0battlefield=Lux Cannon");
        f.check(yours.getCounters(CounterEnumType.CHARGE) == 0, "your Lux Cannon gets none: " + yours.getCounters());
    }

    private static Card after(String ai, String card, String... more) throws Exception {
        List<String> lines = new ArrayList<>(List.of(more));
        lines.add(ai);
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> null, lines.toArray(new String[0]));
        for (forge.game.player.Player p : s.game.getRegisteredPlayers()) for (Card c : p.getCardsIn(ZoneType.Battlefield)) if (c.getName().equals(card)) return c;
        throw new AssertionError(card + " is gone: " + s.log);
    }

    private static int count(AiChoiceTests.Seat s, int who, String card) {
        int n = 0;
        for (Card c : s.game.getRegisteredPlayers().get(who).getCardsIn(ZoneType.Battlefield)) if (c.getName().startsWith(card)) n++;
        return n;
    }

    /** fb-0510: Worldslayer on Zurgo destroys creatures as well as lands; Zurgo (your turn) and Worldslayer stay. */
    private static void worldslayer(AiChoiceTests.Findings f) throws Exception {
        JsonObject[] then = { null };   // your second main phase, right after the hit
        AiChoiceTests.board(3, 2, d -> {
            if (then[0] == null && BoardsQaTests.phase(d).equals("MAIN2")) then[0] = d.getAsJsonObject("state");
            return BoardsQaTests.is(d, "attack") ? choose(d, "Zurgo") : null;
        }, "p0hand=Darksteel Relic", "p0battlefield=Zurgo Helmsmasher|Id:11;Worldslayer|Id:12|AttachedTo:11;Mountain;Grizzly Bears",
                "p1battlefield=Forest;Grizzly Bears|Tapped;Darksteel Myr|Tapped", "p2battlefield=Island;Wind Drake|Tapped");
        f.check(then[0] != null, "looked at right after the hit");
        if (then[0] == null) return;
        f.check(on(then[0], "You", "Mountain") + on(then[0], "Opponent", "Forest") + on(then[0], "Third", "Island") == 0, "every land is gone");
        f.check(on(then[0], "You", "Grizzly Bears") + on(then[0], "Opponent", "Grizzly Bears") + on(then[0], "Third", "Wind Drake") == 0, "and every creature that can be destroyed");
        f.check(on(then[0], "You", "Zurgo Helmsmasher") == 1 && on(then[0], "You", "Worldslayer") == 1 && on(then[0], "Opponent", "Darksteel Myr") == 1, "Zurgo, Worldslayer and an indestructible creature stay");
    }

    private static int on(JsonObject state, String who, String card) { return BoardsQaTests.count(state, who, "battlefield", card); }

    /** fb-0513: two attackers, Arachnogenesis, with and without Spiders in front of them. */
    private static void arachno(AiChoiceTests.Findings f) throws Exception {
        for (boolean block : new boolean[] { false, true }) {
            boolean[] cast = { false }, blocked = { false };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> {
                if (BoardsQaTests.is(d, "block")) {
                    if (!block || d.getAsJsonArray("options").isEmpty()) return null;
                    blocked[0] = true;
                    return BoardsQaTests.pick(d, d.getAsJsonArray("options").get(0).getAsJsonObject().get("id").getAsInt());
                }
                if (!BoardsQaTests.is(d, "priority") || BoardsQaTests.turn(d) != 2 || !BoardsQaTests.phase(d).contains("ATTACKERS")) return null;
                JsonObject r = choose(d, "Arachnogenesis");
                if (r != null) cast[0] = true;
                return r;
            }, "p0hand=Arachnogenesis", "p0battlefield=Forest;Forest;Forest", "p1battlefield=Brindle Boar;Axebane Beast");
            System.out.println("  Arachnogenesis, block " + block + ": cast " + cast[0] + ", blocked " + blocked[0] + ", " + s.log);
            f.check(cast[0] && (!block || blocked[0]), "two attackers, the spell is cast" + (block ? ", a Spider blocks" : ""));
            f.check(s.life("You") == 30, "no damage to you: " + s.life("You"));
            f.check(count(s, 0, "Spider") == 2, "both Spiders live: " + count(s, 0, "Spider"));
        }
    }

    /** Found by an automatic game (PreconSoak, Dec 28): The Face of Boe offered the suspend spells of every hand, and the AI that had it lost its turn to an error. */
    private static void faceOfBoe(AiChoiceTests.Findings f) throws Exception {
        StringBuilder asked = new StringBuilder();
        boolean[] used = { false };
        AiChoiceTests.board(2, 2, d -> {
            if (used[0] && !BoardsQaTests.is(d, "priority")) asked.append(d);
            if (used[0] || !BoardsQaTests.is(d, "priority")) return null;
            JsonObject r = choose(d, "The Face of Boe");
            used[0] = r != null;
            return r;
        }, "p0hand=Rift Bolt", "p0battlefield=The Face of Boe;Mountain", "p1hand=Search for Tomorrow", "p1battlefield=Forest");
        f.check(used[0] && asked.indexOf("Rift Bolt") >= 0, "you are asked about your Rift Bolt: " + used[0] + " " + asked);
        f.check(asked.indexOf("Search for Tomorrow") < 0, "and never see the opponent's card: " + asked);
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> null, "p1hand=Rift Bolt;Raging Goblin", "p1battlefield=The Face of Boe;Mountain;Mountain");
        f.check(count(s, 1, "Raging Goblin") == 1, "the AI with The Face of Boe still plays its cards: " + s.log);
        int left = 0;
        for (Card c : s.game.getRegisteredPlayers().get(1).getCardsIn(ZoneType.Hand)) if (c.getName().equals("Rift Bolt")) left++;
        f.check(left == 0, "and casts Rift Bolt with it: " + s.log);
    }

    /** fb-0522, fb-0521: Scavenging Ooze with a Forest and cards only in other graveyards, and Sakura-Tribe Elder, can be used at every stop. */
    private static void oozeElder(AiChoiceTests.Findings f) throws Exception {
        List<String> stops = new ArrayList<>();
        boolean[] used = { false, false };
        AiChoiceTests.Seat s = AiChoiceTests.board(4, 6, d -> {
            if (BoardsQaTests.is(d, "target")) return BoardsQaTests.pick(d, d.getAsJsonArray("options").get(0).getAsJsonObject().get("id").getAsInt());
            if (!BoardsQaTests.is(d, "priority")) return null;
            StringBuilder o = new StringBuilder();
            for (var x : d.getAsJsonArray("options")) {
                JsonObject q = x.getAsJsonObject();
                String n = q.has("card") && q.get("card").isJsonObject() ? q.getAsJsonObject("card").get("name").getAsString() : "";
                if (n.equals("Scavenging Ooze") || n.equals("Sakura-Tribe Elder")) o.append(n).append(q.has("affordable") && !q.get("affordable").getAsBoolean() ? " too dear; " : " yes; ");
            }
            stops.add("turn " + BoardsQaTests.turn(d) + " " + BoardsQaTests.phase(d) + ": " + o);
            if (BoardsQaTests.turn(d) == 5 && !used[0]) { JsonObject r = choose(d, "Scavenging Ooze"); used[0] = r != null; if (r != null) return r; }
            if (BoardsQaTests.turn(d) == 5 && !used[1]) { JsonObject r = choose(d, "Sakura-Tribe Elder"); used[1] = r != null; if (r != null) return r; }
            return null;
        }, "p0hand=Darksteel Relic", "p0battlefield=Scavenging Ooze;Sakura-Tribe Elder;Carrion Feeder;Forest", "p1graveyard=Grizzly Bears;Island", "p2graveyard=Raging Goblin");
        for (String x : stops) System.out.println("  " + x);
        f.check(!stops.isEmpty(), "you get to act");
        for (String x : stops) if (!x.startsWith("turn 5")) f.check(x.contains("Ooze yes") && x.contains("Elder yes"), "both can be used, " + x);
        f.check(used[0] && used[1], "and both are used: " + s.log);
    }

    /** fb-0524: Cancel at any question of a planeswalker's ability leaves the ability to be used. One game per ability. */
    private static void walkerCancel(AiChoiceTests.Findings f) throws Exception {
        for (String walker : new String[] { "Chandra, Torch of Defiance", "Liliana of the Veil", "Jace, the Mind Sculptor", "Garruk Wildspeaker", "Vraska, Golgari Queen", "Tamiyo, Field Researcher", "Ugin, the Spirit Dragon", "Karn Liberated", "Nissa, Who Shakes the World" }) {
            int[] all = { 1 };
            for (int i = 0; i < all[0]; i++) {
                int which = i;
                StringBuilder way = new StringBuilder();
                int[] left = { -1 };
                boolean[] clicked = { false }, stacked = { false };
                AiChoiceTests.board(2, 2, d -> {
                    JsonObject state = d.getAsJsonObject("state");
                    if (BoardsQaTests.is(d, "priority")) {
                        List<JsonObject> mine = new ArrayList<>();
                        for (var x : d.getAsJsonArray("options")) {
                            JsonObject q = x.getAsJsonObject();
                            if (q.has("card") && q.get("card").isJsonObject() && q.getAsJsonObject("card").get("name").getAsString().equals(walker)) mine.add(q);
                        }
                        if (!clicked[0]) {
                            all[0] = Math.max(1, mine.size());
                            if (mine.isEmpty()) { way.append("nothing offered"); return BoardsQaTests.concede(); }
                            clicked[0] = true;
                            way.append(mine.get(which).get(mine.get(which).has("ability") ? "ability" : "label").getAsString());
                            return BoardsQaTests.pick(d, mine.get(which).get("id").getAsInt());
                        }
                        if (state.has("stack") && state.getAsJsonArray("stack").size() > 0) { stacked[0] = true; way.append(" [on the stack]"); return null; }
                        left[0] = mine.size();
                        return BoardsQaTests.concede();
                    }
                    if (!clicked[0]) return null;
                    for (var x : d.getAsJsonArray("options")) {
                        JsonObject q = x.getAsJsonObject();
                        if (q.has("button") && q.get("button").getAsString().equals("cancel") || q.has("label") && q.get("label").getAsString().startsWith("Cancel")) {
                            way.append(stacked[0] ? " [while it resolves, at " : " [before it is used, at ").append(d.get("kind").getAsString()).append(": '").append(q.get("label").getAsString()).append("' on '").append(d.has("prompt") ? d.get("prompt").getAsString() : "").append("']");
                            return BoardsQaTests.pick(d, q.get("id").getAsInt());
                        }
                    }
                    way.append(" [no cancel at ").append(d.get("kind").getAsString()).append("]");
                    return null;
                }, "p0hand=Darksteel Relic;Shock", "p0battlefield=" + walker + "|Counters:LOYALTY=9;Forest;Forest;Mountain;Grizzly Bears", "p1battlefield=Grizzly Bears;Memnite");
                String said = walker + ": " + way + " -> " + left[0] + " of " + all[0] + " left";
                System.out.println("  WAY " + said);
                boolean before = way.indexOf("before it is used") >= 0 && !stacked[0];
                f.check(!before || left[0] == all[0], said);
            }
        }
    }

    /** GitHub 51: the AI casts a creature before combat when one of its permanents will give that creature haste, and attacks with it. */
    private static void hasteFirst(AiChoiceTests.Findings f) throws Exception {
        haste(f, true, "Cosmic Spider-Man", "Giant Spider", "Forest;Forest;Forest;Forest");
        haste(f, true, "Duke Ulder Ravengard", "Grizzly Bears", "Forest;Forest");
        haste(f, true, "Halana and Alena, Partners", "Grizzly Bears", "Forest;Forest");
        haste(f, true, "Xenagos, God of Revels", "Grizzly Bears", "Forest;Forest");   // these two worked before: their card files say so
        haste(f, true, "Goblin Warchief", "Goblin Piker", "Mountain;Mountain");
        haste(f, false, "Cosmic Spider-Man", "Grizzly Bears", "Forest;Forest");   // no Spider: after combat, as before
        haste(f, false, "Goblin Warchief", "Grizzly Bears", "Forest;Forest");
        haste(f, false, "Odric, Lunarch Marshal", "Grizzly Bears", "Forest;Forest");   // shares haste only when somebody has it
        haste(f, false, "Surrak, the Hunt Caller", "Grizzly Bears", "Forest;Forest");   // needs 8 power in all: 5 + 2 is not enough
    }

    private static void haste(AiChoiceTests.Findings f, boolean first, String giver, String card, String lands) throws Exception {
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> null, "p1hand=" + card, "p1battlefield=" + giver + ";" + lands);
        String cast = "", hit = "";
        for (String x : s.log) {
            if (cast.isEmpty() && x.startsWith("CAST Opponent " + card)) cast = x;   // the first: a trigger of the card is logged like this too (myriad)
            if (x.startsWith("ATTACK Opponent") && x.contains(card)) hit = x;
        }
        System.out.println("  HASTE " + giver + " + " + card + ": " + s.log);
        if (first) f.check(cast.contains("turn 2 MAIN1") && hit.contains("turn 2"), giver + ": " + card + " is cast first and attacks: " + s.log);
        else f.check(cast.contains("turn 2 MAIN2"), giver + " gives " + card + " no haste, so it waits: " + s.log);
    }

    /** fb-0529: Athreos returns a card whose back is the creature, and a manifested card that is no creature, also from an opponent's side. */
    private static void athreosFaces(AiChoiceTests.Findings f) throws Exception {
        String athreos = "p0battlefield=Athreos, God of Passage;Swamp;Swamp;Swamp;Swamp;Swamp;Swamp;";
        faces(f, "Mutilate", athreos + "Westvale Abbey|Transformed", "Westvale Abbey", true);   // Ormendal is indestructible: -X/-X, so six Swamps and more
        faces(f, "Damnation", athreos.replace("Swamp;Swamp;", "Plains;Plains;Swamp;Swamp;") , "Mind Stone", true, "p0library=Mind Stone;Mind Stone;Mind Stone");   // manifested by Soul Summons
        faces(f, "Damnation", athreos + "Mind Stone", "Mind Stone", false);   // a plain Mind Stone stays where it is
        faces(f, "Damnation", athreos, "Mind Stone", true, "p1battlefield=Mind Stone|FaceDown|Owner:P0");
        faces(f, "Damnation", athreos, "Grizzly Bears", true, "p1battlefield=Grizzly Bears|Owner:P0");
    }

    private static void faces(AiChoiceTests.Findings f, String wipe, String mine, String card, boolean back, String... more) throws Exception {
        List<String> lines = new ArrayList<>(List.of("p0hand=" + (more.length > 0 && more[0].startsWith("p0library") ? "Soul Summons;" : "") + wipe, wipe.equals("Mutilate") ? mine.replace("Passage;", "Passage;Swamp;Swamp;Swamp;") : mine, "p1life=3"));   // at 3 life nobody pays 3
        lines.addAll(List.of(more));
        boolean[] cast = { false };
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
            if (cast[0] || !BoardsQaTests.is(d, "priority")) return null;
            JsonObject r = choose(d, "Soul Summons");
            if (r != null || !BoardsQaTests.stackEmpty(d)) return r;
            r = choose(d, wipe);
            cast[0] = r != null;
            return r;
        }, lines.toArray(new String[0]));
        StringBuilder where = new StringBuilder();
        for (ZoneType z : new ZoneType[] { ZoneType.Hand, ZoneType.Graveyard, ZoneType.Battlefield })
            for (forge.game.player.Player p : s.game.getRegisteredPlayers()) for (Card c : p.getCardsIn(z)) if (c.getName().equals(card) || c.getPaperCard() != null && c.getPaperCard().getName().equals(card)) where.append(z).append(' ');
        System.out.println("  FACES " + String.join(" | ", lines) + " -> " + where + s.log);
        f.check(cast[0] && where.toString().startsWith("Hand") == back && s.log.toString().contains("CAST You Athreos") == back, card + (back ? " comes back to your hand: " : " stays: ") + where + s.log);
    }

    /** fb-0533: a creature with 8 charge counters attacks the one with Nils: the question to pay says which card asks for it. */
    private static void nils(AiChoiceTests.Findings f) throws Exception {
        StringBuilder tax = new StringBuilder(), asked = new StringBuilder();
        boolean[] went = { false };
        AiChoiceTests.board(3, 2, d -> {
            if (BoardsQaTests.is(d, "attack") && !went[0]) {
                for (var x : d.getAsJsonArray("options")) {
                    JsonObject q = x.getAsJsonObject();
                    tax.append(q.get("label")).append(" tax ").append(q.get("attackTax")).append("; ");
                }
                went[0] = true;
                return choose(d, "Memnite");
            }
            if (went[0] && asked.length() == 0 && !BoardsQaTests.is(d, "priority")) { JsonObject c = d.deepCopy(); c.remove("state"); asked.append(c); }
            return null;
        }, "p0hand=Darksteel Relic", "p0battlefield=Memnite|Counters:CHARGE=8;" + "Swamp;Swamp;Swamp;Swamp;Swamp;Swamp;Swamp;Swamp", "p1battlefield=Nils, Discipline Enforcer");
        System.out.println("  NILS options: " + tax);
        System.out.println("  NILS asked: " + asked);
        f.check(asked.indexOf("Pay {8}, or Memnite doesn't attack Opponent (Nils, Discipline Enforcer)") >= 0 && asked.indexOf("attackPay") >= 0, "the question names Nils and what not paying means");
        f.check(tax.indexOf("{X}") < 0 && tax.indexOf("{8}") >= 0, "the price before the attack is 8, without an X: " + tax);
    }

    private static JsonObject choose(JsonObject d, String label) {
        int id = BoardsQaTests.opt(d, label);
        return id < 0 ? null : BoardsQaTests.pick(d, id);
    }
}
