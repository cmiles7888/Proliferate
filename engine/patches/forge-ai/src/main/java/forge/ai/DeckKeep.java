package forge.ai;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import forge.card.CardRules;
import forge.card.ColorSet;
import forge.card.MagicColor;
import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.game.card.Card;
import forge.game.card.CardCollection;
import forge.game.card.CardCollectionView;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.SpellAbility;
import forge.item.PaperCard;

/**
 * Proliferate (deck AI hints): the opening hand a deck's owner wants, "keep: a 1-drop creature, both colors; mulligan to 5".
 * <p>
 * It is one AI hint of the deck, {@code Keep$<need>;<need>...}, each need one of: {@code creature=N} (a creature of mana
 * value N), {@code spell=N} (any card but a land of mana value N), {@code card=<name>}, {@code lands>=N}, {@code colors}
 * (a land for every color of the deck's spells), and {@code min=N}: the smallest hand it mulligans to (default 5). A hand
 * with what is asked for is kept; one without it goes back until the next hand would be smaller than min, and then the
 * hand is kept. What goes to the bottom is never what the hand was kept for. Without lands or colors asked for, a hand
 * needs at least one land.
 */
public final class DeckKeep {
    private DeckKeep() {}

    public static final String PREFIX = "Keep$";
    static final int DEFAULT_MIN = 5;

    /** The needs of the player's deck and the smallest hand, or null when the deck has no keep rule. */
    record Rules(List<String> needs, int min) {}

    static Rules rules(final Player p) {
        final Deck deck = deckOf(p);
        if (deck == null) {
            return null;
        }
        for (final String h : deck.getAiHints()) {
            if (!h.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
                continue;
            }
            final List<String> needs = new ArrayList<>();
            int min = DEFAULT_MIN;
            for (final String part : h.substring(PREFIX.length()).split(";")) {
                final String n = part.trim();
                if (n.toLowerCase(java.util.Locale.ROOT).startsWith("min=")) {
                    try {
                        min = Math.max(1, Math.min(7, Integer.parseInt(n.substring(4).trim())));
                    } catch (final NumberFormatException e) {
                        // keep the default
                    }
                } else if (!n.isEmpty()) {
                    needs.add(n);
                }
            }
            return new Rules(needs, min);
        }
        return null;
    }

    /** Whether to keep this hand by the deck's own rule, or null when the deck has none (the AI's usual rule decides). */
    public static Boolean keep(final Player p, final CardCollectionView hand, final int cardsToReturn) {
        final Rules r = rules(p);
        if (r == null) {
            return null;
        }
        final int size = hand.size() - cardsToReturn;
        final List<Card> must = pieces(p, r, hand);
        if (must != null && must.size() <= size) {
            return true;
        }
        return size - 1 < r.min;   // the next hand would be smaller than the owner allows: this one it is
    }

    /** The cards to put on the bottom: the AI's own choice, with every card the hand was kept for swapped for another. */
    public static CardCollectionView toBottom(final Player p, final CardCollectionView hand, final int n, final CardCollectionView chosen) {
        final Rules r = rules(p);
        final List<Card> must = r == null ? null : pieces(p, r, hand);
        if (must == null) {
            return chosen;
        }
        final CardCollection out = new CardCollection(chosen);
        for (final Card c : must) {
            if (!out.contains(c)) {
                continue;
            }
            Card other = null;
            for (final Card o : hand) {
                if (!out.contains(o) && !must.contains(o) && (other == null || worse(o, other))) {
                    other = o;
                }
            }
            if (other != null) {
                out.remove(c);
                out.add(other);
            }
        }
        return out;
    }

    /** Which of two cards goes to the bottom first: the more expensive spell, then a land. */
    private static boolean worse(final Card a, final Card b) {
        if (a.isLand() != b.isLand()) {
            return !a.isLand();
        }
        return a.getCMC() > b.getCMC();
    }

