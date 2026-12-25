// mtg-ar bridge. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.deck.DeckFormat;

/**
 * Deck Builder, "Help me choose": every commander that fits, page by page, with how many there are and what one more colour or plan would
 * leave. All of them are read once (warm) and kept; an answer then takes a few thousandths of a second.
 */
final class CommanderList {
    private CommanderList() {}

    /** One plan the player picked: a style, or a creature type. */
    record Kind(OptimizerStyles.Style style, String tribe) {
        String name() { return BuilderStyles.name(style, tribe); }
        String id() { return tribe == null ? style.id() : "type:" + tribe; }
    }

    static final class Lead {
        final BuilderPool.Card c;
        final BuilderPool.Wants wants;
        final double[] fits = new double[BuilderStyles.ALL.size()];   // per style, 0-1; Tribal stays 0 (it depends on the type)
        final double easy, fame;   // fame: how many known decks it leads, 0-1
        final String key;          // "The Ur-Dragon" = "the ur dragon"
        private String why;
        Lead(BuilderPool.Card c) {
            this.c = c;
            key = CardLookup.key(c.name);
            fame = Math.min(1, OptimizerPool.most(c.name) / 10500.0);
            wants = BuilderPool.wants(List.of(c.rules));
            for (int i = 0; i < fits.length; i++) if (!BuilderStyles.ALL.get(i).id().equals(OptimizerStyles.TRIBAL)) fits[i] = CommanderPick.fit(c, wants, BuilderStyles.ALL.get(i), null);
            easy = CommanderPick.easy(c);
        }
        String why() { if (why == null) why = CommanderPick.sentence(c); return why; }
        /** Asked for Dragons, a commander of Angels, Demons and Dragons speaks of the Dragons. */
        String why(List<Kind> kinds) {
            for (Kind k : kinds) if (k.tribe() != null && wants.tribes.size() > 1 && wants.tribes.containsAll(BuilderPool.both(k.tribe()))) return CommanderPick.sentence(c, k.tribe());
            return why();
        }
        /** How well the typed name is this one's: 0 = not at all. A whole word first, then the start of the name, of a word, any part. */
        double called(String t) {
            if (t.isEmpty()) return 0;
            if ((key + " ").startsWith(t + " ")) return 3.4;
            if ((" " + key + " ").contains(" " + t + " ")) return 3;
            if (key.startsWith(t)) return 2.6;
            if ((" " + key).contains(" " + t)) return 2.3;
            return key.contains(t) || t.length() >= 5 && key.replace(" ", "").contains(t.replace(" ", "")) ? 2 : 0;
        }
        /** "krenco", "shelodred": one wrong letter, two in a long word. */
        boolean nearly(String t) {
            if (t.length() < 4) return false;
            int may = t.length() < 7 ? 1 : 2;
            for (int i = 0; i >= 0 && i < key.length(); i = key.indexOf(' ', i) + 1) {
                for (int d = -1; d <= 1; d++) if (CardLookup.distance(t, key.substring(i, Math.min(key.length(), i + t.length() + d))) <= may) return true;
                if (key.indexOf(' ', i) < 0) break;
            }
            return false;
        }
        double fit(Kind k) {
            if (k.tribe() != null) return CommanderPick.fit(c, wants, k.style(), k.tribe());
            if (k.style().id().equals(OptimizerStyles.TRIBAL)) return wants.tribes.isEmpty() ? 0 : 1;
            return fits[BuilderStyles.ALL.indexOf(k.style())];
        }
        boolean suits(Kind k) { return fit(k) >= ENOUGH; }
    }
    private static final double ENOUGH = 0.3;
    private static List<Lead> all;

    static synchronized List<Lead> all() {
        if (all == null) {
            List<Lead> l = new ArrayList<>();
            for (BuilderPool.Card c : BuilderPool.cards()) if (!c.land() && DeckFormat.Commander.isLegalCommander(c.rules) && !c.rules.canBeBackground()) l.add(new Lead(c));
            all = List.copyOf(l);
        }
        return all;
    }

    /** "lifegain", "type:Vampire" (or "Vampires"). */
    static Kind kind(String id) {
        String t = id.trim();
        if (!t.regionMatches(true, 0, "type:", 0, 5)) {
            OptimizerStyles.Style s = BuilderStyles.byId(t);
            if (s != null) return new Kind(s, null);
        } else t = t.substring(5).trim();
        String type = DeckBuilder.type(t);
        if (type == null) throw new DeckBuilder.Cant("I don't know the plan or creature type \"" + t + "\".");
        return new Kind(OptimizerStyles.byId(OptimizerStyles.TRIBAL), type);
    }

