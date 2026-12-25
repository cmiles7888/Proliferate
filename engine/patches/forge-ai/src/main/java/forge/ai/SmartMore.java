package forge.ai;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

import forge.card.MagicColor;
import forge.card.mana.ManaCostShard;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.card.CardLists;
import forge.game.card.CardPredicates;
import forge.game.combat.CombatUtil;
import forge.game.phase.PhaseHandler;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.spellability.SpellAbility;
import forge.game.zone.ZoneType;

/**
 * Proliferate (0.3.6): more rules for spells whose mark the AI ignores ({@link SmartCasts}); {@link SmartSpells} asks here for a card it
 * has no rule for itself. Mana doublers (High Tide), Past in Flames, extra turns that lose the game (Final Fortune), card draw for life
 * (Ad Nauseam), Demonic Consultation for a land it has many of, Master Warcraft against an attack, Disaster Radius, Synthetic Destiny.
 * The AI's own library counts as a deck list only: how many of what are left, never their order.
 */
final class SmartMore {
    private SmartMore() { }

    static Boolean decide(final Player ai, final SpellAbility sa) {
        final String name = sa.getHostCard().getName();
        if (!sa.isSpell()) {
            return "Tortured Existence".equals(name) ? swapCreatures(ai, sa) : null;
        }
        return switch (name) {
            case "High Tide" -> doubler(ai, "Island", MagicColor.BLUE);
            case "Bubbling Muck" -> doubler(ai, "Swamp", MagicColor.BLACK);
            case "Past in Flames" -> flashbacks(ai, sa);
            case "Demonic Consultation", "Spoils of the Vault" -> consult(ai, sa) != null;
            case "Ad Nauseam" -> ownEndOrBefore(ai) && ai.getLife() >= 22 && ai.getCardsIn(ZoneType.Hand).size() <= 4 && ai.getCardsIn(ZoneType.Library).size() > 20;
            case "Final Fortune", "Last Chance", "Warrior's Oath" -> lastTurnWins(ai);
            case "Scheming Symmetry" -> symmetry(ai, sa);
            case "Minds Aglow" -> everybodyDraws(ai);
            case "Master Warcraft" -> noAttack(ai);
            case "Synthetic Destiny", "Mass Polymorph" -> newCreatures(ai);
            case "Disaster Radius" -> disaster(ai, sa);
            case "Wave of Reckoning" -> kills(ai, c -> c.getNetPower() >= c.getLethalDamage()) >= 250;
            default -> null;
        };
    }

    private static boolean quietMain(final Player ai) {
        final PhaseHandler ph = ai.getGame().getPhaseHandler();
        return ai.getGame().getStack().isEmpty() && (ph.is(PhaseType.MAIN1, ai) || ph.is(PhaseType.MAIN2, ai));
    }

    private static boolean ownEndOrBefore(final Player ai) {
        final PhaseHandler ph = ai.getGame().getPhaseHandler();
        return ai.getGame().getStack().isEmpty() && ph.is(PhaseType.END_OF_TURN) && ph.getNextTurn() == ai;
    }

    private static boolean usable(final Player ai, final Card c) {
        return !ComputerUtilCard.isCardRemAIDeck(c) || SmartCasts.PLAYS.contains(c.getRules().getName()) && SmartAi.on(ai, SmartAi.CASTS);
    }

    /** What a wipe is worth: the opponents' creatures that die less its own, nothing for a single one. */
    private static int kills(final Player ai, final Predicate<Card> dies) {
        final Predicate<Card> gone = c -> dies.test(c) && !c.hasKeyword(forge.game.keyword.Keyword.INDESTRUCTIBLE);
        final CardCollection kill = CardLists.filter(ai.getOpponents().getCreaturesInPlay(), gone);
        return kill.size() < 2 ? 0 : sum(kill) - sum(CardLists.filter(ai.getYourTeam().getCreaturesInPlay(), gone));
    }

