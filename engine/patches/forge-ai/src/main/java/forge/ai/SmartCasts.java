package forge.ai;

import java.util.function.BiPredicate;

import forge.game.card.Card;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;

/**
 * Proliferate (0.3.6): about 2,400 cards say "AI:RemoveDeck:All" in their script and the normal AI drops all their spells and abilities
 * from its choices. Many of those marks are old: the AI plays the card well enough today. This says which marks it may ignore.
 * Forge's card files stay as they are.
 */
public final class SmartCasts {
    /** (seat, card name) -> may the mark be ignored? Only for the tool that tries the cards out (bridge/test AiCastScreen). */
    public static volatile BiPredicate<Player, String> test;

    private SmartCasts() { }

    static boolean ignoresMark(final Player ai, final SpellAbility sa) {
        final Card host = sa.getOriginalHost() != null ? sa.getOriginalHost() : sa.getHostCard();
        if (host == null || !ComputerUtilCard.isCardRemAIDeck(host)) {
            return false;
        }
        final BiPredicate<Player, String> t = test;
        return t != null && t.test(ai, host.getRules().getName());
    }
}
