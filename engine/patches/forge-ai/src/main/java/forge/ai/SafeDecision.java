package forge.ai;

import java.util.ArrayList;
import java.util.List;

import forge.game.Game;
import forge.game.GameObject;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.spellability.SpellAbilityStackInstance;
import forge.game.zone.ZoneType;
import forge.util.AITimeoutTracker;

/**
 * Proliferate (fb-0387): an error while the AI only thinks (what to play, targets of a trigger, attack, block, "you may") costs it that
 * one decision and not everybody the game. Only for the AI's own decisions in the real game, and only when the board is the same as before
 * it began to think: once something has changed, the error goes on and ends the game, as everywhere else in the rules engine. Being out of
 * time (AITimeoutTracker.Expired) and the game's own stop signals (LeftGameStop and every other Error) are never caught here.
 */
final class SafeDecision {
    private static final int LINES = 30;
    private static int said;

    private final Player ai;
    private final String what;
    private final List<Object> before;

    SafeDecision(final Player ai, final String what) {
        this.ai = ai;
        this.what = what;
        before = ai.getGame().isSimulationCopy() ? null : board(ai.getGame()); // a rollout deals with its errors itself
    }

    /** Whether the game can go on without this decision; if not, the caller throws the error on. */
    boolean goesOn(final Throwable e, final SpellAbility sa) {
        if (before == null || !(e instanceof RuntimeException || e instanceof StackOverflowError) || e instanceof AITimeoutTracker.Expired
                || Thread.currentThread().isInterrupted() || ai.getGame().isGameOver()) {
            return false;
        }
        final boolean same = before.equals(board(ai.getGame()));
        if (said++ < LINES) {
            final StackTraceElement[] at = e.getStackTrace();
            System.err.println("[ai] " + ai.getName() + " could not decide " + what + (sa == null ? "" : " (" + sa.getHostCard() + ")") + ", turn "
                    + ai.getGame().getPhaseHandler().getTurn() + " " + ai.getGame().getPhaseHandler().getPhase() + ": " + e
                    + (at.length == 0 ? "" : " at " + at[0]) + (same ? "; the game goes on" : "; the game was changed already"));
        }
        return same;
    }

    /** The simplest legal targets for an ability that has to go on the stack; false when there are none (or they aren't simple). */
    static boolean anyTargets(final SpellAbility sa) {
        if (sa.getApi() == ApiType.Charm) {
            return false; // its modes weren't chosen
        }
        for (SpellAbility a = sa; a != null; a = a.getSubAbility()) {
            if (!a.usesTargeting()) {
                continue;
            }
            a.resetTargets();
            if (a.isDividedAsYouChoose()) {
                return false;
            }
            for (final GameObject o : a.getTargetRestrictions().getAllCandidates(a, true)) {
                if (a.isMinTargetChosen()) {
                    break;
                }
                if (a.canTarget(o)) {
                    a.getTargets().add(o);
                }
            }
            if (!a.isTargetNumberValid()) {
                a.resetTargets();
                return false;
            }
        }
        return true;
    }

    /** What a decision must not change: where every card is, what is tapped, counters, damage, life, mana, the stack. */
    private static List<Object> board(final Game game) {
        final List<Object> b = new ArrayList<>();
        b.add(game.getPhaseHandler().getTurn());
        b.add(game.getPhaseHandler().getPhase());
        for (final SpellAbilityStackInstance s : game.getStack()) {
            b.add(s.getId());
        }
        for (final Player p : game.getRegisteredPlayers()) {
            b.add(p.getLife());
            b.add(p.getManaPool().totalMana());
            b.add(p.getCounters().size());
            for (final ZoneType z : new ZoneType[] { ZoneType.Hand, ZoneType.Library, ZoneType.Graveyard, ZoneType.Exile, ZoneType.Command }) {
                b.add(p.getZone(z).size());
            }
            for (final Card c : p.getZone(ZoneType.Battlefield)) {
                b.add(c.getId());
                b.add((c.isTapped() ? 1 : 0) + (c.isPhasedOut() ? 2 : 0) + 4 * c.getDamage() + 4096 * c.getNumAllCounters());
            }
        }
        return b;
    }
}
