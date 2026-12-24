// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.*;

import com.google.common.eventbus.Subscribe;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import forge.ai.ComputerUtilCard;
import forge.ai.SmartCasts;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameType;
import forge.game.card.Card;
import forge.game.event.*;
import forge.game.player.Player;
import forge.game.zone.ZoneType;
import forge.item.PaperCard;

/**
 * What the AI does with the cards marked AI:RemoveDeck:All when it ignores the mark: every card on the same few boards, all seats
 * played by the AI. Each board is played twice from the same seed: with the card's mark (it stays in the hand) and without.
 *
 *   java ... mtgar.bridge.AiCastScreen <out.jsonl> <names.txt> <minutes> [boards, default even,behind,ahead,bare] [seeds, default 1]
 *
 * One line per card and board: every cast and activation with its targets and what it changed on both sides (value of the permanents,
 * cards in hand, life), and the value of the table at the end of both games. Lines already in the file are skipped.
 */
public class AiCastScreen {
    static final String[] NAMES = { "Ai", "Rival", "Third" };
    static final int TURNS = Integer.getInteger("screen.turns", 7);

    static volatile Watch watch;

    public static void main(String[] a) throws Exception {
        Path out = Path.of(a[0]);
        List<String> names = Files.readAllLines(Path.of(a[1]));
        long end = System.currentTimeMillis() + (long) (Double.parseDouble(a[2]) * 60_000);
        String[] boards = (a.length > 3 ? a[3] : "even,behind,ahead,bare").split(",");
        int seeds = a.length > 4 ? Integer.parseInt(a[4]) : 1;
        Set<String> done = new HashSet<>();
        if (Files.exists(out)) for (String l : Files.readAllLines(out)) {
            JsonObject o = JsonParser.parseString(l).getAsJsonObject();
            done.add(o.get("card").getAsString() + "|" + o.get("board").getAsString() + "|" + o.get("seed").getAsInt());
        }
        LiveGame.initForge();
        SmartCasts.test = (p, name) -> {
            Watch w = watch;
            if (w == null) return false;
            w.see(p.getGame());
            w.snap();
            return w.free && name.equals(w.card) && NAMES[0].equals(p.getName());
        };
        forge.ai.SmartAi.test = (p, piece) -> {   // only to find the game; everything answers as in the app
            Watch w = watch;
            if (w != null) w.see(p.getGame());
            return !"target".equals(piece) && !"blocktrade".equals(piece);
        };
        int n = 0;
        try (PrintWriter w = new PrintWriter(Files.newBufferedWriter(out, StandardOpenOption.CREATE, StandardOpenOption.APPEND), true)) {
            for (String name : names) for (String b : boards) for (int s = 0; s < seeds; s++) {
                if (name.isBlank() || done.contains(name + "|" + b + "|" + s)) continue;
                if (System.currentTimeMillis() > end) { System.out.println("TIME UP after " + n + " at " + name); System.exit(0); }
                w.println(one(name, b, s));
                n++;
            }
        }
        System.out.println("ALL DONE " + n);
        System.exit(0);
    }

    static JsonObject one(String name, String board, int seed) {
        JsonObject o = new JsonObject();
        o.addProperty("card", name);
        o.addProperty("board", board);
        o.addProperty("seed", seed);
        PaperCard pc = forge.model.FModel.getMagicDb().getCommonCards().getCard(name);
        if (pc == null) { o.addProperty("error", "no such card"); return o; }
        List<String> lines = lines(pc, board, seed);
        for (boolean free : new boolean[] { false, true }) {
            Watch w = watch = new Watch(name, free);
            long t0 = System.nanoTime();
            String k = free ? "new" : "old";
            try {
                List<LiveGame.Seat> s = new ArrayList<>();
                int seats = "even".equals(board) || "behind".equals(board) ? 3 : 2;
                for (int i = 0; i < seats; i++) s.add(LiveGame.Seat.ai(NAMES[i], deck()));
                JsonObject r = LiveGame.play(null, s, 700L + seed, lines, GameType.Constructed, TURNS, 40, Shortcuts.Options.OFF, AiStyles.Setup.NONE);
                o.add(k + "Winner", r.get("winner"));
                if (r.has("timedOut")) o.addProperty(k + "TimedOut", true);
                if (r.has("stoppedBy")) o.add(k + "StoppedBy", r.get("stoppedBy"));
            } catch (Throwable e) {
                o.addProperty(k + "Error", String.valueOf(e));
            }
            o.addProperty(k + "Ms", (System.nanoTime() - t0) / 1_000_000);
            w.close();
            o.addProperty(k + "End", w.end());
            if (free) o.add("uses", w.uses);
            o.addProperty(free ? "useCount" : "oldCount", w.count);   // the counterspells and lands are used with the mark too
            o.addProperty(free ? "left" : "oldLeft", w.left());
            watch = null;
        }
        return o;
    }

    static Deck deck() {
        Deck d = new Deck("screen");
        d.getMain().add("Wastes", null, 60);
        return d;
    }

    // ------------------------------------------------------------------ the boards

