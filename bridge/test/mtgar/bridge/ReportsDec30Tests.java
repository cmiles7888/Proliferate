package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.concede;
import static mtgar.bridge.BoardsQaTests.is;
import static mtgar.bridge.BoardsQaTests.many;
import static mtgar.bridge.BoardsQaTests.opt;
import static mtgar.bridge.BoardsQaTests.phase;
import static mtgar.bridge.BoardsQaTests.pick;
import static mtgar.bridge.BoardsQaTests.player;
import static mtgar.bridge.BoardsQaTests.turn;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import forge.game.GameType;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/** Reports of the night to Dec 30, 2026: each board as the player described it. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class ReportsDec30Tests {
    static final String[] TESTS = { "d30Whtz", "d30Crew", "d30Lier", "d30Broker", "d30Maralen", "d30Borg", "d30Library", "d30Exile", "d30Mihail", "d30Four", "d30Asmodeus", "d30Token", "d30Helm", "d30Hinata", "d30Etrata" };

    static void run(String name) throws Exception {
        List<String> bad = new ArrayList<>();
        switch (name) {
            case "d30Whtz" -> whtz(bad);
            case "d30Crew" -> crew(bad);
            case "d30Lier" -> lier(bad);
            case "d30Broker" -> broker(bad);
            case "d30Maralen" -> maralen(bad);
            case "d30Borg" -> borg(bad);
            case "d30Library" -> library(bad);
            case "d30Exile" -> exile(bad);
            case "d30Mihail" -> mihail(bad);
            case "d30Four" -> four(bad);
            case "d30Asmodeus" -> asmodeus(bad);
            case "d30Token" -> token(bad);
            case "d30Helm" -> helm(bad);
            case "d30Hinata" -> hinata(bad);
            case "d30Etrata" -> etrata(bad);
            default -> throw new IllegalArgumentException(name);
        }
        LiveTests.check(bad.isEmpty(), String.join("; ", bad));
    }

    private static final String STOPS = "{'enabled':true,'oppPace':'off'}";

    private static HuntStopsTests.Seat seat;   // "You" of the last game: its lastState is the board at the end

    private static JsonObject go(int turns, boolean commander, Function<JsonObject, JsonObject> you, Function<JsonObject, JsonObject> other, String... lines) throws Exception {
        System.out.println("  -- " + String.join(" | ", lines));
        HuntStopsTests.Seat a = new HuntStopsTests.Seat(STOPS, you), b = new HuntStopsTests.Seat(STOPS, other);
        seat = a;
        return HuntStopsTests.go(HuntStopsTests.board(2, lines), null, commander ? GameType.Commander : GameType.Constructed, turns, a, b);
    }

    private static List<String> names(JsonObject d, String who, String zone) {
        List<String> out = new ArrayList<>();
        JsonObject p = player(d.getAsJsonObject("state"), who);
        if (p != null && p.has(zone)) for (JsonElement e : p.getAsJsonArray(zone)) {
            JsonObject o = e.getAsJsonObject();
            out.add(ScriptPolicy.str(o, "name") + (o.has("power") ? " " + o.get("power") + "/" + o.get("toughness") : ""));
        }
        return out;
    }
    private static String at(JsonObject d) { return "T" + turn(d) + " " + phase(d) + " " + ScriptPolicy.str(d, "stop"); }
    private static String asked(JsonObject d) { return ScriptPolicy.str(d, "kind") + ": " + ScriptPolicy.str(d, "prompt"); }

    /** fb-0642: "a deck with this commander has no maximum deck size": more than 100 are fine, fewer are not, and nobody else gets it. */
    private static void whtz(List<String> bad) throws Exception {
        for (String cmd : new String[] { "Whtz, the Bibliophile", "The Covert Blue Mage", "Talrand, Sky Summoner" }) for (int all : new int[] { 99, 100, 101, 250 }) {
            JsonObject r = FormatCheckTests.check("commander", null, "Commander\n1 " + cmd + "\n\nDeck\n" + (all - 1) + " Island\n");
            String size = "";
            for (JsonElement e : r.getAsJsonArray("issues")) size += ScriptPolicy.str(e.getAsJsonObject(), "kind") + ": " + ScriptPolicy.str(e.getAsJsonObject(), "text");
            System.out.println("  " + cmd + " " + all + ": " + size + " | " + r.get("legality"));
            boolean fine = all == 100 || all > 100 && !cmd.startsWith("Talrand");
            if (fine != size.isEmpty() || fine != r.get("legality").isJsonNull()) bad.add(cmd + " with " + all + ": " + size + " " + r.get("legality"));
        }
        // the commander in the sideboard of a plain list (MTGO)
        DeckImport.Result r = DeckImport.parse("mtgo", "Deck\n249 Island\n\nSideboard\n1 Whtz, the Bibliophile\n", true, List.of());
        System.out.println("  from the sideboard: " + (r.deck() == null ? null : r.deck().getCommanders()) + " " + r.legality());
        if (r.deck() == null || r.deck().getCommanders().size() != 1 || r.legality() != null) bad.add("250 cards with Whtz in the sideboard: " + r.problems() + " " + r.legality());
    }

    /** fb-0637: Greasefang brings a Vehicle back at the beginning of combat: you are asked while it can still be crewed. One you could crew before gives no stop. */
    private static void crew(List<String> bad) throws Exception {
        String copter = "Smuggler's Copter";
        for (String[] w : new String[][] { { "back at combat", "Greasefang, Okiba Boss;Grizzly Bears", copter }, { "there before", "Hill Giant;Grizzly Bears;" + copter, "" }, { "nobody to crew it", "Greasefang, Okiba Boss|Tapped", copter } }) {
            List<String> stops = new ArrayList<>(), attackers = new ArrayList<>();
            boolean[] did = { false };
            go(2, false, d -> {
                if (turn(d) > 1) return concede();
                if (is(d, "attack")) { attackers.add(String.valueOf(opt(d, copter) >= 0)); return null; }
                if (!is(d, "priority")) return null;
                if (!"COMBAT_BEGIN".equals(phase(d))) return null;
                stops.add(at(d));
                if (!did[0] && opt(d, "Crew") >= 0) { did[0] = true; return pick(d, opt(d, "Crew")); }
                return null;
            }, d -> null, "p0hand=", "p0battlefield=" + w[1], "p0graveyard=" + w[2]);
            System.out.println("  " + w[0] + ": stops " + stops + ", crewed " + did[0] + ", may attack " + attackers);
            boolean want = w[0].startsWith("back");
            if (stops.stream().anyMatch(s -> s.contains("can be crewed")) != want) bad.add(w[0] + ": " + stops);
            if (want && !attackers.contains("true")) bad.add("the crewed Vehicle can't attack: " + attackers);
        }
    }

    /** fb-0638: Lier says spells can't be countered: a counterspell is no reason to stop, an answer that does something else still is. */
    private static void lier(List<String> bad) throws Exception {
        for (String[] w : new String[][] { { "Lier, Disciple of the Drowned", "Counterspell", "no" }, { "Hill Giant", "Counterspell", "yes" }, { "Lier, Disciple of the Drowned", "Unsubstantiate", "yes" } }) {
            List<String> stops = new ArrayList<>();
            boolean[] cast = { false };
            go(3, false, d -> {
                if (turn(d) > 2) return concede();
                if (is(d, "priority") && turn(d) == 2 && !BoardsQaTests.stackEmpty(d)) stops.add(at(d));
                return null;
            }, d -> {
                if (is(d, "priority") && turn(d) == 2 && !cast[0] && opt(d, "Cast Grizzly Bears") >= 0) { cast[0] = true; return pick(d, opt(d, "Cast Grizzly Bears")); }
                return null;
            }, "p0hand=" + w[1], "p0battlefield=Island;Island;Island", "p1hand=Grizzly Bears", "p1battlefield=Forest;Forest;" + w[0]);
            System.out.println("  " + w[1] + " against " + w[0] + ": cast " + cast[0] + ", stops " + stops);
            if (!cast[0]) bad.add("Grizzly Bears never cast");
            if (stops.stream().anyMatch(s -> s.contains("can respond")) != w[2].equals("yes")) bad.add(w[1] + " against " + w[0] + ": " + stops);
        }
    }

    /** fb-0635: Starfield Vocalist out, Shield Broker cast: two triggers, two creatures. */
    private static void broker(List<String> bad) throws Exception {
        List<String> log = new ArrayList<>(), end = new ArrayList<>();
        boolean[] cast = { false };
        go(2, false, d -> {
            if (cast[0]) log.add(asked(d));
            if (is(d, "target")) return pick(d, opt(d, log.stream().filter(s -> s.startsWith("target")).count() < 2 ? "Craw Wurm" : "Hill Giant"));
            if (!is(d, "priority")) return null;
            if (!cast[0]) { cast[0] = true; return pick(d, opt(d, "Cast Shield Broker")); }
            if (BoardsQaTests.stackEmpty(d)) { end.addAll(names(d, "You", "battlefield")); return concede(); }
            return null;
        }, d -> null, "p0hand=Shield Broker;Island", "p0battlefield=" + many("Island", 6) + ";Starfield Vocalist;Mogg Fanatic", "p1battlefield=Craw Wurm;Hill Giant;Grizzly Bears");
        System.out.println("  BROKER " + log + " end " + end);
        if (end.stream().noneMatch(s -> s.startsWith("Craw Wurm")) || end.stream().noneMatch(s -> s.startsWith("Hill Giant"))) bad.add("not both came over: " + end + " " + log);
    }

    /** fb-0645: Cloud of Faeries paired with Deadeye Navigator, Maralen out: each blink triggers Maralen too. */
    private static void maralen(List<String> bad) throws Exception {
        List<String> log = new ArrayList<>();
        int[] n = { 0, -1 };
        go(2, false, d -> {
            if (!is(d, "priority")) { log.add(asked(d)); return null; }
            n[1] = player(d.getAsJsonObject("state"), "Opponent").getAsJsonArray("exile").size();
            log.add("[" + phase(d) + " " + n[1] + " " + ScriptPolicy.str(d, "stop") + "]");
            if (BoardsQaTests.stackEmpty(d) && "MAIN1".equals(phase(d))) {
                if (n[0] == 0) { n[0]++; return pick(d, opt(d, "Cast Cloud of Faeries")); }
                // (both creatures have the ability: the Cloud's own)
                if (n[0] <= 3) for (JsonElement e : d.getAsJsonArray("options")) {
                    JsonObject o = e.getAsJsonObject();
                    if (o.toString().contains("Exile this creature") && o.has("card") && "Cloud of Faeries".equals(ScriptPolicy.str(o.getAsJsonObject("card"), "name"))) { n[0]++; return pick(d, o.get("id").getAsInt()); }
                }
                log.add("after " + n[0] + ": " + n[1] + " exiled");
                return concede();
            }
            return null;
        }, d -> null, "p0hand=Cloud of Faeries", "p0battlefield=" + many("Island", 12) + ";Deadeye Navigator;Maralen, Fae Ascendant", "p1library=" + many("Mountain", 40));
        System.out.println("  MARALEN acts " + n[0] + ", exiled " + n[1] + " " + log);
        if (n[0] < 2) bad.add("never blinked");
        if (n[1] != 2 * n[0]) bad.add("exiled " + n[1] + " after " + n[0] + " entries");
    }

    /** fb-0641: The Borg Queen cast: one trigger, and +2/+2 for each artifact creature, herself too. */
    private static void borg(List<String> bad) throws Exception {
        for (boolean commander : new boolean[] { false, true }) {
            List<String> log = new ArrayList<>(), end = new ArrayList<>();
            boolean[] cast = { false };
            go(2, commander, d -> {
                if (cast[0]) log.add(asked(d));
                if (!is(d, "priority")) return null;
                if (!cast[0]) { cast[0] = true; return pick(d, opt(d, "Cast The Borg Queen")); }
                if (BoardsQaTests.stackEmpty(d)) { end.addAll(names(d, "You", "battlefield")); return concede(); }
                return null;
            }, d -> null, commander ? "p0command=The Borg Queen|IsCommander" : "p0hand=The Borg Queen", "p0battlefield=Island;Island;Swamp;Swamp;Plains;Plains;Plains;Ornithopter;Mogg Fanatic", "p1library=Mountain;Craw Wurm;Mountain;Hill Giant;Mountain;Mountain;Mountain");
            end.removeIf(s -> !s.contains("/"));
            System.out.println("  BORG " + commander + " " + log + " end " + end);
            if (end.stream().noneMatch(s -> s.startsWith("The Borg Queen 6/6")) || end.stream().noneMatch(s -> s.startsWith("Ornithopter 2/4"))) bad.add("wrong sizes: " + end);
            if (end.size() != 4 || end.stream().noneMatch(s -> s.startsWith("Craw Wurm 9/7"))) bad.add("one creature, the first: " + end);
        }
    }

    /** fb-0639: Sylvan Library declined: nobody drew a second card, King T'Challa stays quiet. Taken: he triggers once. */
    private static void library(List<String> bad) throws Exception {
        for (boolean take : new boolean[] { false, true }) {
            List<String> log = new ArrayList<>();
            int[] hand = { -1, -1 };
            go(3, false, d -> {
                if (turn(d) == 3 && !is(d, "priority")) { log.add(asked(d)); if (is(d, "confirm") || is(d, "yesno")) return pick(d, opt(d, take ? "Yes" : "No") >= 0 ? opt(d, take ? "Yes" : "No") : take ? 0 : 1); }
                if (turn(d) == 3 && "MAIN1".equals(phase(d))) {
                    hand[0] = player(d.getAsJsonObject("state"), "You").get("handSize").getAsInt();
                    hand[1] = player(d.getAsJsonObject("state"), "Opponent").get("handSize").getAsInt();
                    return concede();
                }
                return null;
            }, d -> null, "p0hand=Lightning Bolt", "p0battlefield=Mountain;Sylvan Library", "p0library=" + many("Shock", 12), "p1battlefield=Island;King T'Challa", "p1library=" + many("Craw Wurm", 12));
            System.out.println("  LIBRARY " + (take ? "taken" : "declined") + ": hands " + hand[0] + "/" + hand[1] + " " + log);
            if (hand[1] != (take ? 2 : 1)) bad.add((take ? "taken" : "declined") + ": T'Challa's side has " + hand[1] + " cards");
        }
    }

    /** fb-0643: Hakbal is exiled by somebody else's Swords to Plowshares or Farewell: his owner is asked, and Yes puts him into the command zone. */
    private static void exile(List<String> bad) throws Exception {
        for (String[] w : new String[][] { { "Swords to Plowshares", "Plains" }, { "Farewell", many("Plains", 6) } }) {
            List<String> log = new ArrayList<>(), command = new ArrayList<>();
            boolean[] cast = { false };
            go(3, true, d -> {
                if (cast[0] && !is(d, "priority")) { log.add(asked(d)); if (opt(d, "Yes") >= 0) return pick(d, opt(d, "Yes")); if (opt(d, "command zone") >= 0) return pick(d, opt(d, "command zone")); }
                if (turn(d) >= 3) { command.addAll(names(d, "You", "command")); return concede(); }
                return null;
            }, d -> {
                if (is(d, "target") && opt(d, "Hakbal") >= 0) return pick(d, opt(d, "Hakbal"));
                if (is(d, "priority") && turn(d) == 2 && !cast[0] && opt(d, "Cast " + w[0]) >= 0) { cast[0] = true; return pick(d, opt(d, "Cast " + w[0])); }
                if (cast[0] && is(d, "choose") && opt(d, "creatures") >= 0) return pick(d, opt(d, "creatures"));
                return null;
            }, "p0battlefield=Island;Hakbal of the Surging Soul|IsCommander", "p1hand=" + w[0], "p1battlefield=" + w[1]);
            System.out.println("  EXILE " + w[0] + " cast " + cast[0] + " " + log + " command zone " + command);
            if (!cast[0] || command.stream().noneMatch(s -> s.startsWith("Hakbal"))) bad.add(w[0] + ": " + log + " command zone " + command);
        }
    }

    /** fb-0650: Emperor Mihail II: the top card is shown whatever it is. */
    private static void mihail(List<String> bad) throws Exception {
        for (String top : new String[] { "Forest", "Craw Wurm", "Merfolk of the Pearl Trident" }) {
            String[] saw = { null };
            go(2, false, d -> {
                if (!is(d, "priority")) return null;
                JsonObject me = player(d.getAsJsonObject("state"), "You");
                saw[0] = me.has("nextDraw") ? ScriptPolicy.str(me.getAsJsonObject("nextDraw"), "name") : "";
                return concede();
            }, d -> null, "p0hand=Opt", "p0battlefield=Island;Island;Emperor Mihail II", "p0library=" + many(top, 10));
            System.out.println("  MIHAIL " + top + ": " + saw[0]);
            if (!top.equals(saw[0])) bad.add(top + " on top, shown: " + saw[0]);
        }
    }

    /** fb-0636: four saved lists at one table: every card in every zone belongs to its owner's own list. */
    private static void four(List<String> bad) throws Exception {
        String[] names = { "You", "Rival1", "Rival2", "Rival3" };
        List<LiveGame.Seat> seats = new ArrayList<>();
        java.util.Map<String, java.util.Set<String>> lists = new java.util.HashMap<>();
        List<String> precons = LiveGame.preconNames();
        java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("four");
        java.util.Set<String> seen = new java.util.HashSet<>();
        int[] cards = { 0 };
        BoardsQaTests.Bot you = new BoardsQaTests.Bot(d -> null) {
            @Override public synchronized JsonObject onMessage(JsonObject m) {
                if ("decision".equals(ScriptPolicy.str(m, "type")) && is(m, "priority")) {
                    forge.game.Game g = Decider.forChannel(server).game();
                    g.forEachCardInGame(c -> {
                        if (c.isToken() || c.isCopiedSpell() || c.getPaperCard() == null || !lists.containsKey(c.getOwner().getName())) return true;
                        cards[0]++;
                        String n = c.getPaperCard().getName();
                        if (!lists.get(c.getOwner().getName()).contains(n) && seen.add(c.getOwner().getName() + n)) bad.add(c.getOwner().getName() + " has " + n);
                        return true;
                    });
                    if (turn(m) >= 14) return concede();
                }
                return super.onMessage(m);
            }
        };
        for (int i = 0; i < 4; i++) {
            forge.deck.Deck pre = forge.deck.io.DeckSerializer.fromFile(LiveGame.precon(precons.get(20 + i * 30)));
            StringBuilder b = new StringBuilder("Commander\n");
            for (forge.item.PaperCard c : pre.getCommanders()) b.append("1 ").append(c.getName()).append('\n');
            b.append("\nDeck\n");
            for (var e : pre.getMain()) b.append(e.getValue()).append(' ').append(e.getKey().getName()).append('\n');
            java.nio.file.Path f = dir.resolve("saved" + i + ".txt");
            java.nio.file.Files.writeString(f, b);
            DeckImport.Result r = DeckImport.read(f.toFile(), true);
            java.util.Set<String> own = new java.util.HashSet<>();
            for (var section : r.deck()) for (var e : section.getValue()) own.add(e.getKey().getName());
            lists.put(names[i], own);
            Channel ch = null;
            if (i == 0) { QueueChannel[] pair = QueueChannel.pair(); LiveTests.runClient(pair[1], you); you.server = pair[0]; ch = pair[0]; }
            seats.add(new LiveGame.Seat(names[i], r.deck().getName(), ch, r.deck()));
        }
        JsonObject end = LiveGame.play(LiveTests.decksDir(), seats, 11, null, GameType.Commander, 16, 100, Shortcuts.Options.OFF, AiStyles.Setup.NONE, null);
        System.out.println("  FOUR cards looked at " + cards[0] + ", turns " + end.get("turns") + ", strange " + bad);
        if (cards[0] < 1000) bad.add("hardly anything looked at: " + cards[0]);
    }

    /** fb-0652: Asmodeus the Archfiend: both abilities work in the turn he is cast: {B}{B}{B} exiles seven, {B} brings them to the hand for seven life. */
    private static void asmodeus(List<String> bad) throws Exception {
        List<String> log = new ArrayList<>();
        int[] step = { 0 }, last = { -1, -1, -1 };
        go(2, false, d -> {
            if (!is(d, "priority")) { if (step[0] > 0) log.add(asked(d)); return null; }
            JsonObject me = player(d.getAsJsonObject("state"), "You");
            last[0] = me.get("handSize").getAsInt(); last[1] = me.getAsJsonArray("exile").size(); last[2] = me.get("life").getAsInt();
            if (!BoardsQaTests.stackEmpty(d)) return null;
            log.add("step " + step[0] + ": hand " + last[0] + " exile " + last[1] + " life " + last[2]);
            String[] want = { "Cast Asmodeus", "Draw seven cards", "Return all cards" };
            if (step[0] < 3 && opt(d, want[step[0]]) >= 0) return pick(d, opt(d, want[step[0]++]));
            return concede();
        }, d -> null, "p0hand=Asmodeus the Archfiend", "p0battlefield=" + many("Swamp", 10), "p0library=" + many("Swamp", 20));
        System.out.println("  ASMODEUS " + log);
        if (step[0] != 3 || last[0] != 7 || last[1] != 0 || last[2] != 23) bad.add("steps " + step[0] + ", hand " + last[0] + ", exile " + last[1] + ", life " + last[2]);
    }

    /** fb-0655: Fatestitcher taps somebody's token: nobody gets a copy. */
    private static void token(List<String> bad) throws Exception {
        List<String> mine = new ArrayList<>(), theirs = new ArrayList<>();
        boolean[] did = { false };
        go(2, false, d -> {
            if (is(d, "target")) return pick(d, opt(d, "Soldier"));
            if (!is(d, "priority")) return null;
            if (!did[0]) { did[0] = true; return opt(d, "tap or untap") >= 0 ? pick(d, opt(d, "tap or untap")) : concede(); }
            if (!BoardsQaTests.stackEmpty(d)) return null;
            mine.addAll(names(d, "You", "battlefield")); theirs.addAll(names(d, "Opponent", "battlefield"));
            return concede();
        }, d -> null, "p0hand=Lightning Bolt", "p0battlefield=Mountain;Fatestitcher", "p1battlefield=T:w_1_1_soldier;Mountain");
        System.out.println("  TOKEN mine " + mine + " theirs " + theirs);
        if (mine.size() != 2 || theirs.size() != 2) bad.add("mine " + mine + ", theirs " + theirs);
    }

    /** fb-0656: Helm of the Host beside Adrix and Nev (tokens doubled): on the commander over two combats, clicked onto Craterhoof Behemoth, and on nobody. Copies have haste, and none dies to the legend rule. */
    private static void helm(List<String> bad) throws Exception {
        String adrix = "Adrix and Nev, Twincasters", hoof = "Craterhoof Behemoth";
        for (String w : new String[] { "on the commander", "clicked onto Craterhoof", "on nobody" }) {
            boolean cmd = w.startsWith("on the"), click = w.startsWith("clicked");
            List<String> log = new ArrayList<>();
            int[] count = { 0, 0, 0, 0 }, attackers = { 0, 0, 0, 0 };
            boolean[] did = { false };
            String who = cmd ? adrix : hoof;
            go(cmd ? 4 : 2, cmd, d -> {
                int t = turn(d);
                if (t > 3) return concede();
                if (!is(d, "priority")) log.add("T" + t + " " + phase(d) + " " + asked(d));
                if (is(d, "target") && opt(d, who) >= 0) return pick(d, opt(d, who));
                if (is(d, "attack")) for (JsonElement e : d.getAsJsonArray("options")) if (e.toString().contains(who)) attackers[t]++;
                if (click && !did[0] && is(d, "priority") && "MAIN1".equals(phase(d)) && opt(d, "Equip") >= 0) { did[0] = true; return pick(d, opt(d, "Equip")); }
                count[t] = (int) names(d, "You", "battlefield").stream().filter(s -> s.startsWith(who)).count();
                return null;
            }, d -> null, "p0hand=", "p0battlefield=" + many("Forest", 8) + ";"
                    + (cmd ? adrix + "|IsCommander|Id:801;Helm of the Host|AttachedTo:801" : adrix + ";" + hoof + ";Helm of the Host"));
            System.out.println("  HELM " + w + ": " + who + " after turn 1 / 3: " + count[1] + " / " + count[3] + ", may attack " + attackers[1] + " / " + attackers[3] + " " + log);
            // 1 + 1 doubled = 3, then 1 doubled by three = 8 more
            int first = cmd || click ? 3 : 1;
            if (count[1] != first || attackers[1] != first) bad.add(w + ": " + count[1] + " after the first combat, " + attackers[1] + " may attack");
            if (cmd && (count[3] != 11 || attackers[3] != 11)) bad.add(w + ": " + count[3] + " after the second combat, " + attackers[3] + " may attack");
            if (click && !did[0]) bad.add("Equip was never offered");
        }
    }

    /** GitHub 69: Hinata takes {1} off for each target, and X is asked before the targets: "up to N" has to count them. */
    private static void hinata(List<String> bad) throws Exception {
        String h = "Hinata, Dawn-Crowned", bears = many("Grizzly Bears", 4);
        // four Bears, two players and Hinata: seven targets
        String[][] boards = {   // title, my board, their board, spell, most X, X to cast ("" = don't)
            { "Hinata, five lands", many("Mountain", 5) + ";" + h, bears, "Meteor Blast", "7", "5" },
            { "nobody, five lands", many("Mountain", 5), bears, "Meteor Blast", "2", "" },
            { "Hinata, too few red", "Mountain;Mountain;Mountain;Island;" + h, "", "Meteor Blast", "3", "" },
            { "their Hinata, five lands", many("Mountain", 5), bears + ";" + h, "Meteor Blast", "1", "" },
            { "Hinata, up to X targets", many("Mountain", 6) + ";" + h, bears, "Crackle with Power", "2", "" },
            { "Hinata, one target only", many("Mountain", 5) + ";" + h, bears, "Blaze", "5", "" } };
        for (String[] w : boards) {
            int[] most = { -1 }, dead = { -1 }, tapped = { -1 };
            boolean[] cast = { false };
            List<String> log = new ArrayList<>();
            go(1, false, d -> {
                if (is(d, "number")) {
                    most[0] = d.has("affordableMax") ? d.get("affordableMax").getAsInt() : -2;
                    if (w[5].isEmpty()) return concede();
                    return opt(d, w[5]) >= 0 ? pick(d, opt(d, w[5])) : BoardsQaTests.number(d, Integer.parseInt(w[5]));
                }
                if (!is(d, "priority")) { log.add(asked(d)); return is(d, "target") ? bears(d) : null; }
                if (!cast[0]) { cast[0] = true; return opt(d, "Cast " + w[3]) >= 0 ? pick(d, opt(d, "Cast " + w[3])) : concede(); }
                return null;
            }, d -> null, "p0hand=" + w[3], "p0battlefield=" + w[1], "p1battlefield=" + w[2]);
            if (!w[5].isEmpty()) {
                dead[0] = 4 - BoardsQaTests.count(seat.lastState, "Opponent", "battlefield", "Grizzly Bears");
                tapped[0] = 0;
                for (JsonElement e : player(seat.lastState, "You").getAsJsonArray("battlefield"))
                    if (e.toString().contains("Mountain") && e.getAsJsonObject().has("tapped") && e.getAsJsonObject().get("tapped").getAsBoolean()) tapped[0]++;
            }
            System.out.println("  HINATA " + w[0] + ": up to " + most[0] + ", Bears dead " + dead[0] + ", lands tapped " + tapped[0] + " " + log);
            if (most[0] != Integer.parseInt(w[4])) bad.add(w[0] + ": up to " + most[0] + ", not " + w[4]);
            if (!w[5].isEmpty() && (dead[0] != 4 || tapped[0] != 3)) bad.add(w[0] + ": X = " + w[5] + " killed " + dead[0] + " Bears for " + tapped[0] + " lands");
        }
    }

    /** The Bears first, then the other player. */
    private static JsonObject bears(JsonObject d) {
        List<Integer> ids = new ArrayList<>();
        int max = d.has("max") ? d.get("max").getAsInt() : 1;
        for (String want : new String[] { "Grizzly Bears", "Opponent" }) for (JsonElement e : d.getAsJsonArray("options")) {
            JsonObject o = e.getAsJsonObject();
            int id = o.get("id").getAsInt();
            if (ids.size() < max && !ids.contains(id) && ScriptPolicy.str(o, "label").contains(want)) ids.add(id);
        }
        return pick(d, ids.stream().mapToInt(Integer::intValue).toArray());
    }

    /** fb-0666: Etrata's trigger shuffles her into the library: with a bounce or a blink you can pay for you are asked first, else not. */
    private static void etrata(List<String> bad) throws Exception {
        String e = "Etrata, the Silencer";
        for (String[] w : new String[][] { { "Unsummon", e, "Island", "yes" }, { "Ephemerate", e, "Plains", "yes" }, { "Unsummon", e, "Swamp", "no" }, { "Giant Growth", e, "Forest", "no" },
                { "Unsummon", "Thieving Magpie", "Island", "no" } }) {
            List<String> stops = new ArrayList<>(), end = new ArrayList<>();
            boolean[] did = { false };
            go(1, false, d -> {
                if (turn(d) > 1) return concede();
                if (is(d, "target")) return pick(d, opt(d, did[0] ? w[1] : "Grizzly Bears"));
                if (!is(d, "priority")) return is(d, "attack") ? pick(d, opt(d, w[1])) : null;
                if (BoardsQaTests.stackEmpty(d)) return null;
                stops.add(at(d));
                if (!did[0] && w[3].equals("yes") && opt(d, "Cast " + w[0]) >= 0) { did[0] = true; return pick(d, opt(d, "Cast " + w[0])); }
                return null;
            }, d -> null, "p0hand=" + w[0], "p0battlefield=" + w[2] + ";" + w[1], "p1battlefield=Grizzly Bears|Tapped", "p0library=" + many("Swamp", 5));
            for (String zone : new String[] { "hand", "battlefield" }) if (BoardsQaTests.count(seat.lastState, "You", zone, w[1]) == 1) end.add(zone);
            if (did[0] && BoardsQaTests.count(seat.lastState, "Opponent", "battlefield", "Grizzly Bears") != 0) bad.add(w[0] + ": the Bears were not exiled");
            System.out.println("  ETRATA " + w[1] + " / " + w[0] + " / " + w[2] + ": stops " + stops + ", at the end " + end);
            if (stops.stream().anyMatch(x -> x.contains("can save it")) != w[3].equals("yes")) bad.add(w[0] + " with " + w[1] + " and " + w[2] + ": " + stops);
            if (w[3].equals("yes") && !end.equals(List.of(w[0].equals("Unsummon") ? "hand" : "battlefield"))) bad.add(w[0] + ": " + w[1] + " was lost: " + end);
        }
    }
}
