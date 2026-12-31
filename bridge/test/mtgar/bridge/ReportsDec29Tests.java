// Proliferate: reports of the night to Dec 29, 2026.  Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import com.google.gson.JsonObject;
import forge.game.Game;
import java.util.ArrayList;
import java.util.List;

/** Positions from players' reports of Dec 28, 2026, 7 PM to Dec 29, 3 AM. */
final class ReportsDec29Tests {
    private ReportsDec29Tests() {}

    static final String[] TESTS = { "r29Filter", "r29Modes", "r29Aetherize", "r29Top", "r29Propaganda", "r29Clifftop", "r29Captain", "r29Storm", "r29Myojin", "r29Thirster" };

    static void run(String name) throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        switch (name) {
            case "r29Filter" -> filter(f);
            case "r29Modes" -> modes(f);
            case "r29Aetherize" -> aetherize(f);
            case "r29Top" -> top(f);
            case "r29Propaganda" -> propaganda(f);
            case "r29Clifftop" -> clifftop(f);
            case "r29Captain" -> captain(f);
            case "r29Storm" -> storm(f);
            case "r29Myojin" -> myojin(f);
            case "r29Thirster" -> thirster(f);
            default -> throw new IllegalArgumentException(name);
        }
        f.done();
    }

    /** The option of this question to use it: the ability with the given words, or -1. */
    private static JsonObject use(JsonObject d, String words) {
        int id = BoardsQaTests.opt(d, words);
        return id < 0 ? null : BoardsQaTests.pick(d, id);
    }

    /** fb-0572: a filter land and one other land: the other land first, or the filter land first, both pay for the spell. */
    private static void filter(AiChoiceTests.Findings f) throws Exception {
        String[][] cases = { { "Fetid Heath", "Plains", "Shadow Summoning" }, { "Fetid Heath", "Swamp", "Shadow Summoning" }, { "Orzhov Signet", "Plains", "Shadow Summoning" } };
        for (String[] c : cases) for (boolean landFirst : new boolean[] { true, false }) {
            List<String> asked = new ArrayList<>();
            boolean[] cast = { false };
            int[] clicks = { 0 };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "priority")) {
                    if (cast[0] || !BoardsQaTests.stackEmpty(d)) return null;
                    cast[0] = true;
                    return use(d, "Cast " + c[2]);
                }
                String prompt = ScriptPolicy.str(d, "prompt").replace("\n", " ");
                asked.add(ScriptPolicy.str(d, "kind") + ": " + prompt);
                if (BoardsQaTests.is(d, "payMana")) {
                    if (++clicks[0] > 8) return use(d, "Cancel");
                    for (String want : landFirst || clicks[0] > 1 ? new String[] { c[1], c[0] } : new String[] { c[0], c[1] })
                        for (var e : d.getAsJsonArray("options")) {
                            JsonObject o = e.getAsJsonObject();
                            if (ScriptPolicy.str(o, "label").startsWith(want) && !o.has("untap")) return BoardsQaTests.pick(d, o.get("id").getAsInt());
                        }
                    return use(d, "Cancel");
                }
                if (!d.has("options")) return null;
                JsonObject r = use(d, "{W}{B}");   // the filter ability, and one mana of each colour
                return r != null ? r : use(d, "W, B");
            }, "p0hand=" + c[2], "p0battlefield=" + c[0] + ";" + c[1], "p1battlefield=Craw Wurm");
            f.check(s.cast("You", c[2]).size() == 1, c[1] + (landFirst ? " first, then " : " after ") + c[0] + " pays for " + c[2] + ": " + asked);
        }
        keeps(f);
    }

    /** Nothing is given back while something else can pay: Plains and Swamp for Mortify's {1}{W}{B}, the Plains stays tapped. */
    private static void keeps(AiChoiceTests.Findings f) throws Exception {
        List<String> nested = new ArrayList<>();
        boolean[] cast = { false };
        int[] clicks = { 0 };
        AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
            if (BoardsQaTests.is(d, "priority")) {
                if (cast[0] || !BoardsQaTests.stackEmpty(d)) return null;
                cast[0] = true;
                return use(d, "Cast Mortify");
            }
            if (BoardsQaTests.is(d, "target")) return use(d, "Craw Wurm");
            if (BoardsQaTests.is(d, "payMana")) {
                boolean own = ScriptPolicy.str(d, "prompt").contains("{W/B}");
                if (own) for (var e : d.getAsJsonArray("options")) nested.add(ScriptPolicy.str(e.getAsJsonObject(), "label"));
                return ++clicks[0] > 6 ? use(d, "Cancel") : use(d, own ? "Swamp" : clicks[0] == 1 ? "Plains" : "Fetid Heath");
            }
            return d.has("options") ? use(d, "{W}{B}") : null;
        }, "p0hand=Mortify", "p0battlefield=Fetid Heath;Plains;Swamp", "p1battlefield=Craw Wurm");
        f.check(!nested.isEmpty() && nested.stream().anyMatch(x -> x.startsWith("Swamp")) && nested.stream().noneMatch(x -> x.startsWith("Plains")), "the Plains stays tapped while the Swamp can pay: " + nested);
        f.check(s.cast("You", "Mortify").size() == 1, "Mortify is cast: " + s.log);
    }

    /** fb-0578: which creature the modes are about is said, so two of them can be told apart. */
    private static void modes(AiChoiceTests.Findings f) throws Exception {
        List<String> asked = new ArrayList<>(), cards = new ArrayList<>();
        AiChoiceTests.board(3, 2, d -> {
            if (BoardsQaTests.is(d, "priority")) return null;
            asked.add(ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " "));
            if (BoardsQaTests.is(d, "choose") && BoardsQaTests.opt(d, "double strike") >= 0) cards.add(ScriptPolicy.str(d, "prompt") + " | " + (d.has("card") ? ScriptPolicy.str(d.getAsJsonObject("card"), "name") : "-"));
            return attack(d, "Grizzly Bears", "Opponent", "Hill Giant", "Third");
        }, "p0battlefield=Jin Sakai, Ghost of Tsushima;Grizzly Bears;Hill Giant");
        System.out.println("  ASKED " + asked);
        f.check(cards.size() == 2, "two questions, one for each attacker: " + asked);
        f.check(cards.stream().anyMatch(x -> x.contains("(for Grizzly Bears)") && x.endsWith("| Grizzly Bears")) && cards.stream().anyMatch(x -> x.contains("(for Hill Giant)") && x.endsWith("| Hill Giant")), "each names its creature: " + cards);
    }

    /** On turn 1, each named creature attacks the player named after it. */
    private static JsonObject attack(JsonObject d, String... who) {
        if (!BoardsQaTests.is(d, "attack") || BoardsQaTests.turn(d) != 1) return null;
        int[] ids = new int[who.length / 2];
        int n = 0;
        for (var e : d.getAsJsonArray("options")) for (int i = 0; i < who.length; i += 2)
            if (ScriptPolicy.str(e.getAsJsonObject(), "label").contains(who[i]) && who[i + 1].equals(ScriptPolicy.str(e.getAsJsonObject(), "defender"))) ids[n++] = e.getAsJsonObject().get("id").getAsInt();
        return n == ids.length ? BoardsQaTests.pick(d, ids) : null;
    }

    /** fb-0580 (GitHub 56): attacked with Aetherize in hand and the mana for it: the table stops for it. */
    private static void aetherize(AiChoiceTests.Findings f) throws Exception {
        for (String mine : new String[] { "Island;Island;Island;Island", "Urza, Lord High Artificer;Sol Ring;Mind Stone;Arcane Signet;Island", "Urza, Lord High Artificer;Ornithopter;Memnite;Darksteel Relic;Island" }) {
            List<String> stops = new ArrayList<>();
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, d -> {
                boolean priority = BoardsQaTests.is(d, "priority");
                if (priority && BoardsQaTests.turn(d) == 2 && BoardsQaTests.phase(d).contains("DECLARE_ATTACKERS")) {
                    stops.add(ScriptPolicy.str(d, "stop") + (BoardsQaTests.opt(d, "Cast Aetherize") >= 0 ? " +cast" : " -no cast"));
                }
                JsonObject r = priority && BoardsQaTests.opt(d, "Pass") >= 0 ? use(d, "Pass") : null;
                if (r == null) return null;
                r.add("smartStops", BoardsQaTests.j("{'enabled':true,'oppPace':'off'}"));
                return r;
            }, "p0hand=Aetherize", "p0battlefield=" + mine, "p0life=30", "p1battlefield=Colossal Dreadmaw;Colossal Dreadmaw;Colossal Dreadmaw");
            f.check(s.has("ATTACK Opponent"), "the opponent attacks: " + s.log);
            f.check(stops.stream().anyMatch(x -> x.contains("attacks you") && x.contains("+cast")), mine + ": stops when attacked: " + stops);
        }
    }

    /** fb-0586: look at three, then draw: the first of the three comes, and the Top is on top. Drawing before the look is done: the same by the rules, and the look then sees the Top. */
    private static void top(AiChoiceTests.Findings f) throws Exception {
        for (boolean waits : new boolean[] { true, false }) {
            int[] step = { 0 };
            List<String> seen = new ArrayList<>(), hand = new ArrayList<>(), library = new ArrayList<>();
            AiChoiceTests.ask = g -> table = g;
            AiChoiceTests.board(2, 4, d -> {
                if (BoardsQaTests.is(d, "priority")) {
                    if (step[0] == 0) { step[0] = 1; return use(d, "Look at the top three"); }
                    if (step[0] == 1 && (!waits || BoardsQaTests.stackEmpty(d))) { step[0] = 2; return use(d, "Draw a card"); }
                    if (step[0] == 2 && BoardsQaTests.turn(d) == 3) {   // the next draw shows what was on top
                        step[0] = 3;
                        for (var c : table.getRegisteredPlayers().get(0).getCardsIn(forge.game.zone.ZoneType.Hand)) hand.add(c.getName());
                        for (var c : table.getRegisteredPlayers().get(0).getCardsIn(forge.game.zone.ZoneType.Library)) library.add(c.getName());
                    }
                    return null;
                }
                if (BoardsQaTests.is(d, "order")) for (var o : d.getAsJsonArray("options")) seen.add(ScriptPolicy.str(o.getAsJsonObject(), "label").replaceAll(" \\(.*", ""));
                return null;
            }, "p0library=Craw Wurm;Hill Giant;Grizzly Bears;Goblin Piker;Serra Angel;Wastes;Wastes", "p0battlefield=Sensei's Divining Top;Island", "p1battlefield=Craw Wurm");
            System.out.println("  TOP waits=" + waits + " saw " + seen + " hand " + hand + " library " + library);
            f.check(hand.equals(List.of("Craw Wurm", "Sensei's Divining Top")), "the first card is drawn, and the Top is the next one: " + hand);
            f.check(library.equals(List.of("Hill Giant", "Grizzly Bears", "Goblin Piker", "Serra Angel", "Wastes", "Wastes")), "the rest stays as it was: " + library);
            f.check(seen.size() == 3 && seen.contains("Sensei's Divining Top") != waits, "three cards seen, the Top only when it was drawn with first: " + seen);
        }
    }

    /** The answer with Smart stops on, as in the app. */
    private static JsonObject smart(JsonObject r) {
        r.add("smartStops", BoardsQaTests.j("{'enabled':true,'oppPace':'off'}"));
        return r;
    }

    private static int lands(Game g, int player, boolean tapped) {
        int n = 0;
        for (var c : g.getRegisteredPlayers().get(player).getCardsIn(forge.game.zone.ZoneType.Battlefield)) if (c.isLand() && c.isTapped() == tapped) n++;
        return n;
    }

    /** fb-0588: the AI attacks into your Propaganda only with as many creatures as it pays {2} for (it plays one more land first), and the mana is really spent. */
    private static void propaganda(AiChoiceTests.Findings f) throws Exception {
        for (int lands : new int[] { 0, 1, 5, 8 }) {
            int[] seen = { 0, 0 };
            AiChoiceTests.ask = g -> g.subscribeToEvents(new Attacked(g, seen));
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 3, null, "p0hand=Ornithopter", "p0battlefield=Propaganda", "p0life=6",
                    "p1battlefield=Colossal Dreadmaw;Colossal Dreadmaw;Colossal Dreadmaw;Colossal Dreadmaw" + (lands == 0 ? "" : ";" + BoardsQaTests.many("Swamp", lands)));
            System.out.println("  PROPAGANDA lands " + lands + " attackers " + seen[0] + " tapped lands " + seen[1]);
            f.check(seen[0] <= (lands + 1) / 2 && seen[1] == 2 * seen[0], lands + " lands: " + seen[0] + " attackers, " + seen[1] + " lands tapped");
            f.check(lands < 2 || seen[0] > 0, lands + " lands: the AI does attack: " + s.log);
        }
    }

    /** How many creatures the opponent attacks with, and how many of its lands are tapped right then. */
    static final class Attacked {
        private final Game g;
        private final int[] seen;
        Attacked(Game g, int[] seen) { this.g = g; this.seen = seen; }
        @com.google.common.eventbus.Subscribe
        public void on(forge.game.event.GameEvent e) {
            if (!(e instanceof forge.game.event.GameEventAttackersDeclared a) || a.attackersMap().isEmpty() || seen[0] > 0) return;
            seen[0] = a.attackersMap().size();
            seen[1] = lands(g, 1, true);
        }
    }

    /** fb-0589: Clifftop Retreat tapped by hand for red gives red: before a spell, and while one is paid. */
    private static void clifftop(AiChoiceTests.Findings f) throws Exception {
        String[][] cases = { { "", "Clifftop Retreat" }, { "Boros Charm", "Clifftop Retreat;Plains" }, { "Lightning Helix", "Clifftop Retreat;Clifftop Retreat" }, { "Goblin Piker", "Clifftop Retreat;Plains" }, { "Mind Stone", "Clifftop Retreat;Plains" }, { "Ornithopter of Paradise", "Clifftop Retreat;Clifftop Retreat" } };
        colours(f);
        for (String[] c : cases) {
            List<String> asked = new ArrayList<>(), made = new ArrayList<>();
            int[] step = { 0, 0 };
            AiChoiceTests.ask = g -> { table = g; g.subscribeToEvents(new Made(made)); };
            AiChoiceTests.board(2, 2, d -> {
                boolean priority = BoardsQaTests.is(d, "priority");
                if (priority) {
                    if (step[0]++ > 0) return null;
                    return use(d, c[0].isEmpty() ? "Clifftop Retreat" : "Cast " + c[0]);
                }
                asked.add(ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " ") + " " + labels(d));
                if (BoardsQaTests.is(d, "payMana")) {
                    if (++step[1] > 4) return use(d, "Cancel");
                    for (String want : new String[] { "Clifftop Retreat", "Plains" }) for (var e : d.getAsJsonArray("options"))
                        if (ScriptPolicy.str(e.getAsJsonObject(), "label").startsWith(want)) return BoardsQaTests.pick(d, e.getAsJsonObject().get("id").getAsInt());
                    return use(d, "Cancel");
                }
                if (BoardsQaTests.is(d, "target")) return use(d, "Opponent");
                JsonObject r = d.has("options") ? use(d, "red") : null;
                return r != null || !d.has("options") ? r : use(d, "{R}");
            }, "p0hand=" + (c[0].isEmpty() ? "Ornithopter" : c[0]), "p0battlefield=" + c[1]);
            System.out.println("  CLIFFTOP " + c[0] + " asked " + asked + " made " + made);
            boolean picks = c[0].isEmpty() || asked.stream().anyMatch(x -> x.contains("Mana to Produce"));   // only {1}s left to pay: no colour is asked
            f.check(!made.isEmpty() && (!picks || made.get(0).contains("RED")), c[0] + " with " + c[1] + ": red was picked: " + made + " " + asked);
        }
    }

    /** Each colour of a source is what you get when you pick it, and Auto still pays for the spell. */
    private static void colours(AiChoiceTests.Findings f) throws Exception {
        String[][] rows = { { "Lightning Helix", "Clifftop Retreat;Clifftop Retreat", "RED" }, { "Lightning Helix", "Clifftop Retreat;Clifftop Retreat", "WHITE" }, { "Terminate", "Dragonskull Summit;Dragonskull Summit", "RED" },
                { "Terminate", "Dragonskull Summit;Dragonskull Summit", "BLACK" }, { "Growth Spiral", "Simic Signet;Island;Forest;Hinterland Harbor", "GREEN" }, { "Mantis Rider", "Mystic Monastery;Mystic Monastery;Mystic Monastery", "RED" },
                { "Lightning Helix", "Clifftop Retreat;Plains", "Auto" }, { "Lightning Helix", "Clifftop Retreat;Mountain", "Auto" } };
        for (String[] r : rows) {
            List<String> made = new ArrayList<>();
            boolean[] did = { false, false };
            String land = r[1].substring(r[1].lastIndexOf(';') + 1);
            AiChoiceTests.ask = g -> g.subscribeToEvents(new Made(made));
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "priority")) { if (did[0]) return null; did[0] = true; return use(d, "Cast " + r[0]); }
                if (BoardsQaTests.is(d, "target")) return use(d, r[0].equals("Terminate") ? "Craw Wurm" : "Opponent");
                if (BoardsQaTests.is(d, "payMana")) {
                    if (did[1] || r[2].equals("Auto")) return use(d, "Auto");
                    did[1] = true;
                    return use(d, land);
                }
                return d.has("options") && BoardsQaTests.is(d, "choose") ? use(d, r[2]) : null;
            }, "p0hand=" + r[0], "p0battlefield=" + r[1], "p1battlefield=Craw Wurm");
            System.out.println("  COLOURS " + String.join(" | ", r) + " made " + made);
            f.check(r[2].equals("Auto") || !made.isEmpty() && made.get(0).contains(r[2]), r[1] + " for " + r[0] + ", " + r[2] + " picked: " + made);
            f.check(s.cast("You", r[0]).size() == 1, r[1] + " " + r[2] + ": " + r[0] + " is paid and cast");
        }
    }

    /** Notes which mana each source made. */
    static final class Made {
        private final List<String> out;
        Made(List<String> out) { this.out = out; }
        @com.google.common.eventbus.Subscribe
        public void on(forge.game.event.GameEvent e) { if (e instanceof forge.game.event.GameEventManaPool m) out.add("POOL " + m); }
    }

    private static List<String> labels(JsonObject d) {
        List<String> l = new ArrayList<>();
        if (d.has("options")) for (var e : d.getAsJsonArray("options")) l.add(ScriptPolicy.str(e.getAsJsonObject(), "label"));
        return l;
    }

    /** fb-0593: Captain America untaps a creature the first time it is tapped in your turn: tapped for mana, for an ability, by attacking. */
    private static void captain(AiChoiceTests.Findings f) throws Exception {
        for (String how : new String[] { "mana", "attack", "tap" }) {
            boolean[] did = { false };
            Boolean[] tapped = { null };
            AiChoiceTests.ask = g -> table = g;
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "attack")) return how.equals("attack") ? attack(d, "Grizzly Bears", "Opponent") : null;
                if (BoardsQaTests.is(d, "target")) return use(d, "Opponent");
                if (!BoardsQaTests.is(d, "priority")) return null;
                if (!did[0] && !how.equals("attack")) { did[0] = true; return use(d, how.equals("mana") ? "Llanowar Elves" : "Prodigal Sorcerer"); }
                if (BoardsQaTests.stackEmpty(d) && (how.equals("attack") ? BoardsQaTests.phase(d).contains("MAIN2") : did[0]) && tapped[0] == null) {
                    String who = how.equals("attack") ? "Grizzly Bears" : how.equals("mana") ? "Llanowar Elves" : "Prodigal Sorcerer";
                    for (var c : table.getRegisteredPlayers().get(0).getCardsIn(forge.game.zone.ZoneType.Battlefield)) if (c.getName().equals(who)) tapped[0] = c.isTapped();
                }
                return null;
            }, "p0battlefield=Captain America, Living Legend;Llanowar Elves;Prodigal Sorcerer;Grizzly Bears");
            f.check(tapped[0] != null && !tapped[0], how + ": the creature is untapped again: " + tapped[0] + " " + s.log);
        }
    }

    /** fb-0596 (GitHub 58): the storm copies from Prismari, the Inspiration resolve: each does its thing. */
    private static void storm(AiChoiceTests.Findings f) throws Exception {
        for (String spell : new String[] { "Lightning Bolt", "Divination", "Opt", "Grapeshot" }) for (boolean smart : new boolean[] { true, false }) {
            int[] n = { 0 };
            List<String> asked = new ArrayList<>();
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "priority")) {
                    JsonObject r = null;
                    if (BoardsQaTests.stackEmpty(d) && n[0] < 2) { n[0]++; r = use(d, "Cast Ornithopter"); }
                    else if (BoardsQaTests.stackEmpty(d) && n[0] == 2) { n[0]++; r = use(d, "Cast " + spell); }
                    if (r == null) r = use(d, "Pass");
                    return r == null ? null : smart ? smart(r) : r;
                }
                asked.add(ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " ") + " " + labels(d));
                return BoardsQaTests.is(d, "target") ? use(d, "Opponent") : null;
            }, "p0hand=Ornithopter;Ornithopter;" + spell, "p0battlefield=Prismari, the Inspiration;Island;Island;Mountain", "p1life=30");
            int hand = BoardsQaTests.player(s.seen, "You").get("handCount") == null ? -1 : BoardsQaTests.player(s.seen, "You").get("handCount").getAsInt();
            System.out.println("  STORM " + spell + " smart=" + smart + " life " + s.life("Opponent") + " hand " + hand + " asked " + asked);
            if (spell.equals("Lightning Bolt")) f.check(s.life("Opponent") == 21, spell + " smart=" + smart + ": three Bolts, 9 damage: " + s.life("Opponent"));
            if (spell.equals("Grapeshot")) f.check(s.life("Opponent") == 25, spell + " smart=" + smart + ": storm twice, five Grapeshots: " + s.life("Opponent"));
        }
    }

    /** fb-0592: your own permanent spell on the stack and Myojin's counter still there: the table stops, once, and not without the counter. */
    private static void myojin(AiChoiceTests.Findings f) throws Exception {
        for (String mine : new String[] { "Myojin of Cryptic Dreams|Counters:Indestructible=1", "Myojin of Cryptic Dreams", "Lithoform Engine" }) {
            boolean ready = mine.contains("Counters");
            int[] n = { 0, 0 };
            AiChoiceTests.Seat s = AiChoiceTests.board(2, 2, d -> {
                if (BoardsQaTests.is(d, "target")) return use(d, "Mind Stone");
                if (!BoardsQaTests.is(d, "priority")) return null;
                JsonObject r = null;
                if (BoardsQaTests.stackEmpty(d)) { if (n[0]++ == 0) r = use(d, "Cast Mind Stone"); }
                else if (n[0] == 1) { n[1]++; if (ready) r = use(d, "Myojin"); n[0]++; }
                if (r == null) r = use(d, "Pass");
                return r == null ? null : smart(r);
            }, "p0hand=Mind Stone", "p0battlefield=" + mine + ";" + BoardsQaTests.many("Island", 7));
            System.out.println("  MYOJIN " + mine + " stops " + n[1] + " stones " + s.on("You", "Mind Stone"));
            f.check((n[1] > 0) == ready, mine + ": stops with your own Mind Stone on the stack: " + n[1]);
            f.check(s.on("You", "Mind Stone") == (ready ? 4 : 1), mine + ": Mind Stones on the battlefield: " + s.on("You", "Mind Stone"));
        }
    }

    /**
     * fb-0601: Kaalia of the Vast brings Bloodthirster in, or it attacks by itself, next to another creature: only Bloodthirster untaps, and it never
     * attacks a player it has attacked this turn. The seat attacks with everything it is offered, each creature at the first player offered.
     */
    private static void thirster(AiChoiceTests.Findings f) throws Exception {
        String[][] boards = { { "", "Bloodthirster" }, { "Bloodthirster", "Kaalia of the Vast" }, { "Bloodthirster", "Kaalia of the Vast;Fervor" }, { "", "Bloodthirster;Kaalia of the Vast;Aurelia, the Warleader" } };
        for (String[] c : boards) for (int players : new int[] { 2, 3 }) {
            List<String> combats = new ArrayList<>(), hits = new ArrayList<>();
            AiChoiceTests.Seat s = AiChoiceTests.board(players, 2, d -> {
                if (BoardsQaTests.is(d, "priority")) return null;
                if (!BoardsQaTests.is(d, "attack")) {
                    System.out.println("  ASKED " + ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt").replace("\n", " "));
                    return use(d, "Bloodthirster");
                }
                if (BoardsQaTests.turn(d) != 1) return null;
                List<Integer> ids = new ArrayList<>();
                List<String> who = new ArrayList<>(), all = new ArrayList<>();
                for (var e : d.getAsJsonArray("options")) {
                    JsonObject o = e.getAsJsonObject();
                    if (!o.has("defender")) continue;
                    String name = o.has("card") ? ScriptPolicy.str(o.getAsJsonObject("card"), "name") : ScriptPolicy.str(o, "label");
                    all.add(name + " > " + ScriptPolicy.str(o, "defender"));
                    if (who.contains(name)) continue;
                    who.add(name);
                    ids.add(o.get("id").getAsInt());
                    if (name.startsWith("Bloodthirster")) hits.add(ScriptPolicy.str(o, "defender"));
                }
                combats.add(all.toString());
                return combats.size() > 9 || ids.isEmpty() ? null : BoardsQaTests.pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
            }, "p0hand=" + c[0], "p0battlefield=" + c[1] + ";Grizzly Bears", "p1life=90", players > 2 ? "p2life=90" : "p1life=90");
            System.out.println("  THIRSTER " + c[1] + " players=" + players + " combats " + combats.size() + " hits " + hits + " " + combats);
            boolean aurelia = c[1].contains("Aurelia");
            f.check(!combats.isEmpty() && combats.size() < 6 && combats.stream().skip(aurelia ? 2 : 1).noneMatch(x -> x.contains("Grizzly") || x.contains("Kaalia")), c[1] + ": only Bloodthirster untaps: " + combats);
            f.check(hits.stream().distinct().count() == hits.size(), c[1] + ": no player twice: " + hits);
            if (c[1].equals("Bloodthirster")) f.check(hits.size() == players - 1, "each player once: " + hits);
        }
    }

    private static volatile Game table;
}
