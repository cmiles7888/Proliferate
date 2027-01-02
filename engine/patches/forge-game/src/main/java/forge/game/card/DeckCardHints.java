package forge.game.card;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import forge.card.CardRules;
import forge.card.CardStateName;
import forge.card.ICardFace;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.zone.ZoneType;

/**
 * Proliferate (deck AI hints): card SVars that a deck gives its own cards, so the AI plays them the way the deck's owner
 * asked ("sacrifice this one first", "never discard it", "cast it early").
 * <p>
 * They are kept in the deck's AI hints ({@link Deck#getAiHints()}), one per card and SVar:
 * {@code CardSVar$<card name>$<SVar>$<value>}, for example {@code CardSVar$Sakura-Tribe Elder$SacMe$5}. The SVars are
 * the ones the AI already reads from card scripts (SacMe, DiscardMe, DoNotDiscardIfAble, AIPriorityModifier, MustAttack,
 * PlayMain1, AmbushAI, PlayBeforeLandDrop, AIEvaluationModifier, IsReanimatorCard), and two that only our AI patches
 * read (AIKeepHome in AiAttackController, AINeverSacrifice in ComputerUtil).
 * <p>
 * A hint may hold only while something is true: a fifth part, {@code CardSVar$<card>$MustAttack$True$speed<4}
 * ("always attack until max speed"). A condition is one of speed, turn (the owner's own turns, this one counted), life
 * and opplife (the opponent with the least life), compared with {@code < <= > >= =} to a number; or a number of cards,
 * {@code me:Battlefield:Creature.withFlying>=2} (whose: me or opp, the opponents together; a zone; Forge's valid cards,
 * alternatives split by commas); several joined with {@code &} all have to hold. While it is false the
 * card has the SVar its script gives it (or none); {@link #refresh} looks again at the start of every phase.
 * <p>
 * Forge builds a card again from its paper card each time it changes zone, so the SVars are put on in
 * {@link CardFactory#getCard}: every new copy of the card, in the real game and in the AI's simulated copies of it (they
 * keep the same deck), has them.
 */
public final class DeckCardHints {
    private DeckCardHints() {}

    /** The start of a card hint in a deck's AI hints. */
    public static final String PREFIX = "CardSVar$";
    /** The SVar that keeps what the card's script had, before a hint with a condition changed it ("" = nothing). */
    private static final String ORIGINAL = "ProliferateScript_";
    private static final Pattern WHEN = Pattern.compile("(speed|turn|life|opplife)\\s*(<=|>=|<|>|=)\\s*(\\d+)");
    /** How many cards: whose (me, opp), in which zone, of which kind (Forge's valid cards, "Creature.withFlying", "Land"). */
    private static final Pattern COUNT = Pattern.compile("(me|opp):([A-Za-z]+):(.+?)(<=|>=|<|>|=)(\\d+)");

    /** One card hint: card name, SVar, value, condition (null: always). */
    private record Hint(String card, String svar, String value, String when) {}

    /** The hints of each deck, read once per version of its AI hints. */
    private static final Map<Deck, Object[]> READ = Collections.synchronizedMap(new WeakHashMap<>());

    /** Puts the SVars the owner's deck has for this card on every state of the card. */
    public static void apply(final Card c, final Player owner) {
        if (c == null || owner == null) {
            return;
        }
        final List<Hint> hints = hintsOf(owner);
        if (hints.isEmpty()) {
            return;
        }
        // a hint with no condition first; one that holds now goes over it, one that doesn't gives back what was there
        for (final Hint h : hints) {
            if (h.when == null && named(c, h.card)) {
                for (final CardStateName s : c.getStates()) {
                    c.getState(s).setSVar(h.svar, h.value);
                }
            }
        }
        for (final Hint h : hints) {
            if (h.when == null || !named(c, h.card)) {
                continue;
            }
            final boolean holds = holds(h.when, owner, c);
            for (final CardStateName s : c.getStates()) {
                final CardState st = c.getState(s);
                if (!st.hasSVar(ORIGINAL + h.svar)) {
                    st.setSVar(ORIGINAL + h.svar, st.hasSVar(h.svar) ? st.getSVar(h.svar) : "");
                }
                if (holds) {
                    st.setSVar(h.svar, h.value);
                } else if (!othersHold(hints, h, c, owner)) {
                    final String was = st.getSVar(ORIGINAL + h.svar);
                    if (was.isEmpty()) {
                        st.removeSVar(h.svar);
                    } else {
                        st.setSVar(h.svar, was);
                    }
                }
            }
        }
    }

