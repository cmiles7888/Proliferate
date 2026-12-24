package forge.ai;

import java.util.Set;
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

    /** The cards the AI plays in spite of the mark. Each was tried on boards of its own (AiCastScreen, AiCastTests). */
    static final Set<String> PLAYS = Set.of("Goblin Bombardment", "Goblin Welder", "Goblin Recruiter",
            "Beast Within", "Curse of the Swine", "Toxic Deluge", "Black Sun's Zenith", "Rakdos Charm");

    private SmartCasts() { }

    static boolean ignoresMark(final Player ai, final SpellAbility sa) {
        final Card host = sa.getOriginalHost() != null ? sa.getOriginalHost() : sa.getHostCard();
        if (host == null || !ComputerUtilCard.isCardRemAIDeck(host)) {
            return false;
        }
        final BiPredicate<Player, String> t = test;
        final String name = host.getRules().getName();
        return t != null && t.test(ai, name) || PLAYS.contains(name) && SmartAi.on(ai, SmartAi.CASTS);
    }
}
