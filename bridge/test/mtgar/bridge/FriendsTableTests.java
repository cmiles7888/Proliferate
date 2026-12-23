// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * 0.3.6: tables where SEVERAL SEATS ARE PEOPLE (Anna, Ben, Cora, Dave; every seat has its own questions and answers, and the
 * app's own stop settings). Every game also checks: nobody sees another person's hand or library, no question comes back
 * with an error, no question goes to a person who can't answer it, and the game reaches the turns after the situation.
 *
 * Every seat holds one card it can never cast and draws only such cards, another one for each seat: a name that turns up
 * at another seat is a leak, and nothing else gets in the way of the scripted situation.
 */
final class FriendsTableTests {
    private FriendsTableTests() {}

    static final String[][] TESTS = {
        {"friendsTriggers", "always"},
    };

    static void run(String name) throws Exception {
        switch (name) {
            case "friendsTriggers" -> triggers();
            default -> throw new IllegalArgumentException("no such test " + name);
        }
    }

    // ------------------------------------------------------------------ harness

    static final String[] WHO = { "Anna", "Ben", "Cora", "Dave" };
    /** Never castable here, and different at every seat: in the hand, and the library. */
    private static final String[] HAND = { "Emrakul, the Aeons Torn", "Kozilek, Butcher of Truth", "Ulamog, the Infinite Gyre", "Blightsteel Colossus" };
    private static final String[] LIBRARY = { "Draco", "Autochthon Wurm", "Darksteel Colossus", "Khalni Hydra" };

    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static String str(JsonObject o, String k) { return ScriptPolicy.str(o, k); }
    private static boolean is(JsonObject d, String kind) { return kind.equals(str(d, "kind")); }

    /** One question and its answer, in the order the TABLE saw them (n), over all seats. */
    record Asked(int n, String who, JsonObject d, JsonObject r) {
        String kind() { return str(d, "kind"); }
        String prompt() { return str(d, "prompt"); }
        String source() { return d.has("source") && d.get("source").isJsonObject() ? str(d.getAsJsonObject("source"), "name") : ""; }
        int turn() { return d.getAsJsonObject("state").get("turn").getAsInt(); }
        List<String> chosen() {
            List<String> l = new ArrayList<>();
            if (r != null && r.has("choose")) for (JsonElement e : r.getAsJsonArray("choose")) l.add(str(d.getAsJsonArray("options").get(e.getAsInt()).getAsJsonObject(), "label"));
            return l;
        }
        @Override public String toString() {
            return n + " " + who + " " + kind() + " [" + source() + "] " + prompt().replace('\n', ' ') + " -> " + (r == null ? "?" : r.has("concede") ? "LEAVES" : r.has("choose") ? chosen() : r)
                    + " stack " + stack(d);
        }
    }

    /** An answer that waits for its question. when: "t1 MAIN1 empty stack:Counterspell" (all optional), about: part of the prompt or its source card. */
    private static final class Rule {
        final String kind, when, about;
        final String[] picks;
        boolean always;
        Function<JsonObject, JsonObject> answer;
        Rule(String kind, String when, String about, String... picks) { this.kind = kind; this.when = when; this.about = about; this.picks = picks; }
        @Override public String toString() { return kind + " " + when + " " + about + " " + List.of(picks); }
    }

    static final class Table {
        final int seats;
        final List<String> board = new ArrayList<>();
        final Map<String, List<Rule>> rules = new LinkedHashMap<>();
        final Map<String, Person> people = new LinkedHashMap<>();
        final List<Asked> asked = Collections.synchronizedList(new ArrayList<>());
        final Set<String> ai = new LinkedHashSet<>();
        final Set<String> mayShow = new LinkedHashSet<>();   // cards a rule lets others see (revealed, searched)
        int maxTurns = 4, starts;
        boolean unusedOk;
        JsonObject result;

        /** lines: "Anna.battlefield=Forest;Forest" and the like; starts = the seat whose first main phase it is. */
        Table(int seats, String starts, String... lines) {
            this.seats = seats;
            this.starts = List.of(WHO).indexOf(starts);
            board.add("turn=1");
            board.add("activeplayer=p" + this.starts);
            board.add("activephase=MAIN1");
            board.add("removesummoningsickness=true");
            for (int i = 0; i < seats; i++) {
                rules.put(WHO[i], new ArrayList<>());
                String hand = HAND[i], field = "Wastes";
                int life = 40, seat = i;
                for (String l : lines) {
                    if (!l.startsWith(WHO[i] + ".")) continue;
                    String k = l.substring(WHO[i].length() + 1, l.indexOf('=')), v = l.substring(l.indexOf('=') + 1);
                    if (k.equals("hand")) hand += ";" + v;
                    else if (k.equals("battlefield")) field = v;
                    else if (k.equals("life")) life = Integer.parseInt(v);
                    else board.add("p" + i + k + "=" + v);
                }
                board.add("p" + i + "life=" + life);
                board.add("p" + i + "hand=" + hand);
                board.add("p" + i + "battlefield=" + field);
                if (board.stream().noneMatch(b -> b.startsWith("p" + seat + "library="))) board.add("p" + i + "library=" + String.join(";", Collections.nCopies(12, LIBRARY[i])));
            }
        }

