// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import forge.ai.AiAttackController;
import forge.ai.ComputerUtil;
import forge.ai.LobbyPlayerAi;
import forge.ai.PlayerControllerAi;
import forge.ai.simulation.FlatMonteCarloPicker;
import forge.ai.simulation.GameCopier;
import forge.ai.simulation.GameSimulator;
import forge.card.CardStateName;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameEndReason;
import forge.game.GameEntity;
import forge.game.GameRules;
import forge.game.GameStage;
import forge.game.GameType;
import forge.game.Match;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.phase.PhaseHandler;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;
import forge.model.FModel;

/**
 * Dec 26, 2026: situations found by RageOfAbyss (GPL-3.0 work on the look-ahead and the AI), rebuilt as our own small boards. Players
 * are AI seats of a game that is only laid out, never started; nothing here needs a table.
 *   aiTwoFacedLand     a land with a land on both sides: the side whose colour the hand needs, and look-ahead plays that same side
 *   aiCopyStack        what is on the stack is in the copy, however it was cast; somebody leaving the copied game doesn't break it
 *   aiCopyTurnEnd      a copied game that ends while its turn is ending goes no further
 *   aiNextRival        three players: look-ahead plays the turn of the one who is next
 *   aiCounterBelow     the lethal spell is countered, not the harmless one on top of it
 *   aiMustAttackWhom   a token that must attack one player attacks that one, and look-ahead compares only attacks that are allowed
 *   aiDoublePower      "double its power" is worth what the creature's power is
 *   aiTypeOfTokens     the creature type its token makers make, when no creature card has any of the types
 *   aiStealsBest       from several permanents it takes the best one
 */
final class AiCopyTests {
    private AiCopyTests() {}

    static final String[] TESTS = { "aiTwoFacedLand", "aiCopyStack", "aiCopyTurnEnd", "aiNextRival", "aiMustAttackWhom", "aiCounterBelow", "aiDoublePower", "aiTypeOfTokens", "aiStealsBest", "aiCopyFreeCast", "aiPhasedOutReturns", "aiCommanderLastHit", "aiSecondTarget" };

    static void run(String name) throws Exception {
        switch (name) {
            case "aiTwoFacedLand" -> twoFacedLand();
            case "aiCopyStack" -> copyStack();
            case "aiCopyTurnEnd" -> copyTurnEnd();
            case "aiNextRival" -> nextRival();
            case "aiCounterBelow" -> counterBelow();
            case "aiMustAttackWhom" -> mustAttackWhom();
            case "aiDoublePower" -> doublePower();
            case "aiTypeOfTokens" -> typeOfTokens();
            case "aiStealsBest" -> stealsBest();
            case "aiCopyFreeCast" -> copyFreeCast();
            case "aiPhasedOutReturns" -> phasedOutReturns();
            case "aiCommanderLastHit" -> commanderLastHit();
            case "aiSecondTarget" -> secondTarget();
            default -> throw new IllegalArgumentException(name);
        }
    }

    // ---- a small game between AI seats

    private static Game game(int players, PhaseType phase, int active, GameType... variant) {
        List<RegisteredPlayer> seats = new ArrayList<>();
        for (int i = 0; i < players; i++) seats.add(new RegisteredPlayer(new Deck()).setPlayer(new LobbyPlayerAi("P" + i, null)));
        GameRules rules = new GameRules(GameType.Constructed);
        for (GameType v : variant) rules.addAppliedVariant(v);
        Game g = new Game(seats, rules, new Match(rules, seats, "Test"));
        g.setAge(GameStage.Play);
        g.AI_TIMEOUT = 20;
        for (Player p : g.getPlayers()) for (int i = 0; i < 12; i++) put("Runeclaw Bear", p, ZoneType.Library);
        g.setStartingPlayer(g.getPlayers().get(active));
        g.getPhaseHandler().devModeSet(phase, g.getPlayers().get(active));
        g.getPhaseHandler().onStackResolved();
        return g;
    }