    static final String[] BASIC = { "Plains", "Island", "Swamp", "Mountain", "Forest" };

    static List<String> lines(PaperCard pc, String board, int seed) {
        List<String> colors = new ArrayList<>();
        for (int i = 0; i < 5; i++) if ((pc.getRules().getColorIdentity().getColor() & forge.card.MagicColor.WUBRG[i]) != 0) colors.add(BASIC[i]);
        if (colors.isEmpty()) colors.addAll(List.of("Swamp", "Mountain"));
        int cmc = pc.getRules().getManaCost().getCMC(), lands = Math.max(6, Math.min(12, cmc + 2));
        StringBuilder own = new StringBuilder();
        for (int i = 0; i < lands; i++) own.append(i == 0 ? "" : ";").append(colors.get(i % colors.size()));
        String land = colors.get(0), all = "Plains;Island;Swamp;Mountain;Forest;Plains;Island;Swamp";
        // the deck: creatures anybody can cast, removal, lands of its colours; each seed deals another order
        List<String> lib = new ArrayList<>();
        for (int i = 0; i < 3; i++) lib.addAll(List.of("Juggernaut", "Steel Hellkite", land, "Filigree Familiar", "Wurmcoil Engine", land, "Sol Ring", "Pilgrim's Eye", land, "Mind Stone", "Solemn Simulacrum"));
        Collections.shuffle(lib, new Random(31L * seed + 7));
        List<String> rival = new ArrayList<>();
        for (int i = 0; i < 3; i++) rival.addAll(List.of("Serra Angel", "Murder", "Forest", "Divination", "Hill Giant", "Swamp", "Colossal Dreadmaw", "Lightning Strike", "Island", "Wind Drake"));
        Collections.shuffle(rival, new Random(17L * seed + 3));
        boolean isLand = pc.getRules().getType().isLand();
        String hand = pc.getName(), fine = ";Pilgrim's Eye;" + land;
        List<String> kin = kin(pc);   // a card about Goblins gets Goblins
        if (!kin.isEmpty()) { own.append(";").append(kin.get(0)); for (int i = 0; i < 6; i++) lib.add(1 + 4 * i, kin.get(i % kin.size())); }
        List<String> l = new ArrayList<>(List.of("turn=1", "activeplayer=p0", "activephase=MAIN1", "removesummoningsickness=true",
                "p0library=" + String.join(";", lib), "p1library=" + String.join(";", rival)));
        String grave = "Solemn Simulacrum;Steel Hellkite;Sol Ring;Divination;Wurmcoil Engine";
        switch (board) {
            case "even" -> l.addAll(List.of("p0life=25", "p1life=25", "p2life=25", "p0hand=" + hand + fine,
                    "p0battlefield=" + own + ";Juggernaut;Myr Retriever;Hill Giant;Mind Stone", "p0graveyard=" + grave,
                    "p1hand=Serra Angel;Murder;Divination", "p1battlefield=" + all + ";Serra Angel;Hill Giant;Honor of the Pure;Sol Ring", "p1graveyard=Colossal Dreadmaw;Murder",
                    "p2hand=Colossal Dreadmaw;Lightning Strike", "p2battlefield=" + all + ";Colossal Dreadmaw;Wind Drake;Mind Stone", "p2graveyard=Hill Giant",
                    "p2library=" + String.join(";", rival)));
            case "behind" -> l.addAll(List.of("p0life=14", "p1life=30", "p2life=30", "p0hand=" + hand + fine,
                    "p0battlefield=" + own + ";Hill Giant", "p0graveyard=" + grave,
                    "p1hand=Serra Angel;Murder", "p1battlefield=" + all + ";Serra Angel;Colossal Dreadmaw;Hill Giant;Sol Ring", "p1graveyard=Colossal Dreadmaw",
                    "p2hand=Divination", "p2battlefield=" + all + ";Colossal Dreadmaw;Serra Angel;Honor of the Pure",
                    "p2library=" + String.join(";", rival)));
            case "ahead" -> l.addAll(List.of("p0life=30", "p1life=20", "p0hand=" + hand + fine,
                    "p0battlefield=" + own + ";Wurmcoil Engine;Steel Hellkite;Juggernaut;Myr Retriever;Swiftfoot Boots", "p0graveyard=" + grave,
                    "p1hand=Serra Angel;Lightning Strike", "p1battlefield=" + all + ";Hill Giant", "p1graveyard=Colossal Dreadmaw"));
            case "bare" -> l.addAll(List.of("p0life=20", "p1life=20", "p0hand=" + hand + ";" + land, "p0battlefield=" + own,
                    "p1hand=Hill Giant", "p1battlefield=Mountain;Mountain;Forest"));
            default -> throw new IllegalArgumentException(board);
        }
        return l;
    }

    private static final Map<String, List<String>> KIN = new HashMap<>();

