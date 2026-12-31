package mtgar.bridge;

import com.google.gson.JsonObject;
import forge.game.Game;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.zone.ZoneType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Reports of Dec 29, 2026, late: each board as the player described it. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class BugLate1229Tests {
    static final String[] TESTS = { "n29Hold", "n29HoldEndTurn", "n29HoldApply", "n29HoldRivals", "n29Scry", "n29Sources", "n29Storm", "n29Scourge", "n29Captain", "n29Kibo", "n29Dust", "n29Aetherize", "n29Gauntlet" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "n29Hold" -> hold(f);
            case "n29HoldEndTurn" -> holdEndTurn(f);
            case "n29HoldApply" -> holdApply(f);
            case "n29HoldRivals" -> holdRivals(f);
            case "n29Scry" -> scry(f);
            case "n29Sources" -> sources(f);
            case "n29Storm" -> storm(f);
            case "n29Scourge" -> scourge(f);
            case "n29Captain" -> captain(f);
            case "n29Kibo" -> kibo(f);
            case "n29Dust" -> dust(f);
            case "n29Aetherize" -> aetherize(f);
            case "n29Gauntlet" -> gauntlet(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    private static final String STOPS = "'enabled':true,'oppPace':'off'";
    private static JsonObject with(JsonObject reply, String more) { reply.add("smartStops", BoardsQaTests.j("{" + STOPS + more + "}")); return reply; }
    private static JsonObject pass(JsonObject d) { return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Pass")), ""); }
    private static String at(JsonObject d) { return "T" + BoardsQaTests.turn(d) + " " + BoardsQaTests.phase(d) + " " + ScriptPolicy.str(d, "stop"); }
    private static boolean priority(JsonObject d) { return BoardsQaTests.is(d, "priority"); }
    private static boolean target(JsonObject d) { return BoardsQaTests.is(d, "target"); }
    private static JsonObject all(JsonObject d, String who) {
        List<Integer> ids = new ArrayList<>();
        for (var e : d.getAsJsonArray("options")) if (!e.getAsJsonObject().has("button") && ScriptPolicy.str(e.getAsJsonObject(), "label").contains(who)) ids.add(e.getAsJsonObject().get("id").getAsInt());
        return BoardsQaTests.pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
    }

    /** You against somebody who plays by a brain; both seats are people for the game. */
    private static void duel(int turns, Function<JsonObject, JsonObject> you, Function<JsonObject, JsonObject> other, String... lines) throws Exception {
        List<String> b = new ArrayList<>(List.of("turn=1", "activeplayer=p0", "activephase=MAIN1", "removesummoningsickness=true", "p0life=30", "p1life=30", "p0hand=", "p1hand=",
                "p0library=" + BoardsQaTests.many("Wastes", 12), "p1library=" + BoardsQaTests.many("Wastes", 12)));
        for (String l : lines) { String k = l.substring(0, l.indexOf('=') + 1); b.removeIf(x -> x.startsWith(k)); b.add(l); }
        System.out.println("  -- " + String.join(" | ", lines));
        BoardsQaTests.play(b, 60, new BoardsQaTests.S("You", new BoardsQaTests.Bot(d -> BoardsQaTests.turn(d) > turns ? BoardsQaTests.concede() : you.apply(d))), new BoardsQaTests.S("Opponent", new BoardsQaTests.Bot(other)));
    }

    /** fb-0619, fb-0549: Hold while there is nothing to do at the next moment: it waits for the first one of this turn with something to do. */
    private static void hold(AiChoiceTests.Findings f) throws Exception {
        for (String library : new String[] { "Lightning Bolt" }) {
            List<String> stops = new ArrayList<>();
            boolean[] cast = { false };
            duel(3, d -> {
                if (!priority(d)) return null;
                if (cast[0]) { stops.add(at(d)); return pass(d); }
                if (BoardsQaTests.opt(d, "Cast Divination") < 0) return pass(d);
                cast[0] = true;
                return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast Divination")), ",'hold':true");
            }, d -> null, "p0hand=Divination", "p0battlefield=Island;Island;Island", "p0library=" + BoardsQaTests.many(library, 12));
            System.out.println("  HOLD " + library + " " + stops);
            boolean bolts = library.equals("Lightning Bolt");
            f.check(cast[0] && bolts == stops.stream().anyMatch(s -> s.startsWith("T1") && s.contains(SmartStops.HOLDING)), "Divination held, then " + library + " in hand: " + stops);
            f.check(stops.stream().noneMatch(s -> !s.startsWith("T1") && s.contains(SmartStops.HOLDING)), "never in a later turn: " + stops);
        }
    }

    /** fb-0619: End turn pressed, then Hold at the next question (a block): the stop comes. */
    private static void holdEndTurn(AiChoiceTests.Findings f) throws Exception {
        for (boolean press : new boolean[] { true, false }) {
            List<String> stops = new ArrayList<>();
            boolean[] ended = { false }, held = { false };
            duel(2, d -> {
                if (BoardsQaTests.is(d, "block")) { held[0] = true; JsonObject r = BoardsQaTests.pick(d); return press ? with(r, ",'hold':true") : r; }
                if (!priority(d)) return null;
                if (held[0]) stops.add(at(d));
                if (!ended[0]) { ended[0] = true; return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Pass")), ",'endTurn':true"); }
                return pass(d);
            }, d -> BoardsQaTests.is(d, "attack") ? all(d, "Memnite") : null, "p0hand=Lightning Bolt", "p0battlefield=Grizzly Bears", "p1battlefield=Memnite");
            System.out.println("  HOLDEND " + press + " " + stops);
            f.check(held[0] && press == stops.stream().anyMatch(s -> s.contains(SmartStops.HOLDING)), "Hold " + press + ": " + stops);
        }
    }

    /** What the table sends while nothing is asked: {"smartStops":{...,"hold":true}} without an answer, and off again. */
    private static void holdApply(AiChoiceTests.Findings f) {
        SmartStops s = new SmartStops();
        s.apply(BoardsQaTests.j("{" + STOPS + ",'hold':true}"), null);
        f.check(s.holding(), "armed by a settings message");
        s.apply(BoardsQaTests.j("{" + STOPS + "}"), null);
        f.check(s.holding(), "another setting leaves it armed");
        s.apply(BoardsQaTests.j("{" + STOPS + ",'hold':false}"), null);
        f.check(!s.holding(), "switched off again");
    }

    /** fb-0619, three rivals: Hold sent in the first one's turn, with nothing asked. With a chance to act left there it stops; in the last step it ends with that turn. */
    private static void holdRivals(AiChoiceTests.Findings f) throws Exception {
        for (boolean ending : new boolean[] { false, true }) for (forge.game.phase.PhaseType step : new forge.game.phase.PhaseType[] { forge.game.phase.PhaseType.UPKEEP, forge.game.phase.PhaseType.CLEANUP }) {
            List<String> stops = new ArrayList<>();
            boolean[] sent = { false };
            BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> {
                if (BoardsQaTests.turn(d) > 4) return BoardsQaTests.concede();
                if (!priority(d)) return null;
                stops.add(at(d));
                return ending && stops.size() == 1 ? with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Pass")), ",'endTurn':true") : pass(d);   // fb-0619: also while End turn runs
            });
            List<String> b = new ArrayList<>(List.of("turn=1", "activeplayer=p0", "activephase=MAIN1", "p0hand=Lightning Bolt", "p0battlefield=Mountain"));
            for (int i = 0; i < 4; i++) { b.add("p" + i + "life=30"); b.add("p" + i + "library=" + BoardsQaTests.many("Wastes", 12)); if (i > 0) b.add("p" + i + "hand="); }
            AiChoiceTests.ask = null;
            Thread press = new Thread(() -> {   // the page's message comes from another thread too: subscribe once the game is there
                Decider d = null;
                for (int i = 0; i < 6000 && (d == null || d.game() == null); i++) { try { Thread.sleep(5); } catch (InterruptedException e) { return; } d = you.server == null ? null : Decider.forChannel(you.server); }
                if (d == null || d.game() == null) return;
                Decider mine = d;
                Game g = d.game();
                g.subscribeToEvents(new Object() {
                    @com.google.common.eventbus.Subscribe
                    public void on(forge.game.event.GameEventTurnPhase e) {
                        if (sent[0] || g.getPhaseHandler().getTurn() != 2 || g.getPhaseHandler().getPhase() != step) return;
                        sent[0] = true;
                        mine.stops.applyWaiting(BoardsQaTests.j("{" + STOPS + ",'hold':true}"), g);
                    }
                });
            });
            press.setDaemon(true);
            press.start();
            BoardsQaTests.play(b, 60, new BoardsQaTests.S("You", you), new BoardsQaTests.S("Rival1", new BoardsQaTests.Bot(d -> null)), new BoardsQaTests.S("Rival2", new BoardsQaTests.Bot(d -> null)), new BoardsQaTests.S("Rival3", new BoardsQaTests.Bot(d -> null)));
            System.out.println("  RIVALS " + (ending ? "End turn " : "") + step + " sent " + sent[0] + " " + stops);
            boolean early = step == forge.game.phase.PhaseType.UPKEEP;
            f.check(sent[0] && early == stops.stream().anyMatch(s -> s.startsWith("T2") && s.contains(SmartStops.HOLDING)), step + ": stops in that rival's turn " + early + ": " + stops);
            f.check(stops.stream().noneMatch(s -> !s.startsWith("T2") && s.contains(SmartStops.HOLDING)), step + ": never in the next rival's turn: " + stops);
        }
    }

    /** fb-0623: Sylvan Anthem and many green tokens at once. Kept: asked three times. Put on the bottom: another card, asked each time. */
    private static void scry(AiChoiceTests.Findings f) throws Exception {
        for (String how : new String[] { "keep", "bottom", "third" }) {
            int[] asked = { 0 };
            boolean[] cast = { false };
            StringBuilder names = new StringBuilder();
            duel(1, d -> {
                if (BoardsQaTests.is(d, "libraryBottom")) {
                    asked[0]++;
                    names.append(ScriptPolicy.str(d.getAsJsonArray("options").get(0).getAsJsonObject(), "label")).append(' ');
                    boolean away = how.equals("bottom") || how.equals("third") && asked[0] == 3;
                    return away ? BoardsQaTests.pick(d, d.getAsJsonArray("options").get(0).getAsJsonObject().get("id").getAsInt()) : BoardsQaTests.pick(d);
                }
                if (!priority(d)) return null;
                if (cast[0] || BoardsQaTests.opt(d, "Cast Avenger") < 0) return pass(d);
                cast[0] = true;
                return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast Avenger")), "");
            }, d -> null, "p0hand=Avenger of Zendikar", "p0battlefield=Sylvan Anthem;" + BoardsQaTests.many("Forest", 8), "p0library=" + BoardsQaTests.many("Wastes", 20));
            System.out.println("  SCRY " + how + " asked " + asked[0]);
            // nine in all, for the Avenger and eight Plants: kept three times in a row, then no more questions
            int want = how.equals("bottom") ? 9 : how.equals("third") ? 6 : 3;
            f.check(asked[0] == want, how + ": asked " + asked[0] + " times " + names);
        }
    }

    /** fb-0630: the quicker order gives the same list, and is quicker. */
    private static void sources(AiChoiceTests.Findings f) throws Exception {
        String hand = "Lightning Bolt;Counterspell;Craw Wurm;Banefire;Niveous Wisps;Deadly Dispute;Chord of Calling;Beseech the Queen;Emrakul, the Aeons Torn;Dismember;Village Rites;Wrath of God;Fierce Guardianship;Treasure Cruise;Metallic Rebuke";
        String more = ";Prodigal Sorcerer;Walking Ballista;Rogue's Passage;Mirror Entity;Kenrith, the Returned King;Boros Signet;Grizzly Bears";
        String[][] boards = { { "90 Treasures", BoardsQaTests.many("T:c_a_treasure_sac", 90) + ";Island" }, { "90 lands", BoardsQaTests.many("Island", 45) + ";" + BoardsQaTests.many("Mountain", 45) },
                { "30 of each kind", BoardsQaTests.many("T:c_a_treasure_sac", 10) + ";" + BoardsQaTests.many("Swamp", 10) + ";Ancient Ziggurat;Jegantha, the Wellspring;Command Tower;Darkwater Catacombs;Llanowar Elves;Sol Ring;Forest;Plains;Eldrazi Temple;Springleaf Drum" },
                { "30 Mountains", BoardsQaTests.many("Mountain", 30) }, { "30 Mountains under Mana Flare", BoardsQaTests.many("Mountain", 30) + ";Mana Flare" } };
        int was = BridgeController.MANY_SOURCES;
        try {
            for (String[] b : boards) {
                List<String> forge = new ArrayList<>(), ours = new ArrayList<>();
                long[] ms = new long[2];
                AiChoiceTests.ask = g -> {
                    BridgeController c = (BridgeController) g.getRegisteredPlayers().get(0).getController();
                    for (int round = 0; round < 6; round++) for (int way = 0; way < 2; way++) {
                        BridgeController.MANY_SOURCES = way == 0 ? 10000 : 25;
                        long t = System.nanoTime();
                        List<BridgeController.Playable> l = c.playableAbilities();
                        if (round > 1) ms[way] += System.nanoTime() - t;
                        if (round == 5) for (BridgeController.Playable p : l) (way == 0 ? forge : ours).add(p.sa().getHostCard().getName() + "/" + p.sa().getApi() + "/" + p.affordable() + "/" + p.surelyNot());
                    }
                };
                AiChoiceTests.board(2, 1, d -> null, "p0hand=" + hand, "p0battlefield=" + b[1] + more, "p1battlefield=Grizzly Bears;Hill Giant");
                System.out.println("  SOURCES " + b[0] + ": " + forge.size() + " options, Forge first " + ms[0] / 4_000_000 + " ms, ours first " + ms[1] / 4_000_000 + " ms");
                List<String> only = new ArrayList<>(forge), extra = new ArrayList<>(ours);
                for (String s : ours) only.remove(s);
                for (String s : forge) extra.remove(s);
                f.check(!forge.isEmpty() && only.isEmpty() && extra.isEmpty(), b[0] + ": the same list; only Forge " + only + ", only ours " + extra);
                f.check(!b[0].startsWith("90") || ms[1] < ms[0], b[0] + ": quicker");
            }
        } finally {
            BridgeController.MANY_SOURCES = was;
        }
    }

    /** fb-0596: Prismari gives storm: the copies resolve. */
    private static void storm(AiChoiceTests.Findings f) throws Exception {
        String[][] cases = { { "Lava Spike", "Lightning Bolt", "Shock", "12", "3 + 6 + 6" }, { "Opt", "Lightning Bolt", "", "6", "two Bolts" } };
        for (String[] c : cases) {
            int[] life = { 0 }, step = { 0 };
            List<String> asked = new ArrayList<>();
            duel(2, d -> {
                for (var p : d.getAsJsonObject("state").getAsJsonArray("players")) if ("Opponent".equals(ScriptPolicy.str(p.getAsJsonObject(), "name"))) life[0] = p.getAsJsonObject().get("life").getAsInt();
                if (target(d) && BoardsQaTests.opt(d, "Opponent") >= 0) return BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Opponent"));
                if (!priority(d)) { asked.add(ScriptPolicy.str(d, "kind") + ":" + ScriptPolicy.str(d, "prompt").replace("\n", " ")); return null; }
                if (!BoardsQaTests.stackEmpty(d)) { asked.add(at(d)); return pass(d); }
                if (step[0] < 3 && !c[step[0]].isEmpty() && BoardsQaTests.opt(d, "Cast " + c[step[0]]) >= 0) return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast " + c[step[0]++])), "");
                return pass(d);
            }, d -> null, "p0hand=" + c[0] + ";" + c[1] + (c[2].isEmpty() ? "" : ";" + c[2]), "p0battlefield=Prismari, the Inspiration;Mountain;Mountain;Mountain;Island;Island");
            System.out.println("  STORM " + c[0] + " " + c[1] + " " + c[2] + ": life " + life[0] + " asked " + asked);
            int want = c[2].isEmpty() ? 24 : 30 - 3 - 6 - 6;
            f.check(life[0] == want, c[0] + ", " + c[1] + ", " + c[2] + ": every copy resolves, life " + life[0] + " (want " + want + ")");
        }
    }

    /** fb-0616: Scourge of the Throne against the player with the most life, tied, and when you have more than they do. */
    private static void scourge(AiChoiceTests.Findings f) throws Exception {
        for (int[] c : new int[][] { { 20, 30, 1 }, { 30, 30, 1 }, { 40, 30, 0 } }) {
            int[] attacks = { 0 };
            String[] size = { "" };
            duel(1, d -> {
                String s = d.getAsJsonObject("state").toString();
                if (BoardsQaTests.is(d, "attack")) { attacks[0]++; return all(d, "Scourge of the Throne"); }
                for (var p : d.getAsJsonObject("state").getAsJsonArray("players")) for (var x : p.getAsJsonObject().getAsJsonArray("battlefield")) if ("Scourge of the Throne".equals(ScriptPolicy.str(x.getAsJsonObject(), "name"))) size[0] = String.valueOf(x.getAsJsonObject().get("counters"));
                return priority(d) ? pass(d) : null;
            }, d -> null, "p0life=" + c[0], "p1life=" + c[1], "p0battlefield=Scourge of the Throne;Mountain", "p0hand=Lightning Bolt");
            System.out.println("  SCOURGE " + c[0] + " against " + c[1] + ": attack questions " + attacks[0] + " counters " + size[0]);
            f.check(attacks[0] == 1 + c[2], "you " + c[0] + ", they " + c[1] + ": " + attacks[0] + " attacks");
        }
    }

    /** fb-0593: Captain America untaps what is tapped the first time in your turn: for mana, by attacking; not himself with vigilance. */
    private static void captain(AiChoiceTests.Findings f) throws Exception {
        for (String how : new String[] { "mana", "attack" }) {
            int[] seen = { 0 };
            Game[] table = { null };
            boolean[] did = { false };
            List<String> after = new ArrayList<>();
            AiChoiceTests.ask = g -> table[0] = g;
            AiChoiceTests.board(2, 2, d -> {
                if (did[0]) for (Card c : table[0].getRegisteredPlayers().get(0).getCardsIn(ZoneType.Battlefield)) if (c.getName().endsWith("Elves")) after.add(at(d) + (c.isTapped() ? " tapped" : " untapped"));
                if (how.equals("attack") && BoardsQaTests.is(d, "attack") && !did[0]) { did[0] = true; return all(d, "Llanowar Elves"); }
                if (how.equals("mana") && !did[0] && priority(d) && BoardsQaTests.opt(d, "Tap for mana: Llanowar Elves") >= 0) { did[0] = true; return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Tap for mana: Llanowar Elves")), ",'hold':true"); }
                return priority(d) ? pass(d) : null;
            }, "p0hand=Lightning Bolt;Shock", "p0battlefield=Captain America, Living Legend;Llanowar Elves;Mountain");
            System.out.println("  CAPTAIN " + how + " " + after);
            f.check(did[0] && after.stream().anyMatch(s -> s.endsWith(" untapped")), how + ": the Elves are untapped again: " + after);
        }
    }

    /** fb-0384: Kibo makes Bananas for everybody, with their own name and picture. */
    private static void kibo(AiChoiceTests.Findings f) throws Exception {
        List<String> tokens = new ArrayList<>(), seen = new ArrayList<>();
        boolean[] did = { false };
        duel(5, d -> {
            if (did[0]) for (var p : d.getAsJsonObject("state").getAsJsonArray("players")) for (var x : p.getAsJsonObject().getAsJsonArray("battlefield")) {
                JsonObject c = x.getAsJsonObject().deepCopy();
                if (!ScriptPolicy.str(c, "name").matches("Kibo.*|Forest") && tokens.size() < 3) tokens.add(c.toString().substring(0, Math.min(500, c.toString().length())));
            }
            if (priority(d) && seen.size() < 4) for (var o : d.getAsJsonArray("options")) seen.add(ScriptPolicy.str(o.getAsJsonObject(), "label"));
            if (priority(d) && !did[0] && BoardsQaTests.opt(d, "Activate Kibo") >= 0) { did[0] = true; return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Activate Kibo")), ""); }
            return priority(d) ? pass(d) : null;
        }, d -> null, "p0battlefield=Kibo, Uktabi Prince;Forest", "p0hand=Craw Wurm");
        if (tokens.isEmpty()) tokens.addAll(seen);
        System.out.println("  KIBO " + tokens);
        f.check(did[0] && !tokens.isEmpty() && tokens.stream().allMatch(s -> s.contains("Banana") && !s.contains("Food")), "Bananas: " + tokens);
    }

    /** fb-0383: All Is Dust leaves what has no colour. */
    private static void dust(AiChoiceTests.Findings f) throws Exception {
        List<String> left = new ArrayList<>();
        Game[] table = { null };
        boolean[] did = { false };
        AiChoiceTests.ask = g -> table[0] = g;
        AiChoiceTests.board(2, 2, d -> {
            if (did[0] && priority(d) && BoardsQaTests.stackEmpty(d) && left.isEmpty()) for (Player p : table[0].getRegisteredPlayers()) for (Card c : p.getCardsIn(ZoneType.Battlefield)) if (!c.isLand()) left.add(c.getName());
            if (priority(d) && !did[0] && BoardsQaTests.opt(d, "Cast All Is Dust") >= 0) { did[0] = true; return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast All Is Dust")), ""); }
            return priority(d) ? pass(d) : null;
        }, "p0hand=All Is Dust;Ornithopter", "p0battlefield=" + BoardsQaTests.many("Wastes", 9) + ";Zhulodok, Void Gorger;Ulamog, the Ceaseless Hunger;Ulamog, the Defiler;Kozilek, the Great Distortion;Llanowar Elves",
                "p1battlefield=Grizzly Bears;Sol Ring;Rhystic Study;Hangarback Walker|Counters:P1P1=1");
        System.out.println("  DUST " + left);
        for (String s : List.of("Zhulodok, Void Gorger", "Ulamog, the Ceaseless Hunger", "Ulamog, the Defiler", "Kozilek, the Great Distortion", "Sol Ring", "Hangarback Walker")) f.check(left.contains(s), s + " stays");
        for (String s : List.of("Llanowar Elves", "Grizzly Bears", "Rhystic Study")) f.check(did[0] && !left.contains(s), s + " is sacrificed");
    }

    /** fb-0580: you are attacked and hold Aetherize; paid by lands, or with Urza's artifacts. */
    private static void aetherize(AiChoiceTests.Findings f) throws Exception {
        for (String[] c : new String[][] { { "four Islands", "Island;Island;Island;Island" }, { "Urza and artifacts", "Urza, Lord High Artificer;Island;Island;Sol Ring|Tapped;Ornithopter;Darksteel Citadel;Ichor Wellspring" },
                { "Urza, no land up", "Urza, Lord High Artificer;Island|Tapped;Ornithopter;Ichor Wellspring;Mind Stone|Tapped;Aether Spellbomb;Everflowing Chalice" } }) {
            List<String> stops = new ArrayList<>();
            boolean[] did = { false };
            duel(2, d -> {
                if (!priority(d)) return null;
                if (BoardsQaTests.turn(d) == 2) stops.add(at(d) + (BoardsQaTests.opt(d, "Cast Aetherize") >= 0 ? " (Aetherize)" : ""));
                if (!did[0] && "COMBAT_DECLARE_ATTACKERS".equals(BoardsQaTests.phase(d)) && BoardsQaTests.opt(d, "Cast Aetherize") >= 0) { did[0] = true; return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Cast Aetherize")), ""); }
                return pass(d);
            }, d -> BoardsQaTests.is(d, "attack") ? all(d, "Craw Wurm") : null, "p0hand=Aetherize", "p0battlefield=" + c[1], "p1battlefield=Craw Wurm;Craw Wurm");
            System.out.println("  AETHERIZE " + c[0] + " " + stops);
            f.check(did[0], c[0] + ": asked when you are attacked: " + stops);
        }
    }

    /** fb-0549: Assassin Gauntlet with Sigarda's Aid in somebody else's turn: a step you tick stops there, and so does Hold. */
    private static void gauntlet(AiChoiceTests.Findings f) throws Exception {
        for (String how : new String[] { ",'theirStops':['UPKEEP']", ",'hold':true", "" }) {
            List<String> stops = new ArrayList<>();
            duel(2, d -> {
                if (!priority(d)) return null;
                if (BoardsQaTests.turn(d) == 2) stops.add(at(d) + (BoardsQaTests.opt(d, "Cast Assassin Gauntlet") >= 0 ? " (Gauntlet)" : ""));
                return with(BoardsQaTests.pick(d, BoardsQaTests.opt(d, "Pass")), how);
            }, d -> null, "p0hand=Assassin Gauntlet", "p0battlefield=Sigarda's Aid;Arna Kennerüd, Skycaptain;Plains;Plains;Island;Island;Swamp;Swamp", "p1battlefield=Craw Wurm;Hill Giant");
            System.out.println("  GAUNTLET " + how + " " + stops);
            if (how.contains("UPKEEP")) f.check(stops.stream().anyMatch(s -> s.contains("UPKEEP") && s.contains("(Gauntlet)")), "ticked upkeep: " + stops);
            if (how.contains("hold")) f.check(stops.stream().anyMatch(s -> s.contains(SmartStops.HOLDING)), "held in their turn: " + stops);
        }
    }
}