    /** The plans of a request: style + style2 + tribe as in every other call. */
    static List<Kind> kinds(DeckBuilder.Req q) {
        Map<String, Kind> l = new LinkedHashMap<>();
        if (q.tribe != null && !q.tribe.isBlank()) { Kind k = kind("type:" + q.tribe); l.put(k.id(), k); }
        for (String s : new String[] { q.style, q.style2 }) if (s != null && !(s.equals(OptimizerStyles.TRIBAL) && !l.isEmpty())) { Kind k = kind(s); l.putIfAbsent(k.id(), k); }
        return new ArrayList<>(l.values());
    }

    /** The colours exactly; when no commander has exactly these, all that have them and more. */
    private static List<Lead> coloured(List<Lead> l, int want, boolean[] exact) {
        exact[0] = true;
        if (want < 0) return l;
        List<Lead> e = l.stream().filter(x -> x.c.mask == want).toList();
        if (!e.isEmpty() || want == 0) return e;
        exact[0] = false;
        return l.stream().filter(x -> (want & ~x.c.mask) == 0).toList();
    }

    /** The commander's name, a creature type or a plan: "vamp", "life drain", "steal". */
    private static java.util.function.Predicate<Lead> says(String text) {
        String t = text.toLowerCase(Locale.ROOT).trim(), type = DeckBuilder.type(t);
        List<Kind> k = new ArrayList<>();
        if (type != null) k.add(new Kind(OptimizerStyles.byId(OptimizerStyles.TRIBAL), type));
        if (t.length() >= 3) for (OptimizerStyles.Style s : BuilderStyles.ALL) {
            BuilderStyles.Plain p = BuilderStyles.plain(s);
            if (!s.id().equals(OptimizerStyles.TRIBAL) && (" " + p.name() + " " + p.known() + " " + p.words() + " " + s.label()).toLowerCase(Locale.ROOT).contains(" " + t)) k.add(new Kind(s, null));
        }
        String name = CardLookup.key(text);
        return x -> x.called(name) > 0 || k.stream().anyMatch(x::suits);
    }

    /** colours as in suggest; mine = start with the decks the player's own cards fill best. */
    static JsonObject list(DeckBuilder.Req q, String colours, boolean easy, String text, boolean mine, int page, int size) { return list(q, colours, easy, text, mine, false, page, size); }