    /** Up to three plain creatures of the first creature type the card's rules name (not its own type line), cheapest first. */
    static List<String> kin(PaperCard pc) {
        String text = pc.getRules().getOracleText() == null ? "" : pc.getRules().getOracleText();
        String type = null;
        int at = Integer.MAX_VALUE;
        for (String t : forge.card.CardType.getAllCreatureTypes()) {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("\\b" + java.util.regex.Pattern.quote(t) + "s?\\b").matcher(text.replace(pc.getName(), "~"));
            if (m.find() && m.start() < at) { at = m.start(); type = t; }
        }
        if (type == null) return List.of();
        String want = type;
        return KIN.computeIfAbsent(want, k -> {
            List<PaperCard> all = new ArrayList<>();
            for (PaperCard c : forge.model.FModel.getMagicDb().getCommonCards().getUniqueCards())
                if (c.getRules().getType().isCreature() && c.getRules().getType().hasCreatureType(k) && !c.getRules().getAiHints().getRemAIDecks()
                        && c.getRules().getManaCost().getCMC() > 0 && c.getRules().getManaCost().getCMC() <= 4) all.add(c);
            all.sort(Comparator.comparingInt((PaperCard c) -> c.getRules().getOracleText() == null ? 0 : c.getRules().getOracleText().length()).thenComparing(PaperCard::getName));
            return all.stream().limit(3).map(PaperCard::getName).toList();
        });
    }

    // ------------------------------------------------------------------ what it did

    public static final class Watch {
        final String card;
        final boolean free;
        final JsonArray uses = new JsonArray();
        int count;
        private Game game;
        private int[] before = new int[6], last = new int[6];
        private JsonObject open;

        Watch(String card, boolean free) { this.card = card; this.free = free; }

        synchronized void see(Game g) {
            if (game != null || g == null) return;
            game = g;
            g.subscribeToEvents(this);
        }

        private Player ai() { return game == null ? null : game.getRegisteredPlayers().get(0); }

        /** own permanents, own hand, own life, the others' permanents, hands, lives. */
        private int[] value() {
            int[] v = new int[6];
            Player me = ai();
            for (Player p : game.getRegisteredPlayers()) {
                int at = p == me ? 0 : 3;
                v[at + 2] += p.getLife();
                if (p.hasLost()) { v[at] -= 2000; continue; }
                for (Card c : p.getCardsIn(ZoneType.Battlefield)) v[at] += c.isCreature() ? ComputerUtilCard.evaluateCreature(c) / 2 : c.isLand() ? 40 : 25 + c.getCMC() * 15;
                v[at + 1] += p.getCardsIn(ZoneType.Hand).size();
            }
            return v;
        }

        /** Before the AI chooses something: what the table looks like, costs not paid yet. */
        synchronized void snap() {
            if (game == null || game.getStack().isEmpty() && open != null) finish();
            if (game != null) last = value();
        }

        private void finish() {
            if (open == null) return;
            int[] now = value();
            JsonArray d = new JsonArray();
            for (int i = 0; i < 6; i++) d.add(now[i] - before[i]);
            open.add("change", d);
            open = null;
        }

        @Subscribe public synchronized void cast(GameEventSpellAbilityCast e) {
            Card host = e.sa() == null || e.sa().getHostCard() == null ? null : game.findByView(e.sa().getHostCard());
            if (host == null || e.si() == null || e.si().getActivatingPlayer() == null || !NAMES[0].equals(e.si().getActivatingPlayer().getName())) return;
            if (!card.equals(host.getName()) && (host.getRules() == null || !card.equals(host.getRules().getName()))) return;
            count++;
            if (uses.size() >= 14) return;
            if (open == null) before = last;
            JsonObject u = new JsonObject();
            u.addProperty("when", "t" + game.getPhaseHandler().getTurn() + " " + game.getPhaseHandler().getPhase() + (game.getPhaseHandler().getPlayerTurn() == ai() ? " own" : " other"));
            String text = e.si().getText();
            u.addProperty("what", text == null ? "" : text.length() > 260 ? text.substring(0, 260) : text);
            if (e.targetDescription() != null && !e.targetDescription().isEmpty()) u.addProperty("at", e.targetDescription());
            if (e.si().isTrigger()) u.addProperty("trigger", true);
            uses.add(u);
            open = u;
        }

        @Subscribe public synchronized void phase(GameEventTurnPhase e) { if (open != null && game.getStack().isEmpty()) finish(); }

        synchronized void close() { try { if (game != null) finish(); } catch (RuntimeException e) { /* the last use has no change then */ } }

        /** The table for the AI at the end: its own side against the average of the others. */
        int end() {
            if (game == null) return 0;
            int[] v = value();
            int others = game.getRegisteredPlayers().size() - 1;
            return v[0] + 60 * v[1] + 5 * v[2] - (v[3] + 60 * v[4] + 5 * v[5]) / others;
        }

        String left() {
            if (game == null) return "";
            for (ZoneType z : List.of(ZoneType.Hand, ZoneType.Battlefield, ZoneType.Graveyard, ZoneType.Exile))
                for (Card c : ai().getCardsIn(z)) if (card.equals(c.getName()) || c.getRules() != null && card.equals(c.getRules().getName())) return z.toString();
            return "gone";
        }
    }
}
