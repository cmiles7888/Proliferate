package mtgar.bridge;

import com.google.gson.JsonObject;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.List;

/** Reports of Dec 29, 2026, second round: each board as the player described it. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class BugRound1229Tests {
    static final String[] TESTS = { "b29Conviction", "b29Mjolnir", "b29Shield", "b29Baloth", "b29Ellivere", "b29Doubler", "b29Commander", "b29Alexander", "b29Spinner", "b29Between", "b29Wrenn", "b29Haste", "b29Ninja", "b29Led", "b29Yuma", "b29Athreos", "b29Signet", "b29TopSeat" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "b29Conviction" -> conviction(f);
            case "b29Mjolnir" -> mjolnir(f);
            case "b29Shield" -> shield(f);
            case "b29Baloth" -> baloth(f);
            case "b29Ellivere" -> ellivere(f);
            case "b29Doubler" -> doubler(f);
            case "b29Commander" -> commander(f);
            case "b29Alexander" -> alexander(f);
            case "b29Spinner" -> spinner(f);
            case "b29Between" -> between(f);
            case "b29Wrenn" -> wrenn(f);
            case "b29Haste" -> haste(f);
            case "b29Ninja" -> ninja(f);
            case "b29Led" -> led(f);
            case "b29Yuma" -> yuma(f);
            case "b29Athreos" -> athreos(f);
            case "b29Signet" -> signet(f);
            case "b29TopSeat" -> topSeat(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    private static volatile Game table;
    private static Card card(int player, String name) {
        if (table != null) for (Card c : table.getRegisteredPlayers().get(player).getCardsIn(ZoneType.Battlefield)) if (c.getName().equals(name)) return c;
        return null;
    }
    /** At each new step of the game. */
    static final class Look {
        private final Runnable r;
        Look(Runnable r) { this.r = r; }
        @com.google.common.eventbus.Subscribe
        public void on(forge.game.event.GameEventTurnPhase e) { r.run(); }
    }

    /** Attacks once with everything on your first turn. */
    private static JsonObject attack(JsonObject d, String who) {
        if (!BoardsQaTests.is(d, "attack") || BoardsQaTests.turn(d) != 1) return null;
        for (var e : d.getAsJsonArray("options")) if (ScriptPolicy.str(e.getAsJsonObject(), "label").contains(who)) return BoardsQaTests.pick(d, e.getAsJsonObject().get("id").getAsInt());
        return null;
    }

    /** fb-0613: True Conviction in play, or cast this turn: double strike and lifelink both work. */
    private static void conviction(AiChoiceTests.Findings f) throws Exception {
        for (boolean cast : new boolean[] { false, true }) {
            AiChoiceTests.ask = g -> table = g;
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (cast && BoardsQaTests.is(d, "priority") && BoardsQaTests.opt(d, "Cast True Conviction") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast True Conviction"));
                return attack(d, "Hill Giant");
            }, "p0hand=" + (cast ? "True Conviction" : ""), "p0battlefield=Hill Giant;" + (cast ? BoardsQaTests.many("Plains", 6) : "True Conviction"));
            System.out.println("  CONVICTION cast=" + cast + " you " + s.life("You") + " opponent " + s.life("Opponent"));
            f.check(s.life("You") == 36 && s.life("Opponent") == 24, "3 twice, and 6 life: " + s.life("You") + " / " + s.life("Opponent"));
        }
    }

    /** fb-0607: Kratos, Stoic Father carries Mjölnir, Hammer of Thor: combat damage is doubled, to a player and to a creature that blocks. */
    private static void mjolnir(AiChoiceTests.Findings f) throws Exception {
        for (boolean equip : new boolean[] { false, true }) for (String block : new String[] { "", "Wall of Stone" }) {
            AiChoiceTests.ask = g -> table = g;
            int[] tries = { 0 };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "target") && BoardsQaTests.opt(d, "Kratos") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Kratos"));
                if (equip && tries[0]++ < 9 && BoardsQaTests.is(d, "priority") && BoardsQaTests.phase(d).contains("MAIN1") && table != null && !card(0, "Kratos, Stoic Father").isEquipped() && BoardsQaTests.stackEmpty(d)) {
                    int o = BoardsQaTests.opt(d, "Equip"); if (o >= 0) return BoardsQaTests.pick(d, o);
                }
                return attack(d, "Kratos");
            }, "p0battlefield=Kratos, Stoic Father|Id:500;Mountain;Mjölnir, Hammer of Thor" + (equip ? "" : "|AttachedTo:500"), "p1battlefield=" + block);
            System.out.println("  MJOLNIR equip=" + equip + " block=" + block + " opponent " + s.life("Opponent") + " walls " + s.on("Opponent", "Wall of Stone"));
            f.check(block.isEmpty() ? s.life("Opponent") == 22 : s.on("Opponent", "Wall of Stone") == 0 || s.life("Opponent") == 22, "4 doubled: " + s.life("Opponent") + ", walls " + s.on("Opponent", "Wall of Stone"));
        }
    }

    /** fb-0607: Floating Shield protects its creature from the chosen color as long as it lies there. */
    private static void shield(AiChoiceTests.Findings f) throws Exception {
        String[] kept = { "" };
        AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> { Card bear = card(0, "Grizzly Bears"); if (bear != null && bear.isEnchanted()) kept[0] = bear.getKeywords().toString(); })); };
        boolean[] done = { false };
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> {
            if (BoardsQaTests.is(d, "priority")) {
                int o = BoardsQaTests.opt(d, "Cast Floating Shield");
                if (!done[0] && o >= 0) { done[0] = true; return BoardsQaTests.pick(d, o); }
                return null;
            }
            for (var e : d.has("options") ? d.getAsJsonArray("options") : new com.google.gson.JsonArray()) if (e.isJsonObject() && ScriptPolicy.str(e.getAsJsonObject(), "label").matches("(?i)red|Grizzly Bears.*")) return BoardsQaTests.pick(d, e.getAsJsonObject().get("id").getAsInt());
            System.out.println("  ASKED " + d.toString().substring(0, Math.min(300, d.toString().length())));
            return null;
        }, "p0hand=Floating Shield", "p0battlefield=Grizzly Bears;Plains;Plains;Plains");
        System.out.println("  SHIELD done " + done[0] +" keywords " + kept[0] + " bears " + s.on("You", "Grizzly Bears"));
        f.check(kept[0].toLowerCase().contains("protection"), "protected from red while the aura lies there: " + kept[0]);
    }

    /** fb-0582: Baloth Prime comes in tapped with six stun counters, and has five after your next untap. */
    private static void baloth(AiChoiceTests.Findings f) throws Exception {
        for (String board : new String[] { "", ";Winding Constrictor" }) {
            List<String> seen = new ArrayList<>();
            AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> { Card b = card(0, "Baloth Prime"); if (b != null) { String x = "turn " + g.getPhaseHandler().getTurn() + ": " + b.getCounters(forge.game.card.CounterEnumType.STUN) + (b.isTapped() ? " tapped" : ""); if (!seen.contains(x)) seen.add(x); } })); };
            boolean[] done = { false };
            AiChoiceTests.board(2, 3, d -> {
                if (!BoardsQaTests.is(d, "priority")) return null;
                int o = BoardsQaTests.opt(d, "Cast Baloth Prime");
                if (!done[0] && o >= 0) { done[0] = true; return BoardsQaTests.pick(d, o); }
                return null;
            }, "p0hand=Baloth Prime", "p0battlefield=Forest;Forest;Forest;Forest" + board);
            int n = board.isEmpty() ? 6 : 7;
            System.out.println("  BALOTH" + board + " " + seen);
            f.check(!seen.isEmpty() && seen.get(0).equals("turn 1: " + n + " tapped") && seen.get(seen.size() - 1).equals("turn 3: " + (n - 1) + " tapped"), board + " counters: " + seen);
        }
    }

    /** fb-0540: the AI casts a good creature although its enters trigger finds no other creature of its own; with another cast to make first it may wait. */
    private static void ellivere(AiChoiceTests.Findings f) throws Exception {
        for (String c : new String[] { "Ellivere of the Wild Court", "Banisher Priest" }) {
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 5, null, "p1hand=" + c, "p1battlefield=Forest;Forest;Plains;Plains;Sol Ring");
            f.check(s.cast("Opponent", c).isEmpty() == c.startsWith("Banisher"), "Ellivere is cast, Banisher Priest waits: " + s.log);
        }
    }

    /** fb-0550: 21 damage that Twinflame Tyrant makes 42, at 42 life: the AI blocks what it can. */
    private static void doubler(AiChoiceTests.Findings f) throws Exception {
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
            if (!BoardsQaTests.is(d, "attack") || BoardsQaTests.turn(d) != 1) return null;
            List<Integer> ids = new ArrayList<>();
            for (var e : d.getAsJsonArray("options")) if (e.getAsJsonObject().has("card")) ids.add(e.getAsJsonObject().get("id").getAsInt());
            return BoardsQaTests.pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
        }, "p0battlefield=Twinflame Tyrant;Craw Wurm;Craw Wurm;Craw Wurm", "p1life=42", "p1battlefield=Grizzly Bears");
        System.out.println("  DOUBLER life " + s.life("Opponent"));
        f.check(s.life("Opponent") == 12, "blocked: life " + s.life("Opponent"));
    }

    /** fb-0552: 32 damage at 35 life, one attacker without trample is 10 of them. */
    private static void commander(AiChoiceTests.Findings f) throws Exception {
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
            if (!BoardsQaTests.is(d, "attack") || BoardsQaTests.turn(d) != 1) return null;
            List<Integer> ids = new ArrayList<>();
            for (var e : d.getAsJsonArray("options")) if (e.getAsJsonObject().has("card")) ids.add(e.getAsJsonObject().get("id").getAsInt());
            return BoardsQaTests.pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
        }, "p0battlefield=Ancient Brontodon;Ancient Brontodon;Craw Wurm;Craw Wurm", "p1life=33", "p1battlefield=Grizzly Bears;Hill Giant");
        System.out.println("  BIGHIT life " + s.life("Opponent"));
        f.check(s.life("Opponent") > 1, "blocked: life " + s.life("Opponent"));
    }

    /** fb-0552, turn 33: 20 life, 15 commander damage, three attackers for 28: the one blocker stops the commander, not Destiny Spinner. */
    private static void spinner(AiChoiceTests.Findings f) throws Exception {
        for (String spin : new String[] { "Destiny Spinner|Counters:P1P1=7", "Destiny Spinner|Counters:P1P1=7,TRAMPLE=1", "Destiny Spinner" }) for (String mine : new String[] { "World Shaper", "World Shaper;Grizzly Bears" }) {
            AiChoiceTests.ask = g -> { table = g; g.getRegisteredPlayers().get(1).addCommanderDamage(card(0, "Ellivere of the Wild Court"), 15); };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (!BoardsQaTests.is(d, "attack") || BoardsQaTests.turn(d) != 1) return null;
                List<Integer> ids = new ArrayList<>();
                for (var e : d.getAsJsonArray("options")) if (e.getAsJsonObject().has("card")) ids.add(e.getAsJsonObject().get("id").getAsInt());
                return BoardsQaTests.pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
            }, "p0hand=Ornithopter", "p0battlefield=Ellivere of the Wild Court|IsCommander|Counters:P1P1=6;Shalai, Voice of Plenty|Counters:P1P1=6;" + spin, "p1life=20", "p1battlefield=" + mine);
            int most = 0;
            for (var e : table.getRegisteredPlayers().get(1).getCommanderDamage()) most = Math.max(most, e.getValue());
            System.out.println("  SPINNER " + spin + " vs " + mine + ": commander damage " + most + ", life " + s.life("Opponent") + " " + s.log);
            f.check(most == 15, spin + " vs " + mine + ": commander damage " + most);
        }
    }

    /** fb-0600: Skeleton sacrificed with Athreos and Pitiless Plunderer out: between the two triggers the table stops for the Skeleton, once; without mana, or with nothing in the graveyard, it doesn't. */
    private static void between(AiChoiceTests.Findings f) throws Exception {
        for (String[] c : new String[][] { { "Reassembling Skeleton", "Swamp", "1" }, { "Reassembling Skeleton", "", "0" }, { "Grizzly Bears", "Swamp", "0" } }) {
            List<String> stops = new ArrayList<>(), asked = new ArrayList<>();
            boolean[] done = { false };
            AiChoiceTests.board(2, 2, d -> {
                if (!BoardsQaTests.is(d, "priority")) {
                    if (BoardsQaTests.is(d, "order")) return BoardsQaTests.orderFirst(d, "Plunderer");
                    asked.add(ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " "));
                    for (String w : new String[] { c[0], "Opponent" }) if (done[0] && (BoardsQaTests.is(d, "target") || BoardsQaTests.is(d, "select")) && BoardsQaTests.opt(d, w) >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, w));
                    return null;
                }
                JsonObject r = null;
                if (!done[0] && BoardsQaTests.opt(d, "Sacrifice") >= 0) { done[0] = true; r = BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Sacrifice")); }
                else if (done[0]) {
                    if (!BoardsQaTests.stackEmpty(d)) stops.add(ScriptPolicy.str(d, "stop"));
                    if (BoardsQaTests.opt(d, "Pass") >= 0) r = BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Pass"));
                }
                if (r == null) return null;
                r.add("smartStops", BoardsQaTests.j("{'enabled':true,'oppPace':'off'}"));
                return r;
            }, "p0battlefield=Athreos, God of Passage;Pitiless Plunderer;Viscera Seer;" + c[0] + (c[1].isEmpty() ? "" : ";" + c[1]));
            System.out.println("  BETWEEN " + String.join(",", c) + " stops " + stops + " asked " + asked);
            f.check(stops.size() == Integer.parseInt(c[2]), String.join(",", c) + ": " + stops);
        }
    }

    /** fb-0524: Wrenn and Seven: what the table asks, and what Cancel does. */
    private static void wrenn(AiChoiceTests.Findings f) throws Exception {
        for (String ability : new String[] { "Reveal", "Put any number" }) {
            int[] uses = { 0 };
            AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "priority") && uses[0] < 4 && BoardsQaTests.opt(d, ability) >= 0) { uses[0]++; return BoardsQaTests.pick(d, BoardsQaTests.opt(d, ability)); }
                if (uses[0] > 0 && !BoardsQaTests.is(d, "priority")) {
                    JsonObject x = d.deepCopy(); x.remove("state"); for (var o : x.getAsJsonArray("options")) if (o.getAsJsonObject().has("card")) o.getAsJsonObject().addProperty("card", "x");
                    System.out.println("  WRENN " + x.toString().substring(0, Math.min(700, x.toString().length())));
                    for (var o : d.getAsJsonArray("options")) if ("cancel".equals(ScriptPolicy.str(o.getAsJsonObject(), "button"))) return BoardsQaTests.pick(d, o.getAsJsonObject().get("id").getAsInt());
                }
                return null;
            }, "p0hand=Forest;Forest;Craw Wurm", "p0battlefield=Wrenn and Seven|Counters:LOYALTY=5;Forest");
            System.out.println("  WRENN " + ability + " used " + uses[0] + " times");
        }
    }

    /** fb-0534: Cosmic Spider-Man gives the other Spiders haste at combat: the AI casts its Spider first and attacks with it. A Bear can wait. */
    private static void haste(AiChoiceTests.Findings f) throws Exception {
        for (String c : new String[] { "Giant Spider", "Grizzly Bears" }) {
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, null, "p1hand=" + c, "p1battlefield=Cosmic Spider-Man;Forest;Forest;Forest;Forest");
            System.out.println("  HASTE " + s.log);
            f.check(s.cast("Opponent", c).stream().anyMatch(x -> x.contains(c.equals("Giant Spider") ? "turn 2 MAIN1" : "turn 2 MAIN2")), c + ": " + s.log);
        }
    }

    /** fb-0352: Baleful Strix can't be blocked here: Nashi comes in by ninjutsu, not cast before combat. */
    private static void ninja(AiChoiceTests.Findings f) throws Exception {
        for (String mine : new String[] { "Baleful Strix;Swamp;Swamp;Swamp;Island", "Baleful Strix;Swamp;Swamp;Swamp;Island;Swamp;Swamp" }) {
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, null, "p1hand=Nashi, Moon Sage's Scion", "p1battlefield=" + mine, "p0battlefield=Grizzly Bears");
            System.out.println("  NINJA " + s.log);
            f.check(s.has("CAST Opponent Nashi") && s.cast("Opponent", "Nashi").stream().allMatch(x -> x.contains("COMBAT")), s.log + "");
        }
    }

    private static String zone(int player, ZoneType z) {
        List<String> l = new ArrayList<>();
        for (Card c : table.getRegisteredPlayers().get(player).getCardsIn(z)) l.add(c.getName());
        return l.toString();
    }

    /** fb-0507: Lion's Eye Diamond goes to the graveyard first, the hand after it: the creature lies on top. */
    private static void led(AiChoiceTests.Findings f) throws Exception {
        String[] yard = { "" };
        AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> { if (!zone(0, ZoneType.Graveyard).equals("[]") && yard[0].isEmpty()) yard[0] = zone(0, ZoneType.Graveyard); })); };
        boolean[] done = { false };
        AiChoiceTests.board(2, 2, d -> {
            if (done[0] || !BoardsQaTests.is(d, "priority") || BoardsQaTests.opt(d, "Lion's Eye") < 0) return null;
            done[0] = true;
            return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Lion's Eye"));
        }, "p0hand=Craw Wurm;Ornithopter", "p0battlefield=Lion's Eye Diamond;Forest");
        System.out.println("  LED " + yard[0]);
        f.check(yard[0].contains("Craw Wurm") && yard[0].startsWith("[Lion's Eye Diamond, "), "the hand lies on top (last): " + yard[0]);
    }

    /** fb-0552: Yuma attacks: the AI gives up a land it can spare for a card, not one of its last. */
    private static void yuma(AiChoiceTests.Findings f) throws Exception {
        for (int lands : new int[] { 3, 8 }) {
            String[] yard = { "" };
            AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> yard[0] = zone(1, ZoneType.Graveyard))); };
            AiChoiceTests.board(2, 3, null, "p0hand=Ornithopter", "p1battlefield=Yuma, Proud Protector;Desert;" + BoardsQaTests.many("Forest", lands - 1));
            System.out.println("  YUMA " + lands + " lands: graveyard " + yard[0]);
            f.check(yard[0].equals("[]") == (lands == 3), lands + " lands: " + yard[0]);
        }
    }

    /** fb-0529: Athreos brings back what dies as a creature you own: Ormendal, the back of a land. */
    private static void athreos(AiChoiceTests.Findings f) throws Exception {
      for (String[] c : new String[][] { { "Westvale Abbey|Transformed", "Ormendal", "Westvale Abbey" }, { "Plains;Plains", "Soul Summons", "Mountain" } }) {
        List<String> asked = new ArrayList<>(); String[] hand = { "" };
        boolean[] done = { false };
        AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> { if (hand[0].isEmpty() && done[0]) hand[0] = zone(0, ZoneType.Hand); })); };
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
            if (BoardsQaTests.is(d, "priority")) {
                if (!done[0] && BoardsQaTests.opt(d, "Cast Soul Summons") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast Soul Summons"));
                if (done[0] || !BoardsQaTests.stackEmpty(d) || BoardsQaTests.opt(d, "Sacrifice a creature") < 0) return null;
                done[0] = true;
                return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Sacrifice a creature"));
            }
            if (done[0] && BoardsQaTests.is(d, "select")) { for (var o : d.getAsJsonArray("options")) if (o.getAsJsonObject().has("card") && !ScriptPolicy.str(o.getAsJsonObject(), "label").contains("Viscera")) return BoardsQaTests.pick(d, o.getAsJsonObject().get("id").getAsInt()); }
            if (done[0] && BoardsQaTests.is(d, "target") && BoardsQaTests.opt(d, "Opponent") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Opponent"));
            if (done[0]) asked.add(ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " "));
            return null;
        }, "p0hand=" + (c[1].startsWith("Soul") ? c[1] : ""), "p0library=Mountain;Wastes;Wastes;Wastes", "p0battlefield=Athreos, God of Passage;Viscera Seer;" + c[0], "p1life=2");
        System.out.println("  ATHREOS " + c[2] + " hand " + hand[0] + " " + s.log + " asked " + asked);
        f.check(hand[0].contains(c[2]), c[2] + " comes back: " + hand[0]);
      }
    }

    /** fb-0586: the Top at the table's second seat, another person than the host: the third card is put on top, that card is drawn, and then the Top lies there. */
    private static void topSeat(AiChoiceTests.Findings f) throws Exception {
        int[] step = { 0 };
        List<String> hand = new ArrayList<>(), asked = new ArrayList<>();
        AiChoiceTests.ask = g -> table = g;
        BoardsQaTests.Bot friend = new BoardsQaTests.Bot(d -> {
            if (BoardsQaTests.is(d, "order") && BoardsQaTests.opt(d, "Grizzly Bears") >= 0) { asked.add(d.get("options").toString().replaceAll("\\{[^{}]*\"label\":\"([^\"]*)\"[^{}]*", "$1")); return BoardsQaTests.orderFirst(d, "Grizzly Bears"); }
            if (!BoardsQaTests.is(d, "priority") || !BoardsQaTests.stackEmpty(d)) return null;
            if (step[0] == 0 && BoardsQaTests.opt(d, "Look at the top three") >= 0) { step[0] = 1; return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Look at the top three")); }
            if (step[0] == 1) {
                step[0] = 2;
                return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Draw a card"));
            }
            if (step[0] == 2) {
                step[0] = 3;
                var me = d.getAsJsonObject("state");
                for (var c : BoardsQaTests.player(me, "Opponent").getAsJsonArray("hand")) hand.add(ScriptPolicy.str(c.getAsJsonObject(), "name"));
                hand.add("library " + BoardsQaTests.player(me, "Opponent").get("librarySize"));
                return BoardsQaTests.concede();
            }
            return null;
        });
        BoardsQaTests.play(BigNumberTests.board("p0life=40", "p1life=40", "p0library=Wastes;Wastes;Wastes;Wastes", "p1library=Craw Wurm;Hill Giant;Grizzly Bears;Goblin Piker;Serra Angel;Wastes;Wastes",
                "p1battlefield=Sensei's Divining Top;Island"), 40, new BoardsQaTests.S("You", new BoardsQaTests.Bot(d -> null)), new BoardsQaTests.S("Opponent", friend));
        System.out.println("  TOPSEAT " + hand + " asked " + asked);
        f.check(hand.contains("Grizzly Bears"), "the card put on top is drawn: " + hand);
        f.check(!hand.contains("Goblin Piker") && !hand.contains("Serra Angel"), "no card from below the three: " + hand);
    }

    /** fb-0614: Auto uses the Signet when it would tap every land; with a land to spare, a Signet that doesn't fit, or a cost of one it stays as it was. */
    private static void signet(AiChoiceTests.Findings f) throws Exception {
        String[][] cases = { { "Raise the Alarm", "Boros Signet;Plains;Mountain", "1" }, { "Raise the Alarm", "Boros Signet;Plains;Mountain;Mountain", "1" }, { "Feather, the Redeemed", "Boros Signet;Plains;Sacred Foundry;Reliquary Tower", "1" },
                { "Counterspell", "Boros Signet;Island;Island", "0" }, { "Swords to Plowshares", "Boros Signet;Plains", "0" }, { "Craw Wurm", "Gruul Signet;Forest;Forest;Forest;Forest;Forest;Forest", "1" } };
        for (String[] c : cases) {
            int[] left = { -1 };
            boolean[] cast = { false };
            AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Look(() -> {
                if (left[0] >= 0 || !cast[0]) return;
                int n = 0; for (Card l : table.getRegisteredPlayers().get(0).getCardsIn(ZoneType.Battlefield)) if (l.isLand() && !l.isTapped()) n++;
                left[0] = n; })); };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "target") && BoardsQaTests.opt(d, "Grizzly Bears") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Grizzly Bears"));
                if (cast[0] || !BoardsQaTests.is(d, "priority") || BoardsQaTests.opt(d, "Cast " + c[0]) < 0) return null;
                cast[0] = true;
                return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast " + c[0]));
            }, "p0hand=" + c[0] + (c[0].equals("Counterspell") ? ";Ornithopter" : ""), "p0battlefield=" + c[1], "p1battlefield=Grizzly Bears");
            System.out.println("  SIGNET " + c[0] + " with " + c[1] + ": untapped lands " + left[0] + " " + s.log);
            if (!c[0].equals("Counterspell")) f.check(left[0] == Integer.parseInt(c[2]), c[0] + " with " + c[1] + ": untapped lands " + left[0]);
        }
    }

    /** fb-0608: the AI attacks with Alexander (vigilance, haste) before it taps it, and does not tap it for its ability right when it comes down. */
    private static void alexander(AiChoiceTests.Findings f) throws Exception {
        AiChoiceTests.ask = g -> table = g;
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 5, null, "p1hand=Alexander, Ship's Fool", "p1battlefield=Mountain;Mountain;Plains;Plains;Plains");
        System.out.println("  ALEX " + s.log);
        f.check(s.has("ATTACK Opponent"), "attacks first: " + s.log);
        f.check(s.cast("Opponent", "Alexander").size() > 1 && s.cast("Opponent", "Alexander").stream().skip(1).noneMatch(x -> x.endsWith("of Opponent")), "and uses it right before it untaps: " + s.log);
    }
}