    private static int sum(final CardCollectionView list) {
        return list.stream().mapToInt(ComputerUtilCard::evaluateCreature).sum();
    }

    // ------------------------------------------------------------------ mana

    /** Each such land gives one more: only for a card in its hand (or its commander) that it can cast with that and not without. */
    private static boolean doubler(final Player ai, final String land, final byte color) {
        if (!quietMain(ai)) {
            return false;
        }
        final CardCollection open = CardLists.filter(ai.getCardsIn(ZoneType.Battlefield), c -> c.isLand() && c.isUntapped());
        final int lands = CardLists.count(open, c -> c.getType().hasSubtype(land));
        final int now = ComputerUtilMana.getAvailableManaEstimate(ai, false), then = now - 1 + lands - 1;
        final CardCollection cards = new CardCollection(ai.getCardsIn(ZoneType.Hand));
        cards.addAll(CardLists.filter(ai.getCardsIn(ZoneType.Command), Card::isCommander));
        return lands >= 3 && cards.anyMatch(c -> {
            final int cost = c.getCMC() + (c.isInZone(ZoneType.Command) ? 2 * ai.getCommanderCast(c) : 0);
            if (c.isLand() || cost <= now || cost > then || !usable(ai, c)) {
                return false;
            }
            int others = 0;
            for (final ManaCostShard s : c.getManaCost()) {
                others += s.isColor(color) || s.getColorMask() == 0 ? 0 : 1;
            }
            return others == 0;
        });
    }

    /** Past in Flames: with the mana left it can cast something worth it from its graveyard at once. */
    private static boolean flashbacks(final Player ai, final SpellAbility sa) {
        if (!quietMain(ai)) {
            return false;
        }
        final int left = ComputerUtilMana.determineLeftoverMana(sa, ai, false);
        if (left < 2) {
            return false;
        }
        int best = 0, all = 0;
        for (final Card c : ai.getCardsIn(ZoneType.Graveyard)) {
            if (!(c.isInstant() || c.isSorcery()) || c.getCMC() == 0 || c.getCMC() > left || !usable(ai, c) || c == sa.getHostCard()) {
                continue;
            }
            final SpellAbility spell = c.getFirstSpellAbility();
            if (spell == null || spell.getApi() == ApiType.Counter) {
                continue;
            }
            spell.setActivatingPlayer(ai);
            if (((PlayerControllerAi) ai.getController()).getAi().canPlaySa(spell) == AiPlayDecision.WillPlay) {
                best = Math.max(best, c.getCMC());
                all += c.getCMC();
            }
        }
        return best >= 3 || best == 2 && left >= 3 && all >= 3;
    }

    // ------------------------------------------------------------------ cards for a risk

    /** The land it names: eight or more copies left, so that the search ends soon. null = not now. */
    static String consult(final Player ai, final SpellAbility sa) {
        if (sa == null || sa.getHostCard() == null || !SmartCasts.ignoresMark(ai, sa)
                || !("Demonic Consultation".equals(sa.getHostCard().getName()) || "Spoils of the Vault".equals(sa.getHostCard().getName()))) {
            return null;
        }
        final CardCollectionView library = ai.getCardsIn(ZoneType.Library);
        final Map<String, Integer> lands = new HashMap<>();
        for (final Card c : library) {
            if (c.isBasicLand()) {
                lands.merge(c.getName(), 1, Integer::sum);
            }
        }
        final Map.Entry<String, Integer> most = lands.entrySet().stream().max(Map.Entry.<String, Integer>comparingByValue().thenComparing(Map.Entry.comparingByKey())).orElse(null);
        if (most == null || most.getValue() < 8 || most.getValue() * 11 < library.size() || library.size() < 40) {
            return null;
        }
        if (sa.getHostCard().isInZone(ZoneType.Stack)) {
            return most.getKey(); // cast already: that is what it was for
        }
        final boolean dry = CardLists.count(ai.getCardsIn(ZoneType.Hand), Card::isLand) == 0 && ai.getLandsInPlay().size() <= 4;
        return dry && ai.getLife() > 20 && ai.getGame().getPhaseHandler().is(PhaseType.MAIN1, ai) && quietMain(ai) ? most.getKey() : null;
    }

