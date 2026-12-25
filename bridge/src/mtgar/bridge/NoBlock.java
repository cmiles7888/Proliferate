// Proliferate. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import forge.game.Game;
import forge.game.GameEntity;
import forge.game.card.Card;
import forge.game.combat.Combat;
import forge.game.combat.CombatUtil;
import forge.game.keyword.Keyword;
import forge.game.player.Player;

/**
 * fb-0324 ("won't let me declare blockers and forces me to pass"): you are attacked and have creatures, but none of them may block.
 * Forge asks nothing then and goes on to damage, so nobody learned why. Said once, as the declare blockers step begins.
 */
final class NoBlock {
    private NoBlock() { }

    /** Why nothing of yours can block this attack, or null: something can, you have no creatures, or you aren't attacked. */
    static String why(Game game, Player me) {
        boolean first = Game.beginThought();   // fb-0331: a thousand tokens on either side
        try { return ask(game, me); } finally { if (first) Game.endThought(); }
    }

    private static String ask(Game game, Player me) {
        Combat combat = game.getCombat();
        if (combat == null || me.hasLost()) return null;
        List<Card> attackers = new ArrayList<>(), ready = new ArrayList<>(), able = new ArrayList<>();
        for (GameEntity d : combat.getDefenders()) if (SmartStops.attackedPlayer(d) == me) for (Card a : combat.getAttackersOf(d)) attackers.add(a);
        List<Card> mine = new ArrayList<>();
        for (Card c : me.getCreaturesInPlay()) mine.add(c);
        if (attackers.isEmpty() || mine.isEmpty()) return null;
        List<Card> all = new ArrayList<>(combat.getAttackers());
        BridgeController.PairAsk may = new BridgeController.PairAsk((long) all.size() * mine.size() >= 2000, combat);   // fb-0331
        for (Card c : mine) for (Card a : all) if (may.block(a, c)) return null;
        for (Card c : mine) if (!c.isTapped()) ready.add(c);
        if (ready.isEmpty()) return mine.size() == 1 ? mine.get(0).getName() + " is tapped, so it can't block." : "Your creatures are all tapped, so none of them can block.";
        for (Card c : ready) if (CombatUtil.canBlock(c, combat)) able.add(c);
        if (able.isEmpty()) return ready.size() == 1 ? ready.get(0).getName() + " can't block now." : "None of your untapped creatures can block now.";
        boolean catches = false;
        for (Card c : able) catches |= c.hasKeyword(Keyword.FLYING) || c.hasKeyword(Keyword.REACH);
        Set<String> why = new LinkedHashSet<>();
        for (Card a : attackers) {
            String name = a.isFaceDown() ? "a face-down creature" : a.getName();
            why.add(!CombatUtil.canBeBlocked(a, combat, me) ? name + " can't be blocked" : !catches && a.hasKeyword(Keyword.FLYING) ? name + " has flying" : name + " can't be blocked by them");
        }
        List<String> said = new ArrayList<>(why);
        return "None of your creatures can block: " + String.join(", ", said.subList(0, Math.min(3, said.size()))) + (said.size() > 3 ? " and " + (said.size() - 3) + " more" : "") + ".";
    }
}