    /** The cards of the hand that give what is asked for, or null when the hand doesn't have it. */
    static List<Card> pieces(final Player p, final Rules r, final CardCollectionView hand) {
        final Set<Card> must = new LinkedHashSet<>();
        boolean lands = false;
        for (final String need : r.needs) {
            final String low = need.toLowerCase(java.util.Locale.ROOT);
            final Card got;
            if (low.startsWith("creature=") || low.startsWith("spell=")) {
                final boolean creature = low.startsWith("creature=");
                final int mv = number(low.substring(low.indexOf('=') + 1));
                got = first(hand, must, c -> !c.isLand() && c.getCMC() == mv && (!creature || c.isCreature()));
            } else if (low.startsWith("card=")) {
                final String name = need.substring(5).trim();
                got = first(hand, must, c -> named(c, name));
            } else if (low.startsWith("lands>=")) {
                lands = true;
                final int want = number(low.substring(7));
                int have = 0;
                for (final Card c : must) {
                    have += c.isLand() ? 1 : 0;
                }
                while (have < want) {
                    final Card l = first(hand, must, Card::isLand);
                    if (l == null) {
                        return null;
                    }
                    must.add(l);
                    have++;
                }
                continue;
            } else if (low.equals("colors")) {
                lands = true;
                if (!colors(p, hand, must)) {
                    return null;
                }
                continue;
            } else {
                continue;   // a need this version doesn't know: not held against the hand
            }
            if (got == null) {
                return null;
            }
            must.add(got);
        }
        if (!lands && must.stream().noneMatch(Card::isLand)) {
            final Card l = first(hand, must, Card::isLand);
            if (l == null) {
                return null;
            }
            must.add(l);
        }
        return new ArrayList<>(must);
    }

    /** Adds lands of the hand until every color of the deck's spells is made by one; false when the hand can't. */
    private static boolean colors(final Player p, final CardCollectionView hand, final Set<Card> must) {
        final Set<Byte> left = new LinkedHashSet<>();
        for (final byte color : MagicColor.WUBRG) {
            if (deckColors(p).hasAnyColor(color)) {
                left.add(color);
            }
        }
        for (final Card c : must) {
            left.removeIf(color -> makes(c, color));
        }
        while (!left.isEmpty()) {
            Card best = null;
            int bestCount = 0;
            for (final Card c : hand) {
                if (must.contains(c) || !c.isLand()) {
                    continue;
                }
                int n = 0;
                for (final byte color : left) {
                    n += makes(c, color) ? 1 : 0;
                }
                if (n > bestCount) {
                    best = c;
                    bestCount = n;
                }
            }
            if (best == null) {
                return false;
            }
            must.add(best);
            final Card b = best;
            left.removeIf(color -> makes(b, color));
        }
        return true;
    }

    /** Whether the land makes mana of this color. */
    private static boolean makes(final Card land, final byte color) {
        if (!land.isLand()) {
            return false;
        }
        final String shortColor = MagicColor.toShortString(color);
        for (final SpellAbility sa : land.getManaAbilities()) {
            if (sa.canProduce(shortColor)) {
                return true;
            }
        }
        return false;
    }

    /** The colors of the deck's spells (its lands left out). */
    private static ColorSet deckColors(final Player p) {
        final Deck deck = deckOf(p);
        byte colors = 0;
        if (deck != null && deck.has(DeckSection.Main)) {
            for (final PaperCard pc : deck.get(DeckSection.Main).toFlatList()) {
                final CardRules rules = pc.getRules();
                if (rules != null && !rules.getType().isLand()) {
                    colors |= rules.getColor().getColor();
                }
            }
        }
        return ColorSet.fromMask(colors);
    }

    private static Card first(final CardCollectionView hand, final Set<Card> taken, final java.util.function.Predicate<Card> ok) {
        for (final Card c : hand) {
            if (!taken.contains(c) && ok.test(c)) {
                return c;
            }
        }
        return null;
    }

    private static boolean named(final Card c, final String name) {
        if (name.equalsIgnoreCase(c.getName())) {
            return true;
        }
        final CardRules rules = c.getRules();
        return rules != null && (name.equalsIgnoreCase(rules.getName())
                || rules.getMainPart() != null && name.equalsIgnoreCase(rules.getMainPart().getName())
                || rules.getOtherPart() != null && name.equalsIgnoreCase(rules.getOtherPart().getName()));
    }

    private static int number(final String s) {
        try {
            return Integer.parseInt(s.trim());
        } catch (final NumberFormatException e) {
            return -1;
        }
    }

    private static Deck deckOf(final Player p) {
        try {
            if (p == null || p.getGame() == null || p.getGame().getMatch() == null) {
                return null;
            }
            final RegisteredPlayer rp = p.getRegisteredPlayer();
            return rp == null ? null : rp.getDeck();
        } catch (final RuntimeException e) {
            return null;
        }
    }
}