    /** Ad Nauseam: once more? Down to a dozen life (a third of a Commander game's), no more than it can hold. */
    static boolean again(final Player ai, final SpellAbility sa) {
        return sa != null && sa.getHostCard() != null && "Ad Nauseam".equals(sa.getHostCard().getName())
                && ai.getLife() > Math.max(14, ai.getStartingLife() * 2 / 5) && ai.getCardsIn(ZoneType.Hand).size() < 8 && ai.getCardsIn(ZoneType.Library).size() > 15;
    }

    /** An extra turn and then it loses: only when what it has in play wins in that turn, whatever the last opponent blocks. */
    private static boolean lastTurnWins(final Player ai) {
        if (!quietMain(ai) || !ai.getGame().getPhaseHandler().is(PhaseType.MAIN2) || ai.getOpponents().size() != 1) {
            return false;
        }
        final Player rival = ai.getOpponents().getFirst();
        if (!rival.canLoseLife() || rival.cantLoseForZeroOrLessLife()) {
            return false;
        }
        final CardCollection attackers = CardLists.filter(ai.getCreaturesInPlay(), c -> c.getNetCombatDamage() > 0 && !c.hasKeyword(forge.game.keyword.Keyword.DEFENDER));
        attackers.sort(Comparator.comparingInt(Card::getNetCombatDamage).reversed());
        int damage = 0, blockers = rival.getCreaturesInPlay().size();
        for (final Card c : attackers) {
            final boolean blocked = blockers > 0 && rival.getCreaturesInPlay().anyMatch(b -> CombatUtil.canBlock(c, b, true));
            if (blocked) {
                blockers--;
            } else {
                damage += c.getNetCombatDamage();
            }
        }
        return damage >= rival.getLife();
    }

    /** It and the opponent with the least on the table search; in a duel it would only help the other one as much. */
    private static boolean symmetry(final Player ai, final SpellAbility sa) {
        if (!quietMain(ai) || ai.getOpponents().size() < 2 || !ai.getGame().getPhaseHandler().is(PhaseType.MAIN2)) {
            return false;
        }
        sa.resetTargets();
        final Player weakest = ai.getOpponents().filter(sa::canTarget).stream()
                .min(Comparator.comparingInt((Player p) -> sum(p.getCreaturesInPlay()) + 40 * p.getCardsIn(ZoneType.Battlefield).size())).orElse(null);
        return weakest != null && sa.canTarget(ai) && sa.getTargets().add(ai) && sa.getTargets().add(weakest);
    }

    /** Minds Aglow: its own hand is empty and the others' are full. */
    private static boolean everybodyDraws(final Player ai) {
        if (!quietMain(ai) || !ai.getGame().getPhaseHandler().is(PhaseType.MAIN2) || ComputerUtilMana.getAvailableManaEstimate(ai, false) < 4) {
            return false;
        }
        final int own = ai.getCardsIn(ZoneType.Hand).size() - 1;
        final double others = ai.getOpponents().stream().mapToInt(p -> p.getCardsIn(ZoneType.Hand).size()).average().orElse(0);
        return own <= 2 && others >= own + 2 && ai.getCardsIn(ZoneType.Library).size() > 25;
    }

    // ------------------------------------------------------------------ creatures