    private static Card put(String name, Player p, ZoneType zone) {
        Card c = Card.fromPaperCard(FModel.getMagicDb().getCommonCards().getCard(name), p);
        c.setGameTimestamp(p.getGame().getNextTimestamp());
        p.getZone(zone).add(c);
        if (zone == ZoneType.Battlefield) c.setSickness(false);
        return c;
    }

    private static Card[] lands(String name, int n, Player p) {
        Card[] all = new Card[n];
        for (int i = 0; i < n; i++) all[i] = put(name, p, ZoneType.Battlefield);
        return all;
    }

    private static void settle(Game g) { g.getAction().checkStateEffects(true); }

    private static SpellAbility spell(Card c, Player by) {
        SpellAbility sa = c.getAllPossibleAbilities(by, true).stream().filter(SpellAbility::isSpell).findFirst().orElseThrow();
        sa.setActivatingPlayer(by);
        return sa;
    }

    private static boolean cast(SpellAbility sa) { return ComputerUtil.handlePlayingSpellAbility(sa.getActivatingPlayer(), sa, null); }

    private static Method hidden(Class<?> c, String name) {
        Method m = Arrays.stream(c.getDeclaredMethods()).filter(x -> x.getName().equals(name)).findFirst().orElseThrow();
        m.setAccessible(true);
        return m;
    }

    /** One situation: an exception is a wrong answer, not the end of the test. */
    private interface Ask { Object get() throws Exception; }
    private static void is(AiChoiceTests.Findings f, Object wanted, Ask ask, String what) {
        Object got;
        try { got = ask.get(); } catch (Throwable t) {
            Throwable c = t; while (c.getCause() != null) c = c.getCause();
            got = c.toString() + (c.getStackTrace().length > 0 ? " at " + c.getStackTrace()[0] : "");
        }
        f.check(String.valueOf(wanted).equals(String.valueOf(got)), what + ": " + got);
    }

    // ---- the situations