        Table on(String who, String kind, String when, String about, String... picks) {
            rules.get(who).add(new Rule(kind, when, about, picks));
            return this;
        }
        /** The same answer every time. */
        Table always(String who, String kind, String when, String about, String... picks) {
            Rule r = new Rule(kind, when, about, picks);
            r.always = true;
            rules.get(who).add(r);
            return this;
        }
        Table cast(String who, String when, String card) { return on(who, "priority", when, "", "Cast " + card); }

        JsonObject play() throws Exception {
            List<LiveGame.Seat> list = new ArrayList<>();
            for (int i = 0; i < seats; i++) {
                Person p = ai.contains(WHO[i]) ? null : new Person(WHO[i], this);
                if (p != null) people.put(WHO[i], p);
                list.add(new LiveGame.Seat(WHO[i], LiveTests.MUTANT_MENACE, p == null ? null : LiveTests.connect(p)));
            }
            result = LiveGame.play(LiveTests.decksDir(), list, 42, board, forge.game.GameType.Commander, maxTurns, 150);
            Thread.sleep(300);
            for (Person p : people.values()) LiveTests.save(p, p.me);
            synchronized (asked) { for (Asked a : asked) if (!a.kind().equals("priority") || !a.chosen().toString().contains("Pass")) System.out.println("    " + a); }
            System.out.println("  result: winner=" + result.get("winner") + " draw=" + result.get("draw") + " turns=" + result.get("turns") + " stoppedBy=" + result.get("stoppedBy")
                    + " timedOut=" + result.get("timedOut") + " eliminated=" + result.get("eliminated"));
            return result;
        }

        /** The checks every table must pass. */
        void healthy() {
            Asked last = asked.isEmpty() ? null : asked.get(asked.size() - 1);
            check(!result.has("timedOut") && !result.has("stoppedBy"), "the game stands still; the last question was " + last);
            check(result.get("turns").getAsInt() >= maxTurns, "the game went on to turn " + maxTurns + ", not only " + result.get("turns"));
            for (Asked a : asked) check(!a.d.has("lastError"), "an answer was refused: " + str(a.d, "lastError") + " at " + a);
            for (Person p : people.values()) {
                for (JsonObject m : p.messages()) check(!"error".equals(str(m, "type")), p.me + " got an error: " + str(m, "error"));
                secrets(p);
                if (!unusedOk) for (Rule r : rules.get(p.me)) check(r.always, p.me + " was never asked: " + r);
            }
        }

        /** Nothing a person is sent names a card only another person knows, or shows another hand or a library. */
        private void secrets(Person p) {
            Map<String, String> hidden = new LinkedHashMap<>();   // card -> whose
            for (int i = 0; i < seats; i++) {
                if (WHO[i].equals(p.me)) continue;
                for (String b : board) if (b.startsWith("p" + i + "hand=") || b.startsWith("p" + i + "library="))
                    for (String c : b.substring(b.indexOf('=') + 1).split(";")) hidden.put(c.split("\\|")[0], WHO[i]);
            }
            int mine = List.of(WHO).indexOf(p.me);
            for (String b : board) if (b.startsWith("p" + mine) || b.contains("battlefield=") || b.contains("graveyard=") || b.contains("command=") || b.contains("exile="))
                for (String c : b.substring(b.indexOf('=') + 1).split(";")) hidden.remove(c.split("\\|")[0]);
            hidden.keySet().removeAll(mayShow);
            List<String> waiting = new ArrayList<>();   // an update can come before the state that shows what became public
            for (JsonObject m : p.messages()) {
                if ("gameOver".equals(str(m, "type"))) break;   // the end screen may show everything
                waiting.add(m.toString());
                if (!m.has("state") || !m.get("state").isJsonObject()) continue;
                JsonObject s = m.getAsJsonObject("state");
                StringBuilder open = new StringBuilder().append(s.get("stack"));
                for (JsonElement e : s.getAsJsonArray("players")) {
                    JsonObject q = e.getAsJsonObject();
                    check(!q.has("library"), p.me + " sees a library of " + str(q, "name"));
                    check(!q.has("hand") || str(q, "name").equals(p.me), p.me + " sees the hand of " + str(q, "name"));
                    open.append(q.get("battlefield")).append(q.get("graveyard")).append(q.get("exile")).append(q.get("command"));
                }
                hidden.keySet().removeIf(c -> open.indexOf(c) >= 0);
                for (String t : waiting) for (var h : hidden.entrySet())
                    check(!t.contains(h.getKey()), p.me + " is told of " + h.getValue() + "'s hidden " + h.getKey() + ": ..." + around(t, h.getKey()));
                waiting.clear();
            }
        }

        // ---- looking back