    /** Tortured Existence: the best creature in the graveyard for the worst in its hand, when that is clearly better. */
    private static boolean swapCreatures(final Player ai, final SpellAbility sa) {
        if (!quietMain(ai) && !ownEndOrBefore(ai)) {
            return false;
        }
        final Card give = ComputerUtilCard.getWorstCreatureAI(CardLists.filter(ai.getCardsIn(ZoneType.Hand), CardPredicates.CREATURES));
        sa.resetTargets();
        final int mana = ai.getLandsInPlay().size() + 1;
        final Card get = ComputerUtilCard.getBestCreatureAI(CardLists.filter(CardLists.getTargetableCards(ai.getCardsIn(ZoneType.Graveyard), sa), c -> c.getCMC() <= mana));
        return give != null && get != null && ComputerUtilCard.evaluateCreature(get) >= ComputerUtilCard.evaluateCreature(give) + 60 && sa.getTargets().add(get);
    }

    /** For the payment: the creature {@link #swapCreatures} had in mind, or the one that makes Disaster Radius big; null = as usual. */
    static Card pays(final Player ai, final SpellAbility sa, final boolean reveal) {
        if (sa == null || sa.getHostCard() == null || !SmartCasts.ignoresMark(ai, sa)) {
            return null;
        }
        final CardCollection creatures = CardLists.filter(ai.getCardsIn(ZoneType.Hand), CardPredicates.CREATURES);
        if (reveal) {
            return "Disaster Radius".equals(sa.getHostCard().getName()) ? creatures.stream().max(Comparator.comparingInt(Card::getCMC)).orElse(null) : null;
        }
        return "Tortured Existence".equals(sa.getHostCard().getName()) ? ComputerUtilCard.getWorstCreatureAI(creatures) : null;
    }

    private static boolean disaster(final Player ai, final SpellAbility sa) {
        final Card shown = pays(ai, sa, true);
        if (shown == null || !quietMain(ai)) {
            return false;
        }
        final int x = shown.getCMC();
        final CardCollection kill = CardLists.filter(ai.getOpponents().getCreaturesInPlay(), c -> c.getLethalDamage() <= x && !c.hasKeyword(forge.game.keyword.Keyword.INDESTRUCTIBLE));
        return kill.size() >= 2 && sum(kill) >= 300;
    }

    /** Synthetic Destiny, Mass Polymorph: its creatures are worth clearly less than the average one in its library, or die anyway. */
    private static boolean newCreatures(final Player ai) {
        final CardCollection own = new CardCollection(ai.getCreaturesInPlay());
        final CardCollection deck = CardLists.filter(ai.getCardsIn(ZoneType.Library), CardPredicates.CREATURES);
        if (own.size() < 2 || deck.size() < own.size() + 2 || ai.getCardsIn(ZoneType.Library).size() < 15) {
            return false;
        }
        final SpellAbility top = ai.getGame().getStack().isEmpty() ? null : ai.getGame().getStack().peekAbility();
        if (top != null) {
            return top.getActivatingPlayer().isOpponentOf(ai) && top.getApi() == ApiType.DestroyAll
                    && own.stream().filter(c -> ComputerUtil.predictCreatureWillDieThisTurn(ai, c, null)).count() >= 2;
        }
        return ai.getGame().getPhaseHandler().is(PhaseType.MAIN2, ai) && sum(own) + 60 * own.size() <= own.size() * (sum(deck) / deck.size());
    }

    // ------------------------------------------------------------------ Master Warcraft

    /** Before an opponent attacks with enough to hurt it badly: then nobody attacks. */
    private static boolean noAttack(final Player ai) {
        final PhaseHandler ph = ai.getGame().getPhaseHandler();
        if (!ai.getGame().getStack().isEmpty() || !ph.getPlayerTurn().isOpponentOf(ai) || !ph.is(PhaseType.COMBAT_BEGIN) && !ph.is(PhaseType.MAIN1)) {
            return false;
        }
        int damage = 0;
        for (final Card c : ph.getPlayerTurn().getCreaturesInPlay()) {
            damage += CombatUtil.canAttack(c, ai) ? c.getNetCombatDamage() : 0;
        }
        final int walls = CardLists.count(ai.getCreaturesInPlay(), Card::isUntapped);
        return damage >= Math.max(8, ai.getLife() * 2 / 3) && walls * 3 < damage;
    }
}