    private static void twoFacedLand() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String[][] hands = { { "Opt", "Tidechannel Pathway" }, { "Llanowar Elves", "Barkchannel Pathway" } };
        for (String[] h : hands) {
            Game g = game(2, PhaseType.MAIN2, 0);
            Player ai = g.getPlayers().get(0);
            Card land = put("Barkchannel Pathway", ai, ZoneType.Hand);
            put(h[0], ai, ZoneType.Hand);
            settle(g);
            is(f, h[1], () -> {
                List<SpellAbility> play = ((PlayerControllerAi) ai.getController()).getAi().chooseSpellAbilityToPlay();
                return play == null || play.isEmpty() ? "nothing" : play.get(0).getCardState().getName();
            }, "with " + h[0] + " in hand it plays " + h[1]);
            SpellAbility side = land.getAllPossibleAbilities(ai, true).stream().filter(s -> s.isLandAbility() && s.getCardState().getName().equals(h[1])).findFirst().orElseThrow();
            is(f, h[1], () -> {
                GameSimulator sim = GameSimulator.forRollout(g, ai, false);
                return sim.applySpellAbility(side) ? sim.getSimulatedGameState().findById(land.getId()).getName() : "not played";
            }, "look-ahead plays the side it was asked to");
        }
        Game g = game(2, PhaseType.MAIN1, 0);
        Player ai = g.getPlayers().get(0);
        Card both = put("Bala Ged Recovery", ai, ZoneType.Hand);
        settle(g);
        SpellAbility back = both.getAllPossibleAbilities(ai, true).stream().filter(SpellAbility::isLandAbility).findFirst().orElseThrow();
        is(f, "Bala Ged Sanctuary, a land", () -> {
            GameSimulator sim = GameSimulator.forRollout(g, ai, false);
            if (!sim.applySpellAbility(back)) return "not played";
            Card c = sim.getSimulatedGameState().findById(both.getId());
            return c.getName() + (c.isLand() && c.isInPlay() ? ", a land" : ", not a land");
        }, "look-ahead plays the land side of a spell");
        f.done();
    }

    private static void copyStack() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String[][] ways = {
            { "Counted from the graveyard with Gisa and Geralf", "Loyal Subordinate" }, { "from the command zone", "Isamaru, Hound of Konda" },
            { "flashback", "Think Twice" }, { "from the hand", "Loyal Subordinate" } };
        for (int i = 0; i < ways.length; i++) {
            Game g = i == 1 ? game(3, PhaseType.MAIN1, 0, GameType.Commander) : game(3, PhaseType.MAIN1, 0);
            Player me = g.getPlayers().get(0), rival = g.getPlayers().get(1);
            Card c;
            if (i == 0) { put("Gisa and Geralf", me, ZoneType.Battlefield); lands("Swamp", 3, me); c = put(ways[i][1], me, ZoneType.Graveyard); }
            else if (i == 1) { lands("Plains", 1, me); c = put(ways[i][1], me, ZoneType.Command); me.addCommander(c); }
            else if (i == 2) { lands("Island", 3, me); c = put(ways[i][1], me, ZoneType.Graveyard); }
            else { lands("Swamp", 3, me); c = put(ways[i][1], me, ZoneType.Hand); }
            lands("Island", 2, rival);
            Card counter = put("Counterspell", rival, ZoneType.Hand);
            settle(g);
            is(f, "on the stack, countered", () -> {
                if (!cast(spell(c, me))) return "not cast";
                SpellAbility top = g.getStack().peekAbility();
                Game copy = new GameCopier(g).withStack(true).makeCopy();
                if (copy.getStack().isEmpty()) return "missing from the copy: " + top.getDescription();
                SpellAbility no = spell(counter, rival);
                no.getTargets().add(top);
                GameSimulator sim = GameSimulator.forRollout(g, rival, true);
                if (!sim.applySpellAbility(no)) return "on the stack, can't be countered";
                Card gone = sim.getSimulatedGameState().findById(c.getId());
                return gone != null && gone.isInPlay() ? "on the stack, not countered" : "on the stack, countered";
            }, ways[i][1] + ", cast " + ways[i][0]);
        }
        Game g = game(3, PhaseType.MAIN1, 0);
        Player me = g.getPlayers().get(0);
        lands("Island", 1, me);
        Card opt = put("Opt", me, ZoneType.Hand);
        settle(g);
        is(f, "Opt is still there", () -> {
            cast(spell(opt, me));
            Game copy = new GameCopier(g).withStack(true).makeCopy();
            copy.onPlayerLost(copy.getPlayers().get(2));
            return copy.getStack().isEmpty() ? "the stack is empty" : copy.getStack().peekAbility().getHostCard().getName() + " is still there";
        }, "a third player leaves a copied game with a spell waiting");
        Game r = game(3, PhaseType.MAIN1, 0);
        Player w = r.getPlayers().get(0);
        lands("Island", 4, w);
        Card first = put("Opt", w, ZoneType.Hand), twin = put("Twincast", w, ZoneType.Hand);
        settle(r);
        is(f, "goes on", () -> {
            cast(spell(first, w));
            SpellAbility t = spell(twin, w);
            t.getTargets().add(r.getStack().peekAbility());
            cast(t);
            r.getStack().resolveStack();
            if (r.getStack().size() != 2) return r.getStack().size() + " on the stack";
            r.getPlayers().get(2).concede();
            r.onPlayerLost(r.getPlayers().get(2));
            return "goes on";
        }, "the real game: a third player leaves while a copied spell waits");
        Game h = game(4, PhaseType.MAIN1, 0, GameType.Commander);
        Player ai = h.getPlayers().get(0), left = h.getPlayers().get(1), stays = h.getPlayers().get(2);
        Card gone = put("Isamaru, Hound of Konda", left, ZoneType.Battlefield), live = put("Isamaru, Hound of Konda", stays, ZoneType.Battlefield);
        left.addCommander(gone); stays.addCommander(live);
        ai.addCommanderDamage(gone, 15); ai.addCommanderDamage(live, 9);
        left.concede(); h.onPlayerLost(left);
        is(f, "3 players, 9 damage", () -> {
            Game copy = new GameCopier(h).makeCopy();
            return copy.getPlayers().size() + " players, " + copy.getPlayer(ai.getId()).getCommanderDamage(copy.findById(live.getId())) + " damage";
        }, "a copy after a player and their commander are gone");
        f.done();
    }

    /** Cast for free (cascade, "without paying its mana cost"), and kicked: on the stack of the copy, with its target. */
    private static void copyFreeCast() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (String name : new String[] { "Hill Giant", "Lightning Bolt" }) {
            Game g = game(3, PhaseType.MAIN1, 0);
            Player me = g.getPlayers().get(0), rival = g.getPlayers().get(1);
            lands("Island", 2, rival);
            Card c = put(name, me, ZoneType.Hand), counter = put("Counterspell", rival, ZoneType.Hand);
            settle(g);
            is(f, "on the stack, countered", () -> {
                SpellAbility free = spell(c, me).copyWithNoManaCost();
                free.setActivatingPlayer(me);
                if (name.equals("Lightning Bolt")) free.getTargets().add(rival);
                if (!cast(free)) return "not cast";
                SpellAbility top = g.getStack().peekAbility();
                Game copy = new GameCopier(g).withStack(true).makeCopy();
                if (copy.getStack().isEmpty()) return "missing from the copy: " + top.getDescription();
                if (name.equals("Lightning Bolt") && !copy.getStack().peekAbility().getTargets().contains(copy.getPlayer(rival.getId()))) return "without its target";
                SpellAbility no = spell(counter, rival);
                no.getTargets().add(top);
                GameSimulator sim = GameSimulator.forRollout(g, rival, true);
                return sim.applySpellAbility(no) ? "on the stack, countered" : "on the stack, can't be countered";
            }, name + " without paying its mana cost");
        }
        f.done();
    }

    /** fb-0493: a player behind Teferi's Protection comes back before their next attack, so the blocker stays at home. */
    private static void phasedOutReturns() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (String state : new String[] { "there", "phased out", "no creatures" }) {
            Game g = game(3, PhaseType.COMBAT_DECLARE_ATTACKERS, 0);
            Player ai = g.getPlayers().get(0), away = g.getPlayers().get(1);
            ai.setLife(6, null);
            put("Colossal Dreadmaw", ai, ZoneType.Battlefield);
            Card theirs = state.equals("no creatures") ? null : put("Craw Wurm", away, ZoneType.Battlefield);
            settle(g);
            if (state.equals("phased out")) theirs.phase(false);
            Combat combat = new Combat(ai);
            g.getPhaseHandler().setCombat(combat);
            is(f, state.equals("no creatures") ? "attacks" : "stays at home", () -> {
                new AiAttackController(ai).declareAttackers(combat);
                return combat.getAttackers().isEmpty() ? "stays at home" : "attacks";
            }, "at 6 life with one 6/6, a rival's 6/4 " + state);
        }
        f.done();
    }

    /** The removal takes the commander that brings the 21st damage, not the bigger creature beside it. */
    private static void commanderLastHit() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (int had : new int[] { 0, 19 }) for (String card : new String[] { "Murder", "Vindicate" }) {
            Game g = game(3, PhaseType.MAIN2, 0, GameType.Commander);
            Player ai = g.getPlayers().get(0), rival = g.getPlayers().get(1);
            lands("Swamp", 3, ai); lands("Plains", 2, ai);
            put(card, ai, ZoneType.Hand);
            Card dog = put("Isamaru, Hound of Konda", rival, ZoneType.Battlefield);
            rival.addCommander(dog);
            put("Colossal Dreadmaw", rival, ZoneType.Battlefield);
            if (had > 0) ai.addCommanderDamage(dog, had);
            settle(g);
            is(f, had == 0 ? "Colossal Dreadmaw" : "Isamaru, Hound of Konda", () -> {
                String s = "nothing";
                for (int i = 0; i < 40 && s.equals("nothing"); i++) s = aim(ai);   // (it sometimes keeps a removal spell for a turn)
                return s;
            }, card + " with " + had + " damage from Isamaru so far");
        }
        f.done();
    }

    private static String aim(Player ai) {
        List<SpellAbility> play = ((PlayerControllerAi) ai.getController()).getAi().chooseSpellAbilityToPlay();
        if (play == null || play.isEmpty()) return "nothing";
        StringBuilder s = new StringBuilder();
        for (SpellAbility a = play.get(0); a != null; a = a.getSubAbility()) if (a.usesTargeting()) for (Object t : a.getTargets()) s.append(s.length() > 0 ? " + " : "").append(t instanceof Card c ? c.getName() : t);
        return s.toString();
    }

    /** A spell with a second target further down: both are chosen (it was right already; candidate 2 of the review). */
    private static void secondTarget() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        Game g = game(3, PhaseType.MAIN2, 0);
        Player ai = g.getPlayers().get(0), rival = g.getPlayers().get(1);
        lands("Island", 3, ai); lands("Swamp", 3, ai);
        Card enter = put("Enter the God-Eternals", ai, ZoneType.Hand);
        Card hill = put("Hill Giant", rival, ZoneType.Battlefield);
        settle(g);
        is(f, "Hill Giant dead, a player milled 4, in the graveyard", () -> {
            List<SpellAbility> play = ((PlayerControllerAi) ai.getController()).getAi().chooseSpellAbilityToPlay();
            if (play == null || play.isEmpty()) return "not cast";
            if (!cast(play.get(0))) return "chosen, but it can't be cast";
            GameSimulator.resolveStack(g, rival);
            int milled = 0;
            for (Player p : g.getPlayers()) milled = Math.max(milled, 12 - p.getCardsIn(ZoneType.Library).size());
            return hill.getName() + (hill.isInPlay() ? " alive" : " dead") + ", a player milled " + milled + (g.findById(enter.getId()).getZone().is(ZoneType.Graveyard) ? ", in the graveyard" : ", elsewhere");
        }, "Enter the God-Eternals");
        f.done();
    }

    private static void copyTurnEnd() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        Game g = game(2, PhaseType.MAIN1, 0);
        Player ai = g.getPlayers().get(0);
        lands("Island", 1, ai);
        Card opt = put("Opt", ai, ZoneType.Hand);
        settle(g);
        is(f, "false MAIN1", () -> {
            GameSimulator sim = GameSimulator.forRollout(g, ai, false);
            sim.applySpellAbility(spell(opt, ai), false);
            Game copy = sim.getSimulatedGameState();
            PhaseHandler ph = copy.getPhaseHandler();
            boolean on = ph.devAdvanceThroughTurnEnd(PhaseType.MAIN1, () -> copy.setGameOver(GameEndReason.Draw));
            return on + " " + ph.getPhase().name();
        }, "the game ended with a spell still waiting: the turn goes no further");
        f.done();
    }

    private static void nextRival() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (int weak = 1; weak <= 2; weak++) {
            Game g = game(3, PhaseType.MAIN2, 0);
            Player ai = g.getPlayers().get(0);
            ai.setLife(12, null); g.getPlayers().get(1).setLife(weak == 1 ? 20 : 40, null); g.getPlayers().get(2).setLife(weak == 2 ? 20 : 40, null);
            for (int i = 0; i < 3; i++) put("Colossal Dreadmaw", g.getPlayers().get(1), ZoneType.Battlefield);   // 18 damage next turn
            settle(g);
            Method m = hidden(FlatMonteCarloPicker.class, "withOpponentTurn");
            FlatMonteCarloPicker.Config cfg = new FlatMonteCarloPicker.Config();
            cfg.opponentLookaheadPercent = 50;
            is(f, "sees its death", () -> {
                Game copy = new GameCopier(g).makeCopy();
                Player me = copy.getPlayer(ai.getId());
                Object v = m.invoke(null, copy, me, null, cfg, 0, 100L);
                return !me.isInGame() || copy.isGameOver() ? "sees its death" : "alive at " + me.getLife() + " in " + copy.getPhaseHandler().getPhase() + " of " + copy.getPhaseHandler().getPlayerTurn() + ", value " + v;
            }, "18 damage come from the next player, the " + (weak == 1 ? "weakest" : "strongest"));
        }
        f.done();
    }

    private static void counterBelow() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (int life : new int[] { 3, 20 }) {
            Game g = game(3, PhaseType.MAIN1, 0);
            Player caster = g.getPlayers().get(0), ai = g.getPlayers().get(1), other = g.getPlayers().get(2);
            ai.setLife(life, null);
            lands("Mountain", 1, caster); lands("Island", 2, ai); lands("Island", 1, other);
            Card bolt = put("Lightning Bolt", caster, ZoneType.Hand), opt = put("Opt", other, ZoneType.Hand);
            put("Counterspell", ai, ZoneType.Hand);
            settle(g);
            SpellAbility b = spell(bolt, caster);
            b.getTargets().add(ai);
            cast(b); cast(spell(opt, other));
            is(f, life == 3 ? "Counterspell on Lightning Bolt" : "nothing", () -> {
                List<SpellAbility> play = ((PlayerControllerAi) ai.getController()).getAi().chooseSpellAbilityToPlay();
                if (play == null || play.isEmpty()) return "nothing";
                SpellAbility t = play.get(0).getTargets().getFirstTargetedSpell();
                return play.get(0).getHostCard().getName() + " on " + (t == null ? "-" : t.getHostCard().getName());
            }, "at " + life + " life, Lightning Bolt under Opt");
        }
        f.done();
    }

    private static void mustAttackWhom() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        Game g = game(3, PhaseType.MAIN1, 0);
        Player ai = g.getPlayers().get(0);
        lands("Plains", 6, ai);
        Card bird = put("Kangee's Lieutenant", ai, ZoneType.Graveyard);
        settle(g);
        SpellAbility encore = bird.getSpellAbilities().stream().filter(s -> s.getApi() == ApiType.CopyPermanent && s.hasParam("ForEach")).findFirst().orElseThrow();
        encore.setActivatingPlayer(ai);
        cast(encore);
        GameSimulator.resolveStack(g, g.getPlayers().get(1));
        g.getPhaseHandler().devModeSet(PhaseType.COMBAT_DECLARE_ATTACKERS, ai);
        Combat combat = new Combat(ai);
        g.getPhaseHandler().setCombat(combat);
        is(f, "each at its own", () -> {
            new AiAttackController(ai).declareAttackers(combat);
            StringBuilder s = new StringBuilder();
            boolean right = ai.getCreaturesInPlay().size() == 2;
            for (Card t : ai.getCreaturesInPlay()) {
                GameEntity must = forge.game.staticability.StaticAbilityMustAttack.entitiesMustAttack(t).get(0), at = combat.getDefenderByAttacker(t);
                right &= must.equals(at);
                s.append(t).append(" must attack ").append(must).append(", attacks ").append(at).append("; ");
            }
            return right ? "each at its own" : s;
        }, "Encore for two rivals: the AI's own attack");
        is(f, "allowed", () -> CombatUtil.validateAttackers(combat) ? "allowed" : "not allowed", "that attack");

        // two goaded or forced creatures, one free one: what the look-ahead compares
        Game h = game(2, PhaseType.COMBAT_DECLARE_ATTACKERS, 0);
        Player me = h.getPlayers().get(0), you = h.getPlayers().get(1);
        Card must = put("Juggernaut", me, ZoneType.Battlefield), free = put("Runeclaw Bear", me, ZoneType.Battlefield);
        settle(h);
        Combat c2 = new Combat(me);
        h.getPhaseHandler().setCombat(c2);
        c2.addAttacker(must, you); c2.addAttacker(free, you);
        is(f, "0 of them", () -> {
            List<?> all = (List<?>) hidden(FlatMonteCarloPicker.class, "buildAttackCandidates").invoke(null, me, c2);
            int best = c2.getAttackConstraints().getLegalAttackers().getRight(), bad = 0;
            for (Object o : all) {
                java.lang.reflect.Field a = o.getClass().getDeclaredField("attackers"); a.setAccessible(true);
                @SuppressWarnings("unchecked") Map<Card, GameEntity> m = (Map<Card, GameEntity>) a.get(o);
                int v = c2.getAttackConstraints().countViolations(m);
                if (v < 0 || v > best) bad++;
            }
            return bad + " of them" + (bad == 0 ? "" : " (" + all.size() + " attacks)");
        }, "Juggernaut must attack: attacks compared that leave it at home");
        f.done();
    }

    private static void doublePower() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        for (String card : new String[] { "Brute Strength", "Unleash Fury", "Bulk Up" }) for (int life : new int[] { 8, 30 }) {
            AiChoiceTests.Seat a = AiChoiceTests.board(2, 3, null, "p0life=" + life, "p1hand=" + card, "p1battlefield=Mountain;Mountain;Craw Wurm");
            boolean used = !a.cast("Opponent", card).isEmpty();
            if (life == 8) f.check(used, card + " with a 6/4 attacking a player at 8 life: " + (used ? "cast" : "kept") + ", life " + a.life("You"));
            else System.out.println("  note " + card + " at 30 life: " + (used ? "cast" : "kept"));
        }
        f.done();
    }

    private static void typeOfTokens() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        Game g = game(2, PhaseType.MAIN1, 0);
        Player ai = g.getPlayers().get(0);
        for (Card c : new ArrayList<>(ai.getCardsIn(ZoneType.Library))) ai.getZone(ZoneType.Library).remove(c);
        Card src = put("Plains", ai, ZoneType.Battlefield);
        put("Midnight Haunting", ai, ZoneType.Hand);
        SpellAbility q = new SpellAbility.EmptySa(src, ai);
        is(f, "Spirit", () -> ComputerUtil.chooseSomeType(ai, "Creature", q, List.of("Elf", "Spirit")), "only Midnight Haunting: Elf or Spirit");
        put("Llanowar Elves", ai, ZoneType.Hand);
        is(f, "Elf", () -> ComputerUtil.chooseSomeType(ai, "Creature", q, List.of("Elf", "Spirit")), "with an Elf card as well");
        f.done();
    }

    private static void stealsBest() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        Game g = game(2, PhaseType.MAIN1, 0);
        Player ai = g.getPlayers().get(0), you = g.getPlayers().get(1);
        Card small = put("Llanowar Elves", you, ZoneType.Battlefield), big = put("Serra Angel", you, ZoneType.Battlefield);
        settle(g);
        SpellAbility steal = spell(put("Control Magic", ai, ZoneType.Hand), ai);
        is(f, "Serra Angel", () -> new forge.ai.ability.ControlGainAi().chooseSingleEntity(ai, steal, new forge.game.card.CardCollection(List.of(small, big)), false, null, Map.of()).getName(), "Llanowar Elves or Serra Angel");
        f.done();
    }
}