        List<Asked> of(Predicate<Asked> test) {
            List<Asked> l = new ArrayList<>();
            synchronized (asked) { for (Asked a : asked) if (test.test(a)) l.add(a); }
            return l;
        }
        List<Asked> about(String kind, String text) {
            return of(a -> (kind == null || a.kind().equals(kind)) && (a.source().contains(text) || a.prompt().contains(text)));
        }
        /** The board as the first question or update of this turn showed it. */
        JsonObject turn(int t) {
            for (Person p : people.values()) for (JsonObject m : p.messages())
                if (m.has("state") && m.get("state").isJsonObject() && m.getAsJsonObject("state").get("turn").getAsInt() == t) return m.getAsJsonObject("state");
            throw new AssertionError("nobody saw turn " + t);
        }
    }

    static List<String> who(List<Asked> l) { return l.stream().map(Asked::who).toList(); }

    private static String around(String t, String part) {
        int i = t.indexOf(part);
        return t.substring(Math.max(0, i - 200), Math.min(t.length(), i + part.length() + 100));
    }

    static final class Person extends ScriptPolicy {
        final String me;
        final Table table;
        Person(String me, Table table) { super(new ArrayList<>()); this.me = me; this.table = table; }

        List<JsonObject> messages() { synchronized (received()) { return new ArrayList<>(received()); } }

        @Override
        protected JsonObject decide(JsonObject d) {
            JsonObject r = null;
            List<Rule> mine = table.rules.get(me);
            for (Rule rule : mine) {
                if (!rule.kind.equals(str(d, "kind")) || !when(rule.when, d)) continue;
                if (!rule.about.isEmpty() && !(str(d, "prompt") + " " + (d.has("source") ? d.get("source") : "")).contains(rule.about)) continue;
                r = rule.answer != null ? rule.answer.apply(d) : rule.picks.length == 1 && rule.picks[0].equals("LEAVE") ? leave() : picked(d, rule.picks);
                if (r == null) continue;   // not offered (yet)
                if (!rule.always) mine.remove(rule);
                break;
            }
            if (r == null) r = super.decide(d);
            table.asked.add(new Asked(table.asked.size(), me, d, r));
            if (!r.has("concede")) {
                JsonObject stops = new JsonObject();   // what the app sends with every answer (util.js)
                stops.addProperty("enabled", true);
                stops.addProperty("oppPace", "off");
                r.add("smartStops", stops);
            }
            return r;
        }

        private static JsonObject leave() {
            JsonObject r = new JsonObject();
            r.addProperty("concede", true);
            return r;
        }

        /** One option for each wanted label part, or null. */
        private static JsonObject picked(JsonObject d, String... picks) {
            List<Integer> ids = new ArrayList<>();
            for (String w : picks) {
                int found = -1;
                for (int exact = 1; exact >= 0 && found < 0; exact--) for (JsonElement e : d.getAsJsonArray("options")) {
                    JsonObject o = e.getAsJsonObject();
                    int id = o.get("id").getAsInt();
                    String l = str(o, "label") + (o.has("defender") ? " -> " + str(o, "defender") : "");
                    if (!ids.contains(id) && (exact == 1 ? l.equals(w) : l.contains(w))) { found = id; break; }
                }
                if (found < 0) return null;
                ids.add(found);
            }
            return choose(d, ids);
        }

        private static boolean when(String when, JsonObject d) {
            JsonObject s = d.getAsJsonObject("state");
            for (String w : when.split(" ")) {
                if (w.isEmpty()) continue;
                if (w.equals("empty")) { if (!s.getAsJsonArray("stack").isEmpty()) return false; }
                else if (w.startsWith("stack:")) { if (stack(d).isEmpty() || !stack(d).get(0).contains(w.substring(6).replace('_', ' '))) return false; }
                else if (w.matches("t\\d+")) { if (s.get("turn").getAsInt() != Integer.parseInt(w.substring(1))) return false; }
                else if (!w.equals(str(s, "phase"))) return false;
            }
            return true;
        }
    }

    /** The stack's cards, top first, each with who controls it. */
    static List<String> stack(JsonObject d) {
        List<String> l = new ArrayList<>();
        for (JsonElement e : d.getAsJsonObject("state").getAsJsonArray("stack")) {
            JsonObject o = e.getAsJsonObject();
            l.add(str(o, "name") + "/" + str(o, "controller"));
        }
        return l;
    }

    // ------------------------------------------------------------------ 1: triggers of several people at once

    private static void triggers() throws Exception {
        Table t = new Table(4, "Ben",
                "Ben.battlefield=Grave Pact;Blood Artist;Goblin Piker;Swamp;Swamp", "Ben.hand=Doom Blade",
                "Cora.battlefield=Blood Artist;Falkenrath Noble;Runeclaw Bear",
                "Dave.battlefield=Falkenrath Noble;Blood Artist;Coral Merfolk",
                "Anna.battlefield=Blood Artist;Soul Warden;Silvercoat Lion");
        t.cast("Ben", "t1 MAIN1", "Doom Blade");
        t.on("Ben", "target", "", "Doom Blade", "Goblin Piker");
        t.play();
        t.healthy();
    }
}
