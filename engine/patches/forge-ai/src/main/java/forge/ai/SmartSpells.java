package forge.ai;

import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import forge.game.ability.ApiType;
import forge.game.ability.effects.CharmEffect;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.card.CardLists;
import forge.game.card.CardPredicates;
import forge.game.combat.Combat;
import forge.game.cost.CostPayLife;
import forge.game.keyword.Keyword;
import forge.game.phase.PhaseHandler;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.AbilitySub;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

/**
 * Proliferate (0.3.6): the rules for spells whose mark the AI ignores ({@link SmartCasts}) and that Forge's AI would cast at the wrong
 * thing: removal that gives a creature back (Beast Within, Curse of the Swine), wipes with a free X (Toxic Deluge, Black Sun's Zenith),
 * Rakdos Charm, and the order of Goblin Recruiter's Goblins. It looks only at what lies open on the table and at its own cards.
 */
final class SmartSpells {
    /** Removal that leaves a creature behind -> that creature's worth (a 3/3 and a 2/2 token). */
    private static final int BEAST = 155, BOAR = 130;
    private static final Set<String> WIPES = Set.of("Toxic Deluge", "Black Sun's Zenith");

    private SmartSpells() { }

    /** null = no rule for it; else whether to cast it now, with X, modes and targets chosen. */
    static Boolean decide(final Player ai, final SpellAbility sa) {
        if (!sa.isSpell() || sa.getHostCard() == null || !SmartCasts.ignoresMark(ai, sa)) {
            return null;
        }
        final String name = sa.getHostCard().getName();
        if (WIPES.contains(name)) {
            return wipe(ai, sa);
        }
        return switch (name) {
            case "Beast Within" -> swap(ai, sa, BEAST);
            case "Curse of the Swine" -> swine(ai, sa);
            case "Rakdos Charm" -> rakdos(ai, sa);
            default -> null;
        };
    }

    // ------------------------------------------------------------------ removal that gives something back

    /** Creatures on evaluateCreature's scale, the rest near it. */
    private static int worth(final Card c) {
        return c.isCreature() ? ComputerUtilCard.evaluateCreature(c) : c.isLand() || c.isToken() ? 60 : 80 + 35 * c.getCMC() + (c.isPlaneswalker() ? 50 : 0);
    }

    private static CardCollection worthMoreThan(final Player ai, final SpellAbility sa, final int least, final boolean destroys) {
        CardCollection list = CardLists.getTargetableCards(ai.getOpponents().getCardsIn(ZoneType.Battlefield), sa);
        list = CardLists.filter(list, c -> worth(c) >= least && !(destroys && (c.hasKeyword(Keyword.INDESTRUCTIBLE) || c.getShieldCount() > 0)));
        list = ComputerUtil.filterCreaturesThatWillDieThisTurn(ai, list);
        list.sort(Comparator.comparingInt((Card c) -> worth(c)).reversed());
        return list;
    }

    private static boolean swap(final Player ai, final SpellAbility sa, final int gift) {
        final PhaseHandler ph = ai.getGame().getPhaseHandler();
        final Combat combat = ai.getGame().getCombat();
        if (!ai.getGame().getStack().isEmpty()) {
            return false;
        }
        sa.resetTargets();
        final CardCollection list = worthMoreThan(ai, sa, gift + 60, true);
        if (combat != null && ph.getPlayerTurn().isOpponentOf(ai) && ph.is(PhaseType.COMBAT_DECLARE_BLOCKERS) && ComputerUtilCombat.lifeInDanger(ai, combat)) {
            for (final Card c : list) {
                if (combat.isAttacking(c, ai) && combat.isUnblocked(c)) {
                    return sa.getTargets().add(c);
                }
            }
        }
        if (list.isEmpty()) {
            return false;
        }
        final boolean before = ph.is(PhaseType.END_OF_TURN) && ph.getNextTurn() == ai; // the last moment before its own turn
        final boolean bomb = ph.is(PhaseType.MAIN1, ai) && worth(list.getFirst()) >= gift + 120;
        return (before || bomb) && sa.getTargets().add(list.getFirst());
    }