    /** have = only commanders the player owns. */
    static JsonObject list(DeckBuilder.Req q, String colours, boolean easy, String text, boolean mine, boolean have, int page, int size) {
        List<Kind> kinds = kinds(q);
        int want = CommanderPick.mask(colours);
        java.util.Set<String> never = new java.util.HashSet<>();
        for (String x : q.never) never.add(BuilderPool.key(x));
        java.util.function.Predicate<Lead> words = text == null ? x -> true : says(text);
        List<Lead> base = all().stream().filter(x -> (!have || q.owned != null && q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0) && (!easy || x.easy >= 0.6) && !never.contains(BuilderPool.key(x.c.name)) && words.test(x)).toList();
        boolean near = false;
        if (text != null && base.isEmpty()) {   // a name with a slip of the finger
            String n = CardLookup.key(text);
            base = all().stream().filter(x -> x.nearly(n) && (!have || q.owned != null && q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0) && (!easy || x.easy >= 0.6) && !never.contains(BuilderPool.key(x.c.name))).toList();
            near = !base.isEmpty();
        }
        List<Lead> fits = base.stream().filter(x -> kinds.stream().allMatch(x::suits)).toList();
        boolean[] exact = new boolean[1];
        List<Lead> l = coloured(fits, want, exact);
        boolean own = q.owned != null && !q.owned.isEmpty();
        Yours yours = own ? Yours.of(q) : null;
        Map<Lead, Double> v = new HashMap<>();
        Map<Lead, Integer> has = new HashMap<>();
        String t = text == null ? "" : CardLookup.key(text);
        for (Lead x : l) {
            double s = 0.12 * Math.min(1, 1.15 * x.c.pop) + 0.22 * x.fame;   // what many people play, as a commander above all
            for (Kind k : kinds) s += 0.4 * x.fit(k);
            if (kinds.size() == 2) s += 0.3 * Math.min(x.fit(kinds.get(0)), x.fit(kinds.get(1)));   // both, rather than one of them a lot
            if (!t.isEmpty()) { double n = x.called(t); s += n; if (n > 0 || near) s += 0.9 * x.fame; }   // "krenko" = Krenko, Mob Boss: the one most people mean
            if (own) { has.put(x, yours.have(x, kinds)); if (mine) s = has.get(x) / 8.0 + (q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0 ? 1 : 0) + 0.3 * s; }
            v.put(x, s);
        }
        List<Lead> order = new ArrayList<>(l);
        order.sort(Comparator.comparingDouble((Lead x) -> -v.get(x)).thenComparing(x -> x.c.name));
        if (own && mine) {   // the best one of every colour first, then the second best of every colour ...: no wall of near twins
            Map<Integer, Integer> n = new HashMap<>();
            Map<Lead, Integer> round = new HashMap<>();
            for (Lead x : order) round.put(x, n.merge(x.c.mask, 1, Integer::sum));
            order.sort(Comparator.comparingInt((Lead x) -> round.get(x)).thenComparingDouble(x -> -v.get(x)).thenComparing(x -> x.c.name));
        }
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("total", order.size());
        o.addProperty("exact", exact[0]);
        if (near) o.addProperty("near", true);
        if (own) o.addProperty("mine", all().stream().filter(x -> q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0).count());   // commanders the player owns
        o.addProperty("page", page);
        o.addProperty("pages", (order.size() + size - 1) / size);
        JsonArray a = new JsonArray();
        for (Lead x : order.subList(Math.min(order.size(), page * size), Math.min(order.size(), (page + 1) * size))) {
            JsonObject y = new JsonObject();
            y.addProperty("name", x.c.name);
            y.addProperty("colours", BuilderAnswer.letters(x.c.mask));
            y.addProperty("cost", x.c.info.printed());
            y.addProperty("why", x.why(kinds));
            y.addProperty("easy", x.easy >= 0.6);
            BuilderPage.facts(y, x.c);
            if (own) {
                y.addProperty("owned", q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0);
                y.add("yours", yours.tell(x, kinds, has.get(x)));
                if (q.mine != null && q.owned.getOrDefault(BuilderPool.key(x.c.name), 0) > 0) {   // the version the player has, and where it lies
                    q.mine.tell(y, x.c, 1, Double.NaN);
                    y.addProperty("mark", q.mine.onlyInDecks(x.c) ? "deck" : "yours");
                }
            }
            OptimizerPrices.Quote p = OptimizerPrices.quote(x.c.name);
            if (p != null && p.usd() != null) y.addProperty("price", p.usd());
            a.add(y);
        }
        o.add("commanders", a);
        // how many would be left with each colour button pressed (or let go), and with each second plan
        JsonObject next = new JsonObject();
        for (int i = 0; i < 6; i++) {
            int m = i == 5 ? want == 0 ? -1 : 0 : want <= 0 ? 1 << i : (want ^ 1 << i) == 0 ? -1 : want ^ 1 << i;
            boolean[] e = new boolean[1];
            List<Lead> n = coloured(fits, m, e);
            next.addProperty(String.valueOf("WUBRGC".charAt(i)), e[0] ? n.size() : 0);
        }
        o.add("next", next);
        if (kinds.size() < 2) {
            List<Lead> in = coloured(base, want, new boolean[1]).stream().filter(x -> kinds.stream().allMatch(x::suits)).toList();
            JsonObject also = new JsonObject();
            for (int i = 0; i < BuilderStyles.ALL.size(); i++) {
                Kind k = new Kind(BuilderStyles.ALL.get(i), null);
                if (kinds.stream().anyMatch(z -> z.style() == k.style())) continue;
                also.addProperty(k.id(), in.stream().filter(x -> x.suits(k)).count());
            }
            o.add("also", also);
        }
        return o;
    }

    // ------------------------------------------------------------------ how much of its deck the player owns

    /**
     * "89 of 99 are yours" without building the deck: how many good cards for it there are among the player's own (a quick count, marked
     * exact:false); a deck that was really built puts the exact number in its place (put).
     */
    static final class Yours {
        private static volatile Yours last;
        private final Map<String, Integer> owned;
        private final BitSet mine = new BitSet();
        private final Map<String, Integer> exact = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<String, Integer> guessed = new java.util.concurrent.ConcurrentHashMap<>();
        private final Map<Integer, BitSet> byMask = new java.util.concurrent.ConcurrentHashMap<>();

