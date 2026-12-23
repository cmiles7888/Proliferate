// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.*;
import static mtgar.bridge.LiveTests.check;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.google.gson.JsonObject;

/** fb-0224: every player's view says that this turn is an extra one, and whose extra turn waits (PlayerStatus.addExtraTurns). */
final class ExtraTurnTests {
    private ExtraTurnTests() {}

    static void extraTurnShown() throws Exception {
        List<String> sc = new ArrayList<>(List.of("turn=1", "activeplayer=p0", "activephase=MAIN1", "p0hand=Time Walk", "p0battlefield=Island;Island"));
        for (int i = 0; i < 3; i++) { sc.add("p" + i + "life=20"); sc.add("p" + i + "library=" + "Plains;".repeat(29) + "Plains"); }
        Map<Integer, String> mine = new TreeMap<>(), bobs = new TreeMap<>();   // turn -> what the view said last in it
        Bot you = noting(mine, d -> {
            if (d.has("state") && turn(d) > 3) return concede();
            int walk = is(d, "priority") && phase(d).equals("MAIN1") ? opt(d, "Time Walk") : -1;
            JsonObject r = is(d, "priority") ? pick(d, walk >= 0 ? walk : 0) : null;
            if (r != null) r.add("smartStops", j("{'enabled':false}"));
            return r;
        });
        Bot bob = noting(bobs, d -> { JsonObject r = is(d, "priority") ? pick(d, 0) : null; if (r != null) r.add("smartStops", j("{'enabled':false}")); return r; });
        play(sc, 40, new S("You", you), new S("Bob", bob), new S("Cara", null));
        for (Map<Integer, String> seen : List.of(mine, bobs)) {
            check("You now=false next={\"player\":\"You\",\"count\":1}".equals(seen.get(1)), "Time Walk resolved: your extra turn waits: " + seen);
            check("You now=true next=null".equals(seen.get(2)), "turn 2 is the extra one, nothing waits: " + seen);
            check(seen.get(3) != null && seen.get(3).equals("Bob now=false next=null"), "turn 3 is Bob's ordinary one: " + seen);
        }
    }

    /** A player that notes what every message's view says. */
    private static Bot noting(Map<Integer, String> to, java.util.function.Function<JsonObject, JsonObject> brain) {
        return new Bot(brain) {
            @Override
            public synchronized JsonObject onMessage(JsonObject m) {
                if (m.has("state")) {
                    JsonObject s = m.getAsJsonObject("state");
                    to.put(s.get("turn").getAsInt(), ScriptPolicy.str(s, "activePlayer") + " now=" + s.has("extraTurn") + " next=" + s.get("nextExtraTurn"));
                }
                return super.onMessage(m);
            }
        };
    }
}