    private static boolean swine(final Player ai, final SpellAbility sa) {
        sa.resetTargets();
        final CardCollection list = CardLists.filter(worthMoreThan(ai, sa, BOAR + 60, false), CardPredicates.CREATURES);
        final int mana = ComputerUtilMana.determineLeftoverMana(sa, ai, false);
        final int x = Math.min(mana, list.size());
        if (x == 0 || x == 1 && worth(list.getFirst()) < BOAR + 120) {
            return false;
        }
        sa.setXManaCostPaid(x);
        for (int i = 0; i < x; i++) {
            sa.getTargets().add(list.get(i));
        }
        return sa.isTargetNumberValid();
    }

    // ------------------------------------------------------------------ everything gets -X/-X

    private static boolean wipe(final Player ai, final SpellAbility sa) {
        final boolean life = sa.getPayCosts().hasSpecificCostType(CostPayLife.class);
        final int most = life ? Math.min(ai.getLife() - 5, 13) : Math.min(ComputerUtilMana.determineLeftoverMana(sa, ai, false), 13);
        final CardCollection ours = new CardCollection(ai.getYourTeam().getCreaturesInPlay());
        final CardCollection theirs = new CardCollection(ai.getOpponents().getCreaturesInPlay());
        int best = 0, gain = 0;
        for (int x = 1; x <= most; x++) {
            final int size = x;
            final Predicate<Card> dies = c -> c.getNetToughness() <= size || !c.hasKeyword(Keyword.INDESTRUCTIBLE) && c.getLethalDamage() <= size;
            final CardCollection lose = CardLists.filter(ours, dies), kill = CardLists.filter(theirs, dies);
            final int value = sum(kill) - sum(lose) - (life ? 12 * x : 0);
            if (kill.size() >= 2 && value > gain) {
                gain = value;
                best = x;
            }
        }
        if (gain < 250) {
            return false; // about two creatures more than it loses itself
        }
        sa.setXManaCostPaid(best);
        return life ? ai.canPayLife(best, false, sa) : true;
    }

    private static int sum(final CardCollectionView list) {
        int sum = 0;
        for (final Card c : list) {
            sum += ComputerUtilCard.evaluateCreature(c);
        }
        return sum;
    }

    // ------------------------------------------------------------------ Rakdos Charm

    private static boolean rakdos(final Player ai, final SpellAbility sa) {
        sa.setChosenList(null);
        sa.setSubAbility(null);
        for (final AbilitySub mode : CharmEffect.makePossibleOptions(sa)) {
            mode.setActivatingPlayer(ai);
            if (mode.getApi() == ApiType.RepeatEach) { // each creature deals 1 damage to its controller
                final boolean wins = ai.getOpponents().anyMatch(p -> p.canLoseLife() && !p.cantLoseForZeroOrLessLife() && p.getCreaturesInPlay().size() >= p.getLife());
                if (wins && ai.getCreaturesInPlay().size() < ai.getLife()) {
                    return mode(sa, mode);
                }
            } else if (mode.getApi() == ApiType.Destroy) {
                mode.resetTargets();
                final CardCollection list = worthMoreThan(ai, mode, 80 + 35 * 3, true);
                if (!list.isEmpty() && ai.getGame().getStack().isEmpty()) {
                    mode.getTargets().add(list.getFirst());
                    return mode(sa, mode);
                }
            }
        }
        return false; // a graveyard alone isn't worth the card
    }

    private static boolean mode(final SpellAbility sa, final AbilitySub mode) {
        final List<AbilitySub> chosen = com.google.common.collect.Lists.newArrayList(mode);
        sa.setChosenList(chosen);
        CharmEffect.chainAbilities(sa, chosen);
        return true;
    }

    // ------------------------------------------------------------------ Goblin Recruiter

    /** The best Goblin it can cast next turn first, then the next best with one more land's worth of mana; null = not this card. */
    static CardCollectionView order(final Player ai, final CardCollectionView cards, final SpellAbility sa) {
        if (sa == null || sa.getHostCard() == null || !"Goblin Recruiter".equals(sa.getHostCard().getName())) {
            return null;
        }
        final int mana = ComputerUtilMana.getAvailableManaEstimate(ai, false) + 1;
        final CardCollection left = new CardCollection(cards), out = new CardCollection();
        while (!left.isEmpty()) {
            final CardCollection castable = CardLists.filter(left, c -> c.getCMC() <= mana);
            final Card next = ComputerUtilCard.getBestCreatureAI(castable.isEmpty() ? left : castable);
            final Card pick = next != null ? next : left.getFirst();
            left.remove(pick);
            out.add(pick);
        }
        return out;
    }
}