    /** Whether another hint for the same card and SVar holds (with no condition, or with one that is true now). */
    private static boolean othersHold(final List<Hint> hints, final Hint h, final Card c, final Player owner) {
        for (final Hint o : hints) {
            if (o != h && o.svar.equalsIgnoreCase(h.svar) && named(c, o.card) && (o.when == null || holds(o.when, owner, c))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Looks again at the hints that hold only sometimes, on the cards of every player whose deck has such hints (those
     * in play, in hand, in the graveyard, in exile and in the command zone; a card drawn gets them as it is made).
     */
    public static void refresh(final Game game) {
        if (game == null) {
            return;
        }
        for (final Player p : game.getPlayers()) {
            final List<Hint> hints = hintsOf(p);
            boolean some = false;
            for (final Hint h : hints) {
                some |= h.when != null;
            }
            if (!some) {
                continue;
            }
            for (final Card c : p.getCardsIn(ZoneType.listValueOf("Battlefield,Hand,Graveyard,Exile,Command"))) {
                if (c.getOwner() == p) {
                    apply(c, p);
                }
            }
        }
    }

    /** Whether a condition ("speed<4", "me:Battlefield:Land>=4", several joined with &) holds for the player now. */
    static boolean holds(final String when, final Player p, final Card card) {
        for (final String one : when.split("&")) {
            if (!holdsOne(one.trim(), p, card)) {
                return false;
            }
        }
        return true;
    }

    /** One condition; an unknown one never holds. */
    private static boolean holdsOne(final String when, final Player p, final Card card) {
        final Matcher count = COUNT.matcher(when);
        if (count.matches()) {
            final ZoneType zone = ZoneType.smartValueOf(count.group(2));
            if (zone == null) {
                return false;
            }
            final List<Player> whose = new ArrayList<>();
            if (count.group(1).equals("me")) {
                whose.add(p);
            } else {
                whose.addAll(p.getOpponents());
            }
            final String valid = count.group(3);   // a card's name may have a comma in it: only kinds are split
            final String[] kinds = valid.startsWith("Card.named") ? new String[] { valid } : valid.split(",");
            int now = 0;
            for (final Player w : whose) {
                now += CardLists.getValidCards(w.getCardsIn(zone), kinds, p, card, null).size();
            }
            return compare(now, count.group(4), Integer.parseInt(count.group(5)));
        }
        final Matcher m = WHEN.matcher(when.toLowerCase(java.util.Locale.ROOT));
        if (!m.matches()) {
            return false;
        }
        final int want = Integer.parseInt(m.group(3));
        final int now;
        switch (m.group(1)) {
            case "speed": now = p.getSpeed(); break;
            case "turn": now = p.getTurn(); break;
            case "life": now = p.getLife(); break;
            default: {
                int least = Integer.MAX_VALUE;
                for (final Player o : p.getOpponents()) {
                    least = Math.min(least, o.getLife());
                }
                now = least == Integer.MAX_VALUE ? 0 : least;
            }
        }
        return compare(now, m.group(2), want);
    }

    private static boolean compare(final int now, final String op, final int want) {
        switch (op) {
            case "<": return now < want;
            case "<=": return now <= want;
            case ">": return now > want;
            case ">=": return now >= want;
            default: return now == want;
        }
    }

    /** The card hints of the player's deck, read once per version of its AI hints; empty when there are none. */
    private static List<Hint> hintsOf(final Player owner) {
        final Deck deck;
        try {
            if (owner.getGame() == null || owner.getGame().getMatch() == null) {
                return Collections.emptyList();
            }
            final RegisteredPlayer rp = owner.getRegisteredPlayer();
            deck = rp == null ? null : rp.getDeck();
        } catch (final RuntimeException e) {   // indexOf -1 while a player is still being made
            return Collections.emptyList();
        }
        if (deck == null || deck.getAiHints().isEmpty()) {
            return Collections.emptyList();
        }
        final Set<String> all = deck.getAiHints();
        final int version = all.hashCode();
        final Object[] known = READ.get(deck);
        if (known != null && (Integer) known[0] == version) {
            @SuppressWarnings("unchecked") final List<Hint> l = (List<Hint>) known[1];
            return l;
        }
        final List<Hint> l = new ArrayList<>();
        for (final String h : all) {
            if (!h.regionMatches(true, 0, PREFIX, 0, PREFIX.length())) {
                continue;
            }
            final String[] part = h.substring(PREFIX.length()).split("\\$", 4);
            if (part.length < 3 || part[0].isBlank() || part[1].isBlank()) {
                continue;
            }
            l.add(new Hint(part[0].trim(), part[1].trim(), part[2].trim(), part.length > 3 && !part[3].isBlank() ? part[3].trim() : null));
        }
        READ.put(deck, new Object[] { version, l });
        return l;
    }

    /** The card's own name, or the name of one of its faces (a hint may name "Fable of the Mirror-Breaker"). */
    private static boolean named(final Card c, final String name) {
        if (name.isEmpty()) {
            return false;
        }
        final CardRules rules = c.getRules();
        if (rules == null) {
            return name.equalsIgnoreCase(c.getName());
        }
        if (name.equalsIgnoreCase(rules.getName())) {
            return true;
        }
        final ICardFace main = rules.getMainPart(), other = rules.getOtherPart();
        return main != null && name.equalsIgnoreCase(main.getName()) || other != null && name.equalsIgnoreCase(other.getName());
    }
}