        private Yours(Map<String, Integer> owned) {
            this.owned = owned;
            for (BuilderPool.Card c : BuilderPool.cards()) if (owned.getOrDefault(BuilderPool.key(c.name), 0) > 0) mine.set(c.id);
        }

        /** The same cards as last time: the numbers found since are kept. */
        static Yours of(DeckBuilder.Req q) {
            Yours y = last;
            if (y == null || y.owned != q.owned && !y.owned.equals(q.owned)) last = y = new Yours(q.owned);
            return y;
        }

        private static String id(BuilderPool.Card c, List<Kind> kinds) { StringBuilder b = new StringBuilder(c.name); for (Kind k : kinds) b.append('|').append(k.id()); return b.toString(); }

        void put(BuilderPool.Card c, List<Kind> kinds, int have) { exact.put(id(c, kinds), have); }
        Integer known(BuilderPool.Card c, List<Kind> kinds) { return exact.get(id(c, kinds)); }
        int have(Lead x, List<Kind> kinds) { Integer n = known(x.c, kinds); return n != null ? n : guessed.computeIfAbsent(id(x.c, kinds), k -> guess(x, kinds)); }

        JsonObject tell(Lead x, List<Kind> kinds, int have) {
            JsonObject o = new JsonObject();
            o.addProperty("have", have);
            o.addProperty("of", 99);
            o.addProperty("exact", known(x.c, kinds) != null);
            return o;
        }

        /** What the count is made of: the player's good cards for the plan, and for mana, cards and answers. */
        double[] parts(Lead x, List<Kind> kinds) {
            List<BuilderPool.Card> all = BuilderPool.cards();
            BitSet can = byMask.computeIfAbsent(x.c.mask, m -> { BitSet b = new BitSet(); for (int i = mine.nextSetBit(0); i >= 0; i = mine.nextSetBit(i + 1)) if ((all.get(i).mask & ~m) == 0 && !all.get(i).basic) b.set(i); return b; });
            BitSet plan = new BitSet();
            if (kinds.isEmpty()) {
                int best = -1;
                for (int i = 0; i < x.fits.length; i++) if (x.fits[i] > (best < 0 ? ENOUGH : x.fits[best]) && !BuilderStyles.ALL.get(i).id().equals(OptimizerStyles.GOOD)) best = i;
                if (best >= 0) plan.or(BuilderPool.onPlan(BuilderStyles.ALL.get(best), null, Set.of()));
            }
            for (Kind k : kinds) plan.or(BuilderPool.onPlan(k.style(), k.tribe(), Set.of()));
            for (int i = 0; i < x.wants.features.size() && i < 4; i++) plan.or(x.wants.features.get(i).hits());
            for (String t : x.wants.tribes) plan.or(BuilderPool.tribe(t));
            double fun = 0, ramp = 0, draw = 0, answers = 0;
            for (int i = can.nextSetBit(0); i >= 0; i = can.nextSetBit(i + 1)) {
                BuilderPool.Card c = all.get(i);
                double good = Math.min(1, 0.25 + 2 * c.pop);
                if (c.land()) continue;
                switch (c.pile()) {
                    case "ramp" -> ramp += good;
                    case "draw" -> draw += good;
                    case "removal", "wipes", "protection" -> answers += good;
                    default -> { if (plan.get(i)) fun += good; }
                }
            }
            return new double[] { fun, ramp, draw, answers };
        }

        private int guess(Lead x, List<Kind> kinds) {
            double[] p = parts(x, kinds);
            int more = Math.max(1, Integer.bitCount(x.c.mask)) - 1;   // colours besides the first: fewer basic lands
            double v = 33 + 10 * full(p[0], 60) + 9 * full(p[1], 25) + 24 * full(p[2], 40) + 5 * full(p[3], 25) - 10 * more;
            return (int) Math.max(0, Math.min(99, Math.round(v)));
        }
        /** Fitted to 200 decks really built from two collections (400 and 3,000 cards): off by 7 of 99 on average, the order is right. */
        private static double full(double have, double much) { return 1 - Math.exp(-have / much); }
    }
}
