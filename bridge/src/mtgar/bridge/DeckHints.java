// mtg-ar bridge. Copyright (C) 2027 Proliferate contributors. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

import forge.deck.Deck;
import forge.deck.DeckSection;
import forge.item.PaperCard;

/**
 * Deck AI hints: what a deck is about and how the AI should play some of its cards, written by the deck's owner.
 * <p>
 * They are kept beside the deck file, in "&lt;deck file&gt;.ai" (x.txt -&gt; x.txt.ai), so they move with the deck when it is
 * renamed, deleted or restored (AppServer's side files), and the deck file itself stays a plain list that any site can
 * read. The file is plain text that people may write by hand, or that a chatbot writes for them (see {@link #prompt}). A
 * deck has any number of hints, each with the owner's own words (any language) and the rules that came from them; the AI
 * is told all of them together ({@link #combine}):
 * <pre>
 *   [hint]
 *   words: Quiero que sacrifique los elfos primero y que nunca descarte el Craterhoof
 *   card: Sakura-Tribe Elder = sacrifice first
 *   card: Craterhoof Behemoth = never discard
 *
 *   [hint]
 *   deck: combo
 * </pre>
 * When a deck is read for a game ({@link DeckImport#read}) the hints go into the Forge deck's own AI hints
 * ({@link Deck#getAiHints()}): "Plan$&lt;archetype&gt;" for the deck, read by the Strong AI's deck plan, and
 * "CardSVar$&lt;card&gt;$&lt;SVar&gt;$&lt;value&gt;" for each card, which the engine puts on every copy of that card
 * (forge.game.card.DeckCardHints). The card hints are SVars the AI already reads from card scripts, with the values
 * Forge's own cards use, except AIPriorityModifier: Forge's cards use 9, but for creatures the AI mixes the priority
 * with how good each creature is, and 9 did not put a Grizzly Bears before a Colossal Dreadmaw; 30 does. Some are our own,
 * read by our engine patches: AIKeepHome (AiAttackController.shouldAttack), AINeverSacrifice (ComputerUtil's
 * sacrifice choices) and AIChooseType ("choose Elemental": ComputerUtil.chooseSomeType). AIEvaluationModifier is added to what a creature is worth (a 2/2 is about 150).
 */
final class DeckHints {
    private DeckHints() {}

    /** The side file of a deck file: "x.txt" -> "x.txt.ai". */
    static final String EXT = ".ai";

    /** One hint the owner can give a card, and what the AI is told for it. group: hints of one group exclude each other. */
    enum CardHint {
        SACRIFICE_FIRST("sacrifice first", "SacMe", "5", "sacrifice",
                "When the AI has to sacrifice something, it picks this card before the others."),
        DISCARD_FIRST("discard first", "DiscardMe", "5", "discard",
                "When the AI has to discard, it throws this card away before the others."),
        NEVER_DISCARD("never discard", "DoNotDiscardIfAble", "True", "discard",
                "The AI keeps this card in hand when it has to discard, if it has anything else."),
        CAST_EARLY("cast early", "AIPriorityModifier", "30", "timing",
                "When the AI can cast several spells, this one goes first."),
        CAST_LATE("cast late", "AIPriorityModifier", "-30", "timing",
                "When the AI can cast several spells, this one waits until the others are cast."),
        ALWAYS_ATTACK("always attack", "MustAttack", "True", "attack",
                "The AI attacks with this creature whenever it can."),
        KEEP_HOME("keep home", "AIKeepHome", "True", "attack",
                "The AI keeps this creature back to block instead of attacking with it (an attack it has to make still happens)."),
        NEVER_SACRIFICE("never sacrifice", "AINeverSacrifice", "True", "sacrifice",
                "The AI never pays a cost by sacrificing this card, and when it has to sacrifice, it gives up everything else first."),
        CAST_BEFORE_COMBAT("cast before combat", "PlayMain1", "ALWAYS", "phase",
                "The AI casts this card in its first main phase, before it attacks, instead of after combat."),
        AMBUSH("ambush", "AmbushAI", "True", "phase",
                "For a creature with flash: the AI holds it and flashes it in as a surprise blocker, or at the end of the opponent's turn."),
        BEFORE_LAND_DROP("before land drop", "PlayBeforeLandDrop", "True", "land",
                "The AI casts this card before it plays its land for the turn (for cards that care about lands entering)."),
        KEY_CARD("key card", "AIEvaluationModifier", "300", "worth",
                "A creature the AI values far above its size: it keeps it out of bad trades and chump blocks, and gives up other creatures first."),
        EXPENDABLE("expendable", "AIEvaluationModifier", "-100", "worth",
                "A creature the AI values below its size: it trades it, chump-blocks with it and gives it up more readily."),
        CAST_AFTER_COMBAT("cast after combat", "AICastAfterCombat", "True", "phase",
                "The AI casts this card in its second main phase, after it has attacked, so the opponent blocks without seeing it."),
        NEVER_BLOCK("never block", "AINeverBlock", "True", "block",
                "The AI doesn't block with this creature (a block it has to make still happens)."),
        REANIMATION_SPELL("reanimation spell", "IsReanimatorCard", "True", "reanimate",
                "A spell that brings creatures back from the graveyard: the AI keeps it when it has to discard, and puts big creatures into its graveyard on purpose for it.");

        final String words, svar, value, group, about;

        CardHint(String words, String svar, String value, String group, String about) {
            this.words = words;
            this.svar = svar;
            this.value = value;
            this.group = group;
            this.about = about;
        }

        /** The hint these words name ("Sacrifice first", "sacrifice-first", "SACRIFICE_FIRST"), or null. */
        static CardHint of(String text) {
            String t = key(text);
            for (CardHint h : values()) if (key(h.words).equals(t) || key(h.name()).equals(t)) return h;
            return null;
        }
    }

    /**
     * A card hint with a value of its own: "choose Elemental" makes the AI name that type whenever the card asks for one
     * (Collective Inferno, Kindred Discovery, Cavern of Souls...). Read by our patch in ComputerUtil.chooseSomeType, which
     * takes it only when it is one of the types the card allows, and otherwise decides as before.
     */
    static final String CHOOSE = "choose";
    static final String CHOOSE_SVAR = "AIChooseType";
    static final String CHOOSE_ABOUT = "When this card asks for a type (a creature type, a land type...), the AI names this one, if the card allows it.";
    private static final java.util.regex.Pattern CHOOSE_WORDS =
            java.util.regex.Pattern.compile("(?i)(?:always\\s+)?(?:choose|pick|name)\\s+(?:the\\s+)?(?:type\\s+)?\"?(.+?)\"?(?:\\s+as\\s+(?:the\\s+|its\\s+)?(?:creature\\s+)?type)?");

    /** The type named by "choose X" (as Forge writes it: "elemental" -> "Elemental"), "" when the words aren't that hint, null for an unknown type. */
    static String chooseOf(String item) {
        java.util.regex.Matcher m = CHOOSE_WORDS.matcher(item.strip());
        if (!m.matches()) return "";
        String t = m.group(1).strip();
        if (!t.matches("[\\p{L}][\\p{L}' -]*")) return null;
        Set<String> known = new LinkedHashSet<>();
        try {
            known.addAll(forge.card.CardType.getAllCardTypes());
            known.addAll(forge.card.CardType.getSortedSubTypes());
        } catch (RuntimeException | LinkageError e) {
            // Forge's type lists not loaded: take the words as written
        }
        if (known.isEmpty()) {
            StringBuilder b = new StringBuilder();
            for (String w : t.split("\\s+")) b.append(b.length() == 0 ? "" : " ").append(Character.toUpperCase(w.charAt(0))).append(w.substring(1));
            return b.toString();
        }
        for (String k : known) if (key(k).equals(key(t))) return k;
        if (t.toLowerCase(Locale.ROOT).endsWith("s")) for (String k : known) if (key(k).equals(key(t.substring(0, t.length() - 1)))) return k;   // "Elementals"
        return null;
    }

    /** What a deck can be about: the Strong AI's deck plans (forge.ai.simulation.DeckPlan.Archetype). */
    static final Map<String, String> PLANS = new LinkedHashMap<>();
    static {
        PLANS.put("aggro", "Attacks early and often; the opponent's life counts more than its own.");
        PLANS.put("burn", "Damage spells straight at the opponent; every point of damage counts.");
        PLANS.put("control", "Answers threats and wins late; its own life counts more.");
        PLANS.put("combo", "Builds towards a combo; looks further ahead in every line.");
        PLANS.put("ramp", "Makes mana first, then casts big spells.");
        PLANS.put("lands", "Plays the long game around its lands.");
        PLANS.put("midrange", "A balanced deck: creatures and answers.");
    }

    /** The most combos a deck's hints name (the AI keeps at most three of the combos it finds itself, see ComboPlan). */
    static final int MAX_COMBOS = 5;

    /**
     * How the deck's AI plays: settings of Forge's AI profile (forge.ai.AiProps) that the deck gives its own player only
     * ("AiProp$NAME$value" in the deck's AI hints, read first by AiProfileUtil.getProperty). The values come from Forge's own
     * profiles: aggressive is Reckless's, cautious is Cautious's. group: styles of one group exclude each other.
     */
    enum Style {
        AGGRESSIVE("aggressive", "attack", "Attacks even where its creatures will trade with blockers, and uses pump and +1/+1 effects to attack.",
                "PLAY_AGGRO", "true", "CHANCE_TO_ATTACK_INTO_TRADE", "100", "ATTACK_INTO_TRADE_WHEN_TAPPED_OUT", "true", "USE_BERSERK_AGGRESSIVELY", "true"),
        CAUTIOUS("cautious", "attack", "Attacks only where its creatures come back alive; never into a block that kills them.",
                "PLAY_AGGRO", "false", "CHANCE_TO_ATTACK_INTO_TRADE", "0", "ATTACK_INTO_TRADE_WHEN_TAPPED_OUT", "false", "TRY_TO_AVOID_ATTACKING_INTO_CERTAIN_BLOCK", "true"),
        HOLD_TRICKS("hold tricks", "tricks", "Keeps pump spells and other combat tricks until blockers are declared.",
                "TRY_TO_HOLD_COMBAT_TRICKS_UNTIL_BLOCK", "true", "CHANCE_TO_HOLD_COMBAT_TRICKS_UNTIL_BLOCK", "100"),
        EARLY_TRICKS("early tricks", "tricks", "Casts combat tricks as soon as they help, without waiting for the blocks.",
                "TRY_TO_HOLD_COMBAT_TRICKS_UNTIL_BLOCK", "false"),
        TRADE_ON_BLOCKS("trade on blocks", "blocks", "Blocks to trade creatures whenever the trade is even or better.",
                "ENABLE_RANDOM_FAVORABLE_TRADES_ON_BLOCK", "true", "MIN_CHANCE_TO_RANDOMLY_TRADE_ON_BLOCK", "80", "MAX_CHANCE_TO_RANDOMLY_TRADE_ON_BLOCK", "100",
                "RANDOMLY_TRADE_EVEN_WHEN_HAVE_LESS_CREATS", "true"),
        KEEP_BLOCKERS("keep blockers", "blocks", "Blocks to survive and to stop big hits, but doesn't trade its creatures away.",
                "ENABLE_RANDOM_FAVORABLE_TRADES_ON_BLOCK", "false"),
        COUNTER_EVERYTHING("counter everything", "counter", "Counters any spell it can, the cheap ones too.",
                "MIN_SPELL_CMC_TO_COUNTER", "0", "CHANCE_TO_COUNTER_CMC_1", "100", "CHANCE_TO_COUNTER_CMC_2", "100", "CHANCE_TO_COUNTER_CMC_3", "100"),
        COUNTER_BIG("counter big spells", "counter", "Saves its counterspells for spells of mana value 4 or more (removal and counterspells are still countered).",
                "MIN_SPELL_CMC_TO_COUNTER", "4"),
        KEEP_MANA_OPEN("keep mana open", "mana", "Strong AI: prefers to pass with mana up for instants and counterspells over tapping out in its own turn.",
                "FLAT_MC_CONSIDER_HOLDING", "true", "FLAT_MC_HOLD_MANA_WEIGHT", "200"),
        TAP_OUT("tap out", "mana", "Strong AI: uses all its mana in its own turn instead of holding it up.",
                "FLAT_MC_CONSIDER_HOLDING", "false", "FLAT_MC_HOLD_MANA_WEIGHT", "30");

        final String words, group, about;
        /** Profile setting -> value, in order. */
        final Map<String, String> props = new LinkedHashMap<>();

        Style(String words, String group, String about, String... props) {
            this.words = words;
            this.group = group;
            this.about = about;
            for (int i = 0; i + 1 < props.length; i += 2) this.props.put(props[i], props[i + 1]);
        }

        /** The style these words name ("Hold tricks", "hold-tricks", "HOLD_TRICKS"), or null. */
        static Style of(String text) {
            String t = key(text);
            for (Style x : values()) if (key(x.words).equals(t) || key(x.name()).equals(t)) return x;
            return null;
        }
    }

    /**
     * A deck's hints: its plan ("" = worked out by the AI), its play styles, its combos (each the Forge names of two or
     * more cards that win or swing the game together), its win cards (to keep and protect) and the hints of each card,
     * by the card's Forge name.
     */
    record Hints(String plan, List<Style> styles, List<List<String>> combos, List<String> wins, Map<String, List<CardHint>> cards,
                 Map<String, List<Told>> when, List<String> keep, List<String> counters, Map<String, String> chooses) {
        static final Hints NONE = new Hints("", List.of(), Map.of());

        Hints(String plan, Map<String, List<CardHint>> cards) { this(plan, List.of(), cards); }

        Hints(String plan, List<Style> styles, Map<String, List<CardHint>> cards) { this(plan, styles, List.of(), List.of(), cards); }

        Hints(String plan, List<Style> styles, List<List<String>> combos, List<String> wins, Map<String, List<CardHint>> cards) {
            this(plan, styles, combos, wins, cards, Map.of(), List.of());
        }

        Hints(String plan, List<Style> styles, List<List<String>> combos, List<String> wins, Map<String, List<CardHint>> cards,
              Map<String, List<Told>> when, List<String> keep) {
            this(plan, styles, combos, wins, cards, when, keep, List.of());
        }

        Hints(String plan, List<Style> styles, List<List<String>> combos, List<String> wins, Map<String, List<CardHint>> cards,
              Map<String, List<Told>> when, List<String> keep, List<String> counters) {
            this(plan, styles, combos, wins, cards, when, keep, counters, Map.of());
        }

        Hints {
            plan = plan == null ? "" : plan;
            styles = styles == null ? List.of() : List.copyOf(styles);
            combos = combos == null ? List.of() : combos.stream().map(List::copyOf).toList();
            wins = wins == null ? List.of() : List.copyOf(wins);
            Map<String, List<CardHint>> copy = new LinkedHashMap<>();
            if (cards != null) cards.forEach((k, v) -> { if (v != null && !v.isEmpty()) copy.put(k, List.copyOf(v)); });
            cards = java.util.Collections.unmodifiableMap(copy);
            Map<String, List<Told>> w = new LinkedHashMap<>();
            if (when != null) when.forEach((k, v) -> { if (v != null && !v.isEmpty()) w.put(k, List.copyOf(v)); });
            when = java.util.Collections.unmodifiableMap(w);
            keep = keep == null ? List.of() : List.copyOf(keep);
            counters = counters == null ? List.of() : List.copyOf(counters);
            Map<String, String> ch = new LinkedHashMap<>();
            if (chooses != null) chooses.forEach((k, v) -> { if (v != null && !v.isBlank()) ch.put(k, v); });
            chooses = java.util.Collections.unmodifiableMap(ch);
        }

        boolean isEmpty() { return plan.isEmpty() && styles.isEmpty() && combos.isEmpty() && wins.isEmpty() && cards.isEmpty() && when.isEmpty() && keep.isEmpty() && counters.isEmpty() && chooses.isEmpty(); }

        /** Every hint of a card as the words parse reads, those with a condition too ("always attack until max speed"). */
        List<String> wordsOf(String card) {
            List<String> out = new ArrayList<>();
            for (CardHint x : cards.getOrDefault(card, List.of())) out.add(x.words);
            for (Told t : when.getOrDefault(card, List.of())) out.add(t.words());
            if (chooses.containsKey(card)) out.add(CHOOSE + " " + chooses.get(card));
            return out;
        }

        /** The cards with hints, in order, those with only hints with a condition too. */
        Set<String> hinted() {
            Set<String> all = new LinkedHashSet<>(cards.keySet());
            all.addAll(when.keySet());
            all.addAll(chooses.keySet());
            return all;
        }
    }

    /**
     * When a card hint holds: a condition the engine checks while the game goes on (forge.game.card.DeckCardHints):
     * code is what the engine reads ("speed<4"), words what the owner reads ("until max speed").
     */
    record When(String code, String words) {
        private static final java.util.regex.Pattern CODE = java.util.regex.Pattern.compile("(speed|turn|life|opplife)(<=|>=|<|>|=)(\\d+)");
        private static final java.util.regex.Pattern COUNT = java.util.regex.Pattern.compile("(me|opp):([A-Za-z]+):(.+?)(<=|>=|<|>|=)(\\d+)");

        /** Kinds of cards a condition can count, in the words of the owner (plural) and of Forge's valid cards. */
        static final Map<String, String> KINDS = new LinkedHashMap<>();
        static {
            KINDS.put("cards", "Card");
            KINDS.put("permanents", "Permanent");
            KINDS.put("lands", "Land");
            KINDS.put("creatures", "Creature");
            KINDS.put("flyers", "Creature.withFlying");
            KINDS.put("tokens", "Card.token");
            KINDS.put("artifacts", "Artifact");
            KINDS.put("enchantments", "Enchantment");
            KINDS.put("planeswalkers", "Planeswalker");
            KINDS.put("battles", "Battle");
            KINDS.put("instants or sorceries", "Instant,Sorcery");
            KINDS.put("instants", "Instant");
            KINDS.put("sorceries", "Sorcery");
            KINDS.put("legendary permanents", "Permanent.Legendary");
            KINDS.put("equipment", "Equipment");
            KINDS.put("auras", "Aura");
            KINDS.put("vehicles", "Vehicle");
        }
        private static final Map<String, String> WORDS = Map.of("one", "1", "two", "2", "three", "3", "four", "4", "five", "5",
                "six", "6", "seven", "7", "eight", "8", "nine", "9", "ten", "10");

        /** The condition these words name, or null; "a and b" is both. card finds a card by name (null: not a card). */
        static When of(String text, java.util.function.Function<String, String> card) {
            List<When> all = new ArrayList<>();
            for (String part : text.split("\\s+and\\s+(?=(while|when|with|from|until|before|after|at|if|once|only|as long as|the|my|i )\\b)")) {
                When w = one(part, card);
                if (w == null) return null;
                all.add(w);
            }
            if (all.size() == 1) return all.get(0);
            return new When(String.join("&", all.stream().map(When::code).toList()), String.join(" and ", all.stream().map(When::words).toList()));
        }

        private static When one(String text, java.util.function.Function<String, String> card) {
            String raw = text.strip().replaceAll("\\s+", " ");
            // a card by its name: "while Colossal Dreadmaw is in play", "while I control Colossal Dreadmaw", "while the opponent controls X"
            java.util.regex.Matcher c = java.util.regex.Pattern.compile("(?i)(?:only )?(?:while|when|if|as long as|with) (?:i control |i have )?(.+?) (is |are )?(not )?(?:in play|on the battlefield)")
                    .matcher(raw);
            if (c.matches() && card != null && kind(c.group(1)) == null) {
                String name = card.apply(c.group(1).strip());
                if (name != null) return code("me:Battlefield:Card.named" + name + (c.group(3) != null ? "=0" : ">=1"));
            }
            c = java.util.regex.Pattern.compile("(?i)(?:only )?(?:while|when|if|as long as) (?:i control|i have) (.+)").matcher(raw);
            if (c.matches() && card != null && kind(c.group(1)) == null && !c.group(1).matches("(?i)(no|an?|\\d+|one|two|three|four|five|six|seven|fewer|at least|more) .*")) {
                String name = card.apply(c.group(1).strip());
                if (name != null) return code("me:Battlefield:Card.named" + name + ">=1");
            }
            c = java.util.regex.Pattern.compile("(?i)(?:only )?(?:while|when|if|as long as) (?:the )?opponent (?:controls|has) (?!no |an? |\\d|fewer |at least |more )(.+?)( in play| on the battlefield)?").matcher(raw);
            if (c.matches() && card != null && kind(c.group(1)) == null) {
                String name = card.apply(c.group(1).strip());
                if (name != null) return code("opp:Battlefield:Card.named" + name + ">=1");
            }

            c = java.util.regex.Pattern.compile("(?i)(?:only )?(?:while|when|if|as long as) (?:the )?opponent (?:doesn't|does not|don't) control (.+)").matcher(raw);
            if (c.matches() && card != null && kind(c.group(1)) == null) {
                String name = card.apply(c.group(1).strip());
                if (name != null) return code("opp:Battlefield:Card.named" + name + "=0");
            }

            String t = " " + raw.toLowerCase(Locale.ROOT).replaceAll("(\\d+)\\s*\\+", "$1 or more ").replaceAll("[^a-z0-9 ]+", " ").strip() + " ";
            for (Map.Entry<String, String> e : WORDS.entrySet()) t = t.replace(" " + e.getKey() + " ", " " + e.getValue() + " ");
            t = t.replaceAll("\\s+", " ").strip();
            t = t.replaceFirst("^(only )?(while|when|once|if|as long as) ", "").replaceFirst(" only$", "");
            java.util.regex.Matcher m;
            if (t.matches("(until|before) (max|maximum|full|top) speed")) return code("speed<4");
            if (t.matches("(at|after|from|with|on) (max|maximum|full|top) speed|(max|maximum|full|top) speed|speed is (max|maximum|4)")) return code("speed>=4");
            if ((m = p("(until|before) speed (\\d)").matcher(t)).matches()) return code("speed<" + m.group(2));
            if ((m = p("(from|at) speed (\\d)( or more)?").matcher(t)).matches()) return code("speed>=" + m.group(2));
            if ((m = p("(from|starting|starting on|on or after) (my )?turn (\\d+)( on)?").matcher(t)).matches()) return code("turn>=" + m.group(3));
            if ((m = p("after (my )?turn (\\d+)").matcher(t)).matches()) return code("turn>=" + (Integer.parseInt(m.group(2)) + 1));
            if ((m = p("(before|until) (my )?turn (\\d+)").matcher(t)).matches()) return code("turn<" + m.group(3));
            if ((m = p("(my )?life (is )?(above|over|more than) (\\d+)").matcher(t)).matches()) return code("life>" + m.group(4));
            if ((m = p("(my )?life (is )?(below|under|less than) (\\d+)").matcher(t)).matches()) return code("life<" + m.group(4));
            if ((m = p("(my )?life (is )?(\\d+) or (less|lower|below)").matcher(t)).matches()) return code("life<=" + m.group(3));
            if ((m = p("(my )?life (is )?(\\d+) or (more|higher|above)").matcher(t)).matches()) return code("life>=" + m.group(3));
            if ((m = p("(the )?(opponent|opponent s life|their life)( is)?( at)? (\\d+) or (less|lower|below)").matcher(t)).matches()) return code("opplife<=" + m.group(5));
            if ((m = p("(the )?(opponent|opponent s life|their life)( is)? (above|over|more than) (\\d+)").matcher(t)).matches()) return code("opplife>" + m.group(5));
            if ((m = p("(the )?(opponent|opponent s life|their life)( is)? (below|under|less than) (\\d+)").matcher(t)).matches()) return code("opplife<" + m.group(5));
            // lands as a mana count: "from 4 lands", "before 4 lands"
            if ((m = p("from (\\d+) lands?").matcher(t)).matches()) return code("me:Battlefield:Land>=" + m.group(1));
            if ((m = p("(before|until) (\\d+) lands?").matcher(t)).matches()) return code("me:Battlefield:Land<" + m.group(2));
            // cards in hand
            if (t.matches("(with |i have )?(an empty hand|no cards in (my )?hand|my hand is empty)")) return code("me:Hand:Card=0");
            if ((m = p("(with |i have )?(\\d+) or more cards in (my )?hand").matcher(t)).matches()) return code("me:Hand:Card>=" + m.group(2));
            if ((m = p("(with |i have )?(\\d+) or (fewer|less) cards in (my )?hand").matcher(t)).matches()) return code("me:Hand:Card<=" + m.group(2));
            if ((m = p("(with |i have )?(fewer|less) than (\\d+) cards in (my )?hand").matcher(t)).matches()) return code("me:Hand:Card<" + m.group(3));
            // a number of a kind of cards: mine in play or in my graveyard, or the opponent's in play
            String who = "me", zone = "Battlefield", rest = null;
            if ((m = p("(the )?opponent (has|controls) (.+?)( in play| on the battlefield)?").matcher(t)).matches()) { who = "opp"; rest = m.group(3); }
            else if ((m = p("(with |i have |i control )(.+?) in (my )?graveyard").matcher(t)).matches()) { zone = "Graveyard"; rest = m.group(2); }
            else if ((m = p("(with |i have |i control )(.+?)( in play| on the battlefield)?").matcher(t)).matches()) rest = m.group(2);
            if (rest == null) return null;
            String op = null, n = null, what = null;
            if ((m = p("no (.+)").matcher(rest)).matches()) { op = "="; n = "0"; what = m.group(1); }
            else if ((m = p("(at least )?(\\d+) or more (.+)").matcher(rest)).matches()) { op = ">="; n = m.group(2); what = m.group(3); }
            else if ((m = p("at least (\\d+) (.+)").matcher(rest)).matches()) { op = ">="; n = m.group(1); what = m.group(2); }
            else if ((m = p("(\\d+) or (fewer|less) (.+)").matcher(rest)).matches()) { op = "<="; n = m.group(1); what = m.group(3); }
            else if ((m = p("(fewer|less) than (\\d+) (.+)").matcher(rest)).matches()) { op = "<"; n = m.group(2); what = m.group(3); }
            else if ((m = p("more than (\\d+) (.+)").matcher(rest)).matches()) { op = ">"; n = m.group(1); what = m.group(2); }
            else if ((m = p("(an?|any) (.+)").matcher(rest)).matches()) { op = ">="; n = "1"; what = m.group(2); }
            else if ((m = p("(\\d+) (.+)").matcher(rest)).matches()) { op = ">="; n = m.group(1); what = m.group(2); }
            else { op = ">="; n = "1"; what = rest; }
            String valid = kind(what);
            if (valid == null) return null;
            return code(who + ":" + zone + ":" + valid + op + n);
        }

        private static java.util.regex.Pattern p(String re) { return java.util.regex.Pattern.compile(re); }

        /** Forge's valid cards for these words ("creatures", "a flyer", "goblins"), or null. */
        static String kind(String words) {
            String w = words.toLowerCase(Locale.ROOT).replaceAll("[^a-z ]+", " ").replaceAll("\\s+", " ").strip();
            if (w.equals("creatures with flying") || w.equals("creature with flying") || w.equals("flying creatures") || w.equals("flyer")) return "Creature.withFlying";
            if (w.equals("legends") || w.equals("legendary permanent") || w.equals("legendaries")) return "Permanent.Legendary";
            if (w.equals("instant or sorcery") || w.equals("instants and sorceries")) return "Instant,Sorcery";
            for (Map.Entry<String, String> e : KINDS.entrySet()) {
                String plural = e.getKey(), one = singular(plural);
                if (w.equals(plural) || w.equals(one)) return e.getValue();
            }
            // any other type of the game: "goblins", "an elf", "treasures", "sagas"
            String one = singular(w);
            String type = one.isEmpty() ? "" : Character.toUpperCase(one.charAt(0)) + one.substring(1);
            if (!type.isEmpty() && !type.contains(" ") && (forge.card.CardType.isASubType(type) || forge.card.CardType.isACreatureType(type))) return type;
            return null;
        }

        /** The owner's words for these valid cards, plural ("creatures"), or the valid cards themselves. */
        static String kindWords(String valid) {
            for (Map.Entry<String, String> e : KINDS.entrySet()) if (e.getValue().equals(valid)) return e.getKey();
            String w = valid.toLowerCase(Locale.ROOT);
            return w.endsWith("f") ? w.substring(0, w.length() - 1) + "ves" : w.endsWith("s") || w.endsWith("x") || w.endsWith("ch") ? w + "es" : w + "s";
        }

        private static String singular(String w) {
            if (w.endsWith("ves")) return w.substring(0, w.length() - 3) + "f";   // elves, dwarves
            if (w.endsWith("ies")) return w.substring(0, w.length() - 3) + "y";   // sorceries
            if (w.endsWith("ches") || w.endsWith("xes") || w.endsWith("sses")) return w.substring(0, w.length() - 2);
            if (w.endsWith("s") && !w.endsWith("ss")) return w.substring(0, w.length() - 1);
            return w;
        }

        /** The condition with this code ("speed<4", "me:Battlefield:Land>=4", several joined with &), with the words for it. */
        static When code(String code) {
            if (code.contains("&")) {
                List<String> words = new ArrayList<>();
                for (String one : code.split("&")) {
                    When w = code(one);
                    if (w == null) return null;
                    words.add(w.words());
                }
                return new When(code, String.join(" and ", words));
            }
            java.util.regex.Matcher count = COUNT.matcher(code);
            if (count.matches()) return new When(code, countWords(count.group(1), count.group(2), count.group(3), count.group(4), Integer.parseInt(count.group(5))));
            java.util.regex.Matcher m = CODE.matcher(code);
            if (!m.matches()) return null;
            String what = m.group(1), op = m.group(2);
            int n = Integer.parseInt(m.group(3));
            String words = switch (what) {
                case "speed" -> op.equals("<") && n == 4 ? "until max speed" : op.equals(">=") && n == 4 ? "at max speed"
                        : op.equals("<") ? "until speed " + n : op.equals(">=") ? "from speed " + n : "while speed " + op + " " + n;
                case "turn" -> op.equals(">=") ? "from turn " + n : op.equals("<") ? "before turn " + n : "while turn " + op + " " + n;
                case "life" -> op.equals(">") ? "while my life is above " + n : op.equals("<") ? "while my life is below " + n
                        : op.equals("<=") ? "while my life is " + n + " or less" : op.equals(">=") ? "while my life is " + n + " or more" : "while my life is " + n;
                default -> op.equals("<=") ? "when the opponent is at " + n + " or less" : op.equals(">") ? "while the opponent is above " + n
                        : op.equals("<") ? "when the opponent is below " + n : op.equals(">=") ? "while the opponent is at " + n + " or more" : "when the opponent is at " + n;
            };
            return new When(code, words);
        }

        private static String countWords(String who, String zone, String valid, String op, int n) {
            if (valid.startsWith("Card.named")) {
                String name = valid.substring("Card.named".length());
                boolean none = op.equals("=") && n == 0 || op.equals("<") && n == 1;
                return who.equals("opp") ? (none ? "while the opponent doesn't control " + name : "while the opponent controls " + name)
                        : none ? "while " + name + " is not in play" : "while " + name + " is in play";
            }
            String how = op.equals("=") && n == 0 ? "no" : op.equals(">=") ? n + "+" : op.equals("<") ? "fewer than " + n : op.equals("<=") ? n + " or fewer"
                    : op.equals(">") ? "more than " + n : "exactly " + n;
            if (zone.equals("Hand")) return n == 0 && op.equals("=") ? "with an empty hand" : "with " + how + " cards in hand";
            if (zone.equals("Battlefield") && who.equals("me") && valid.equals("Land") && (op.equals(">=") || op.equals("<")))
                return op.equals(">=") ? "from " + n + " lands" : "before " + n + " lands";
            String kind = kindWords(valid);
            if (who.equals("opp")) return "while the opponent has " + how + " " + kind;
            return zone.equals("Graveyard") ? "with " + how + " " + kind + " in my graveyard" : "with " + how + " " + kind;
        }

        /** The opposite condition ("then keep home" after "always attack until max speed" holds at max speed); null for several. */
        When not() {
            if (code.contains("&")) return null;
            java.util.regex.Matcher count = COUNT.matcher(code);
            String head, op, n;
            java.util.regex.Matcher m = CODE.matcher(code);
            if (count.matches()) { head = count.group(1) + ":" + count.group(2) + ":" + count.group(3); op = count.group(4); n = count.group(5); }
            else if (m.matches()) { head = m.group(1); op = m.group(2); n = m.group(3); }
            else return null;
            if (op.equals("=") && n.equals("0")) return code(head + ">=1");
            String not = switch (op) { case "<" -> ">="; case ">=" -> "<"; case ">" -> "<="; case "<=" -> ">"; default -> null; };
            return not == null ? null : code(head + not + n);
        }
    }

    /** A card hint that holds only while a condition is true. */
    record Told(CardHint hint, When when) {
        String words() { return hint.words + " " + when.words(); }
    }

    /** A card by name for a condition or a counter line: the deck's own first, then any card of the game; null when none. */
    static java.util.function.Function<String, String> cardFinder(Map<String, String> names) {
        return name -> {
            String n = name.strip().replaceAll("^\"|\"$", "");
            if (names != null && names.get(key(n)) != null) return names.get(key(n));
            try {
                forge.card.CardDb db = forge.StaticData.instance().getCommonCards();
                PaperCard pc = db.getCard(n);
                if (pc == null) {
                    StringBuilder t = new StringBuilder();
                    for (String w : n.split(" ")) t.append(t.length() == 0 ? "" : " ").append(w.isEmpty() ? w : Character.toUpperCase(w.charAt(0)) + w.substring(1));
                    pc = db.getCard(t.toString());
                }
                return pc == null ? null : pc.getName();
            } catch (RuntimeException e) {
                return null;
            }
        };
    }

    /**
     * A card line's hints, one per item: split at commas and semicolons, and at "and" only where a hint (or "then")
     * follows, so a condition keeps its own "and" ("always attack while I have 2+ goblins and my life is above 5").
     */
    static List<String> splitHints(String text) {
        List<String> out = new ArrayList<>();
        for (String part : text.split("[,;]")) {
            String[] bits = part.split("\\s+and\\s+");
            StringBuilder cur = new StringBuilder(bits[0]);
            for (int i = 1; i < bits.length; i++) {
                String next = bits[i].strip();
                String low = next.toLowerCase(Locale.ROOT);
                if (low.startsWith("then ") || hintAtStart(next) != null || CardHint.of(next) != null) { out.add(cur.toString()); cur = new StringBuilder(next); }
                else cur.append(" and ").append(next);
            }
            out.add(cur.toString());
        }
        return out;
    }

    /** A card hint at the start of these words, with the rest of them; null when none is. */
    private static Object[] hintAtStart(String text) {
        String t = text.strip().toLowerCase(Locale.ROOT).replaceAll("\\s+", " ");
        CardHint best = null;
        for (CardHint h : CardHint.values()) {
            if ((t.equals(h.words) || t.startsWith(h.words + " ")) && (best == null || h.words.length() > best.words.length())) best = h;
        }
        return best == null ? null : new Object[] { best, t.substring(best.words.length()).strip() };
    }

    /** The needs of an opening hand in these words ("a 1-drop creature, both colors, mulligan to 5"); problems go to the list. */
    static List<String> keepOf(String text, Map<String, String> names, int line, List<String> problems) {
        List<String> out = new ArrayList<>();
        for (String raw : text.split("[,;]| and ")) {
            String w = raw.strip();
            if (w.isEmpty()) continue;
            String t = " " + w.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9+]+", " ").strip() + " ";
            t = t.replace(" one ", " 1 ").replace(" two ", " 2 ").replace(" three ", " 3 ").replace(" four ", " 4 ").replace(" five ", " 5 ")
                    .replace(" six ", " 6 ").replace(" seven ", " 7 ").strip().replaceFirst("^(a|an|at least a|at least an|some) ", "");
            java.util.regex.Matcher m;
            String need = null;
            if ((m = java.util.regex.Pattern.compile("(mulligan )?(down )?(to|until) (\\d)( cards?)?").matcher(t)).matches()) need = "min=" + m.group(4);
            else if ((m = java.util.regex.Pattern.compile("(\\d) ?(drop|mana|cost) creature|creature (with|of|that costs) (mana value |cmc |mv )?(\\d)( mana)?").matcher(t)).matches())
                need = "creature=" + (m.group(1) != null ? m.group(1) : m.group(5));
            else if ((m = java.util.regex.Pattern.compile("(\\d) ?(drop|mana spell|cost spell)|spell (with|of) (mana value |cmc |mv )?(\\d)").matcher(t)).matches())
                need = "spell=" + (m.group(1) != null ? m.group(1) : m.group(5));
            else if (t.matches("(both|all|all the|all my|every|each|the 2|2) (deck s )?colou?rs?( of the deck)?|colou?rs of the deck|(a |one )?land (of|for) each colou?r"))
                need = "colors";
            else if ((m = java.util.regex.Pattern.compile("(at least )?(\\d)(\\+| or more)? lands?").matcher(t)).matches()) need = "lands>=" + m.group(2);
            else {
                String name = w.replaceAll("^\"|\"$", "");
                String card = names == null ? name : names.get(key(name));
                if (card != null) need = "card=" + card;
            }
            if (need == null) { problems.add("Line " + line + ": \"" + w + "\" is not something the AI can look for in an opening hand."); continue; }
            String kind = need.startsWith("min=") ? "min=" : need.startsWith("lands>=") ? "lands>=" : null;
            if (kind != null) out.removeIf(o -> o.startsWith(kind));   // one of each: the later wins
            if (!out.contains(need)) out.add(need);
        }
        return out;
    }

    /** The needs of an opening hand in words, as keepOf reads them. */
    static String keepWords(List<String> keep) {
        List<String> out = new ArrayList<>();
        for (String k : keep) {
            String v = k.substring(k.indexOf('=') + 1);
            out.add(k.equals("colors") ? "all colors" : k.startsWith("creature=") ? "a " + v + "-drop creature" : k.startsWith("spell=") ? "a " + v + "-drop"
                    : k.startsWith("lands>=") ? "at least " + v + " lands" : k.startsWith("min=") ? "mulligan to " + v : v);
        }
        return String.join(", ", out);
    }

    /** What reading a hints text gave: the hints that could be used, and a line for each that could not. */
    record Read(Hints hints, List<String> problems) {}

    // ------------------------------------------------------------------ the text

    /**
     * Reads a hints text. deck (may be null) gives the card names: a card that is not in it is a problem, and names are
     * written the way the deck has them. Forgiving where a person or a chatbot might differ: any case, "-", "*" and
     * numbered bullets, code fences, "plan:" for "deck:", several hints after one "=" (or ":") split by commas.
     */
    static Read parse(String text, Deck deck) {
        String plan = "";
        List<Style> styles = new ArrayList<>();
        List<List<String>> combos = new ArrayList<>();
        List<String> wins = new ArrayList<>();
        Map<String, List<CardHint>> cards = new LinkedHashMap<>();
        Map<String, List<Told>> when = new LinkedHashMap<>();
        List<String> keep = new ArrayList<>();
        List<String> counters = new ArrayList<>();
        Map<String, String> chooses = new LinkedHashMap<>();
        List<String> problems = new ArrayList<>();
        Map<String, String> names = deck == null ? null : cardNames(deck);
        if (text == null) text = "";
        int n = 0;
        for (String raw : text.split("\r?\n")) {
            n++;
            String line = raw.strip();
            if (line.startsWith("```")) continue;
            line = line.replaceFirst("^([-*\u2022]|\\d+[.)])\\s+", "").strip();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("//")) continue;
            int colon = line.indexOf(':');
            String head = colon < 0 ? "" : key(line.substring(0, colon));
            String rest = colon < 0 ? "" : line.substring(colon + 1).strip();
            if (head.equals("deck") || head.equals("plan")) {
                String p = rest.toLowerCase(Locale.ROOT).replaceAll("[^a-z]", "");
                if (PLANS.containsKey(p)) plan = p;
                else problems.add("Line " + n + ": \"" + rest + "\" is not a deck plan (" + String.join(", ", PLANS.keySet()) + ").");
            } else if (head.equals("style") || head.equals("styles") || head.equals("play")) {
                for (String w : rest.split("[,;]| and ")) {
                    if (w.isBlank()) continue;
                    Style x = Style.of(w);
                    if (x == null) { problems.add("Line " + n + ": \"" + w.strip() + "\" is not a play style the AI knows."); continue; }
                    Style clash = styles.stream().filter(o -> o.group.equals(x.group) && o != x).findFirst().orElse(null);
                    if (clash != null) { problems.add("Line " + n + ": \"" + x.words + "\" and \"" + clash.words + "\" can't go together; \"" + x.words + "\" is kept."); styles.remove(clash); }
                    if (!styles.contains(x)) styles.add(x);
                }
            } else if (head.equals("combo")) {
                List<String> pieces = new ArrayList<>();
                boolean bad = false;
                for (String w : rest.split("\\s*\\+\\s*|\\s+&\\s+|\\s+with\\s+")) {
                    String name = w.strip().replaceAll("^\"|\"$", "");
                    if (name.isEmpty()) continue;
                    String card = names == null ? name : names.get(key(name));
                    if (card == null) { problems.add("Line " + n + ": \"" + name + "\" is not in this deck (combo)."); bad = true; continue; }
                    if (!pieces.contains(card)) pieces.add(card);
                }
                if (bad) continue;
                if (pieces.size() < 2) { problems.add("Line " + n + ": a combo is two or more cards of the deck joined with +: " + line); continue; }
                if (combos.size() >= MAX_COMBOS) { problems.add("Line " + n + ": at most " + MAX_COMBOS + " combos; this one is left out."); continue; }
                if (combos.stream().noneMatch(c -> new java.util.HashSet<>(c).equals(new java.util.HashSet<>(pieces)))) combos.add(pieces);
            } else if (head.equals("win") || head.equals("wins") || head.equals("winwith") || head.equals("winswith") || head.equals("wincondition")) {
                for (String w : rest.split("[,;]")) {
                    String name = w.strip().replaceAll("^\"|\"$", "");
                    if (name.isEmpty()) continue;
                    String card = names == null ? name : names.get(key(name));
                    if (card == null) { problems.add("Line " + n + ": \"" + name + "\" is not in this deck (win)."); continue; }
                    if (!wins.contains(card)) wins.add(card);
                }
            } else if (head.equals("keep") || head.equals("hand") || head.equals("openinghand") || head.equals("mulligan")) {
                List<String> got = keepOf(rest, names, n, problems);
                if (!got.isEmpty()) { keep.clear(); keep.addAll(got); }
            } else if (head.equals("counter") || head.equals("alwayscounter") || head.equals("counters")) {
                var find = cardFinder(names);
                for (String piece : rest.split(";")) {
                    if (piece.isBlank()) continue;
                    // "Ajani, Nacatl Pariah" is one card: split at commas only when the whole isn't one
                    List<String> parts = find.apply(piece.strip()) != null ? List.of(piece) : List.of(piece.split(","));
                    for (String w : parts) {
                        String name = w.strip();
                        if (name.isEmpty()) continue;
                        String c = find.apply(name);
                        if (c == null) { problems.add("Line " + n + ": \"" + name + "\" is not a card the AI knows (counter)."); continue; }
                        if (!counters.contains(c)) counters.add(c);
                    }
                }
            } else if (head.equals("card")) {
                int eq = rest.lastIndexOf('=');
                if (eq < 0) { problems.add("Line " + n + ": write the card, then \"=\" and what to do: " + line); continue; }
                String name = rest.substring(0, eq).strip().replaceAll("^\"|\"$", "");
                String card = names == null ? name : names.get(key(name));
                if (card == null) { problems.add("Line " + n + ": \"" + name + "\" is not in this deck."); continue; }
                List<CardHint> list = new ArrayList<>(cards.getOrDefault(card, List.of()));
                List<Told> told = new ArrayList<>(when.getOrDefault(card, List.of()));
                When last = null;
                for (String w : splitHints(rest.substring(eq + 1))) {
                    if (w.isBlank()) continue;
                    String item = w.strip();
                    String type = chooseOf(item);
                    if (type == null) { problems.add("Line " + n + ": \"" + w.strip() + "\" doesn't name a type the card could ask for (" + card + ")."); continue; }
                    if (!type.isEmpty()) {
                        String old = chooses.get(card);
                        if (old != null && !old.equals(type)) problems.add("Line " + n + ": " + card + ": \"choose " + type + "\" and \"choose " + old + "\" can't go together; \"choose " + type + "\" is kept.");
                        chooses.put(card, type);
                        last = null;
                        continue;
                    }
                    boolean then = item.toLowerCase(Locale.ROOT).startsWith("then ");
                    if (then) item = item.substring(5).strip();
                    Object[] at = hintAtStart(item);
                    CardHint h = at == null ? CardHint.of(item) : (CardHint) at[0];
                    if (h == null) { problems.add("Line " + n + ": \"" + w.strip() + "\" is not a hint the AI knows (" + card + ")."); continue; }
                    String restWords = at == null ? "" : (String) at[1];
                    When cond = restWords.isEmpty() ? (then && last != null ? last.not() : null) : When.of(restWords, cardFinder(names));
                    if (!restWords.isEmpty() && cond == null) { problems.add("Line " + n + ": \"" + restWords + "\" is not a condition the AI can check (" + card + ": " + h.words + ")."); continue; }
                    if (then && restWords.isEmpty() && last != null && cond == null) { problems.add("Line " + n + ": \"then " + h.words + "\" can't follow a condition made of several (" + card + ")."); continue; }
                    if (then && last == null && restWords.isEmpty()) { problems.add("Line " + n + ": \"then " + h.words + "\" needs a condition before it (" + card + ")."); continue; }
                    last = cond;
                    if (cond == null) {
                        CardHint clash = list.stream().filter(o -> o.group.equals(h.group) && o != h).findFirst().orElse(null);
                        if (clash != null) { problems.add("Line " + n + ": " + card + ": \"" + h.words + "\" and \"" + clash.words + "\" can't go together; \"" + h.words + "\" is kept."); list.remove(clash); }
                        if (!list.contains(h)) list.add(h);
                    } else {
                        Told x = new Told(h, cond);
                        Told clash = told.stream().filter(o -> o.hint().group.equals(h.group) && o.when().code().equals(cond.code()) && !o.equals(x)).findFirst().orElse(null);
                        if (clash != null) { problems.add("Line " + n + ": " + card + ": \"" + x.words() + "\" and \"" + clash.words() + "\" can't go together; \"" + x.words() + "\" is kept."); told.remove(clash); }
                        if (!told.contains(x)) told.add(x);
                    }
                }
                if (list.isEmpty()) cards.remove(card); else cards.put(card, list);
                if (told.isEmpty()) when.remove(card); else when.put(card, told);
            } else {
                problems.add("Line " + n + ": not understood (lines start with \"deck:\", \"style:\", \"combo:\", \"win:\", \"keep:\", \"counter:\" or \"card:\"): " + line);
            }
        }
        return new Read(new Hints(plan, styles, combos, wins, cards, when, keep, counters, chooses), problems);
    }

    /** The hints as text, in the form parse reads. */
    static String format(Hints h) {
        StringBuilder b = new StringBuilder();
        if (!h.plan().isEmpty()) b.append("deck: ").append(h.plan()).append('\n');
        if (!h.styles().isEmpty()) b.append("style: ").append(String.join(", ", h.styles().stream().map(x -> x.words).toList())).append('\n');
        for (List<String> c : h.combos()) b.append("combo: ").append(String.join(" + ", c)).append('\n');
        if (!h.wins().isEmpty()) b.append("win: ").append(String.join(", ", h.wins())).append('\n');
        if (!h.keep().isEmpty()) b.append("keep: ").append(keepWords(h.keep())).append('\n');
        if (!h.counters().isEmpty()) b.append("counter: ").append(String.join("; ", h.counters())).append('\n');
        for (String card : h.hinted()) b.append("card: ").append(card).append(" = ").append(String.join(", ", h.wordsOf(card))).append('\n');
        return b.toString();
    }

    // ------------------------------------------------------------------ several hints per deck

    /**
     * One thing the owner asked for: their own words, as they wrote them (any language; "" for hints picked in the menus),
     * and the hints that came from them. A deck has any number; the AI is told all of them together ({@link #combine}).
     */
    record Group(String words, Hints hints, List<String> problems) {
        Group {
            words = words == null ? "" : words.strip();
            hints = hints == null ? Hints.NONE : hints;
            problems = problems == null ? List.of() : List.copyOf(problems);
        }
    }

    /** All of a deck's hints together, as the AI gets them, and a line for each one a later hint changed. */
    record Combined(Hints hints, List<String> notes) {}

    /** The line that starts each hint in the side file. */
    static final String GROUP = "[hint]";
    /** The lines of a hint that keep the owner's own words. */
    static final String WORDS = "words:";

    /**
     * Reads a side file: hints that each start with "[hint]", their own words on "words:" lines, then their "deck:" and
     * "card:" lines. Lines before the first "[hint]" are a hint of their own (a file written by hand, or before there were
     * several).
     */
    static List<Group> parseFile(String text, Deck deck) {
        List<Group> out = new ArrayList<>();
        List<String> words = new ArrayList<>(), rules = new ArrayList<>();
        Runnable close = () -> {
            if (!words.isEmpty() || rules.stream().anyMatch(l -> !l.isBlank() && !l.strip().startsWith("#"))) {   // the file's own comment is no hint
                Read r = parse(String.join("\n", rules), deck);
                out.add(new Group(String.join("\n", words), r.hints(), r.problems()));
            }
            words.clear();
            rules.clear();
        };
        for (String raw : (text == null ? "" : text).split("\r?\n", -1)) {
            String line = raw.strip();
            if (line.equalsIgnoreCase(GROUP)) { close.run(); continue; }
            if (line.regionMatches(true, 0, WORDS, 0, WORDS.length())) {
                String w = raw.substring(raw.toLowerCase(Locale.ROOT).indexOf(WORDS) + WORDS.length());
                words.add(w.startsWith(" ") ? w.substring(1) : w);
                continue;
            }
            rules.add(raw);
        }
        close.run();
        return out;
    }

    /** The side file for these hints; hints without any rule are left out (their words alone tell the AI nothing). */
    static String formatFile(List<Group> groups) {
        StringBuilder b = new StringBuilder("# AI hints for this deck (Proliferate). Each [hint] is one thing you asked for, in your own words;\n"
                + "# an AI that plays the deck follows all of them together, a later hint winning over an earlier one.\n");
        for (Group g : groups) {
            if (g.hints().isEmpty()) continue;
            b.append('\n').append(GROUP).append('\n');
            if (!g.words().isEmpty()) for (String w : g.words().split("\r?\n", -1)) b.append(WORDS).append(w.isEmpty() ? "" : " " + w).append('\n');
            b.append(format(g.hints()));
        }
        return b.toString();
    }

    /**
     * All the hints together, in order: a later hint's plan replaces an earlier one, and a later card hint replaces an
     * earlier one of the same kind on that card (cast early / cast late); each replacement is a note for the page.
     */
    static Combined combine(List<Group> groups) {
        String plan = "";
        int planFrom = 0;
        List<Style> styles = new ArrayList<>();
        Map<String, Integer> styleFrom = new java.util.HashMap<>();   // group -> the hint it came from
        List<List<String>> combos = new ArrayList<>();
        List<String> wins = new ArrayList<>();
        Map<String, List<Told>> when = new LinkedHashMap<>();
        List<String> keep = new ArrayList<>();
        List<String> counters = new ArrayList<>();
        int keepFrom = 0;
        Map<String, List<CardHint>> cards = new LinkedHashMap<>();
        Map<String, Integer> from = new java.util.HashMap<>();   // card + "|" + kind -> the hint (1, 2...) it came from
        Map<String, String> chooses = new LinkedHashMap<>();
        List<String> notes = new ArrayList<>();
        int n = 0;
        for (Group g : groups) {
            n++;
            Hints h = g.hints();
            if (!h.plan().isEmpty()) {
                if (!plan.isEmpty() && !plan.equals(h.plan())) notes.add("Hint " + n + " makes the deck " + h.plan() + "; hint " + planFrom + " said " + plan + ".");
                plan = h.plan();
                planFrom = n;
            }
            for (Style x : h.styles()) {
                Style old = styles.stream().filter(o -> o.group.equals(x.group)).findFirst().orElse(null);
                if (old != null && old != x) {
                    notes.add("Hint " + n + ": the deck plays \"" + x.words + "\" instead of \"" + old.words + "\" from hint " + styleFrom.get(x.group) + ".");
                    styles.remove(old);
                }
                if (!styles.contains(x)) styles.add(x);
                styleFrom.put(x.group, n);
            }
            for (List<String> c : h.combos()) {
                if (combos.stream().anyMatch(o -> new java.util.HashSet<>(o).equals(new java.util.HashSet<>(c)))) continue;
                if (combos.size() >= MAX_COMBOS) { notes.add("Hint " + n + ": the combo " + String.join(" + ", c) + " is left out (at most " + MAX_COMBOS + ")."); continue; }
                combos.add(c);
            }
            for (String w : h.wins()) if (!wins.contains(w)) wins.add(w);
            for (String w : h.counters()) if (!counters.contains(w)) counters.add(w);
            if (!h.keep().isEmpty()) {
                if (!keep.isEmpty() && !keep.equals(h.keep())) notes.add("Hint " + n + " asks for an opening hand with " + keepWords(h.keep()) + "; hint " + keepFrom + " asked for " + keepWords(keep) + ".");
                keep = new ArrayList<>(h.keep());
                keepFrom = n;
            }
            for (Map.Entry<String, List<Told>> e : h.when().entrySet()) {
                List<Told> list = when.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                for (Told x : e.getValue()) {
                    Told old = list.stream().filter(o -> o.hint().group.equals(x.hint().group) && o.when().code().equals(x.when().code())).findFirst().orElse(null);
                    if (old != null && !old.equals(x)) {
                        notes.add("Hint " + n + ": " + e.getKey() + " \"" + x.words() + "\" replaces \"" + old.words() + "\".");
                        list.remove(old);
                    }
                    if (!list.contains(x)) list.add(x);
                }
            }
            for (Map.Entry<String, List<CardHint>> e : h.cards().entrySet()) {
                List<CardHint> list = cards.computeIfAbsent(e.getKey(), k -> new ArrayList<>());
                for (CardHint x : e.getValue()) {
                    CardHint old = list.stream().filter(o -> o.group.equals(x.group)).findFirst().orElse(null);
                    if (old != null && old != x) {
                        notes.add("Hint " + n + ": " + e.getKey() + " \"" + x.words + "\" replaces \"" + old.words + "\" from hint " + from.get(e.getKey() + "|" + x.group) + ".");
                        list.remove(old);
                    }
                    if (!list.contains(x)) list.add(x);
                    from.put(e.getKey() + "|" + x.group, n);
                }
            }
            for (Map.Entry<String, String> e : h.chooses().entrySet()) {
                String old = chooses.get(e.getKey());
                if (old != null && !old.equals(e.getValue()))
                    notes.add("Hint " + n + ": " + e.getKey() + " \"choose " + e.getValue() + "\" replaces \"choose " + old + "\" from hint " + from.get(e.getKey() + "|" + CHOOSE) + ".");
                chooses.put(e.getKey(), e.getValue());
                from.put(e.getKey() + "|" + CHOOSE, n);
            }
        }
        return new Combined(new Hints(plan, styles, combos, wins, cards, when, keep, counters, chooses), notes);
    }

    // ------------------------------------------------------------------ the side file

    static File fileOf(File deckFile) { return new File(deckFile.getParentFile(), deckFile.getName() + EXT); }

    /** The raw text of a deck's hints file, "" when there is none. */
    static String text(File deckFile) {
        File f = fileOf(deckFile);
        if (!f.isFile()) return "";
        try {
            return DeckImport.readText(f.toPath());
        } catch (IOException e) {
            System.err.println("Deck hints: could not read " + f.getName() + ": " + e);
            return "";
        }
    }

    /** Writes a deck's hints (no hint with a rule: the file goes). */
    static void save(File deckFile, List<Group> groups) throws IOException {
        File f = fileOf(deckFile);
        if (groups.stream().allMatch(g -> g.hints().isEmpty())) { Files.deleteIfExists(f.toPath()); return; }
        Files.writeString(f.toPath(), formatFile(groups), StandardCharsets.UTF_8);
    }

    /** When the hints file last changed (0 = none): part of a read deck's cache key. */
    static long stamp(File deckFile) {
        File f = fileOf(deckFile);
        return f.isFile() ? f.lastModified() * 31 + f.length() : 0;
    }

    // ------------------------------------------------------------------ into the game

    /** Puts the hints of the deck file (if any), all of them together, into the Forge deck's AI hints, replacing earlier ones. */
    static void attach(File deckFile, Deck deck) {
        if (deckFile == null || deck == null) return;
        String t = text(deckFile);
        if (t.isBlank() && !has(deck)) return;
        attach(deck, combine(parseFile(t, deck)).hints());
    }

    static void attach(Deck deck, Hints h) {
        strip(deck);
        if (!h.plan().isEmpty()) deck.getAiHints().add("Plan$" + h.plan());
        for (Style x : h.styles()) x.props.forEach((k, v) -> deck.getAiHints().add("AiProp$" + k + "$" + v));
        for (List<String> c : h.combos()) deck.getAiHints().add("Combo$" + String.join(";", c));
        for (String w : h.wins()) {
            deck.getAiHints().add("Win$" + w);
            // a win card is kept: never discarded or sacrificed, unless the owner said otherwise for it
            List<CardHint> own = h.cards().getOrDefault(w, List.of());
            if (own.stream().noneMatch(x -> x.group.equals("discard"))) deck.getAiHints().add("CardSVar$" + w + "$DoNotDiscardIfAble$True");
            if (own.stream().noneMatch(x -> x.group.equals("sacrifice"))) deck.getAiHints().add("CardSVar$" + w + "$AINeverSacrifice$True");
        }
        h.cards().forEach((card, list) -> {
            for (CardHint x : list) deck.getAiHints().add("CardSVar$" + card + "$" + x.svar + "$" + x.value);
        });
        h.when().forEach((card, list) -> {
            for (Told x : list) deck.getAiHints().add("CardSVar$" + card + "$" + x.hint().svar + "$" + x.hint().value + "$" + x.when().code());
        });
        h.chooses().forEach((card, type) -> deck.getAiHints().add("CardSVar$" + card + "$" + CHOOSE_SVAR + "$" + type));
        if (!h.keep().isEmpty()) deck.getAiHints().add("Keep$" + String.join(";", h.keep()));
        if (!h.counters().isEmpty()) deck.getAiHints().add("AiProp$ALWAYS_COUNTER_SPELLS_FROM_NAMED_CARDS$" + String.join(";", h.counters()));
    }

    /** True when the deck carries hints of ours. */
    static boolean has(Deck deck) {
        return deck != null && deck.getAiHints().stream().anyMatch(DeckHints::ours);
    }

    /** The deck without our hints (Forge's own, such as SideboardingPlan, stay). */
    static void strip(Deck deck) {
        deck.getAiHints().removeIf(DeckHints::ours);
    }

    /** A copy of the deck without our hints, for a seat a person plays (hints are for the AI); the deck itself if it has none. */
    static Deck forPerson(Deck deck) {
        if (!has(deck)) return deck;
        Deck copy = new Deck(deck, deck.getName());
        strip(copy);
        return copy;
    }

    private static boolean ours(String h) {
        String l = h.toLowerCase(Locale.ROOT);
        return l.startsWith("plan$") || l.startsWith("cardsvar$") || l.startsWith("aiprop$") || l.startsWith("combo$") || l.startsWith("win$") || l.startsWith("keep$");
    }

    // ------------------------------------------------------------------ the app's routes (AppServer)

    /** A deck file directly in the decks folder, read with its cards; an IllegalArgumentException with a plain message otherwise. */
    private static Deck deckIn(File decks, String file) throws IOException {
        File f = AppServer.plainFileIn(decks, file);
        if (f == null || !AppServer.isDeckName(file)) throw new IllegalArgumentException("bad deck file name");
        if (!f.isFile()) throw new IllegalArgumentException("no such deck file: " + file);
        DeckImport.Result r = DeckImport.read(f, true);
        Deck d = r.parsed() != null ? r.parsed() : r.deck();
        if (d == null || deckCards(d).isEmpty()) throw new IllegalArgumentException(file + ": " + String.join("; ", r.problems()));
        return d;
    }

    /** The answer for a deck's hints: each hint, all of them together, and what the page needs to edit them. */
    private static JsonObject answer(String file, Deck d, List<Group> groups) {
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("file", file);
        JsonArray gs = new JsonArray();
        for (Group g : groups) {
            JsonObject j = new JsonObject();
            j.addProperty("words", g.words());
            j.add("hints", json(g.hints()));
            j.addProperty("text", format(g.hints()));
            j.add("problems", strings(g.problems()));
            gs.add(j);
        }
        o.add("groups", gs);
        Combined c = combine(groups);
        o.add("combined", json(c.hints()));
        o.add("notes", strings(c.notes()));
        o.add("cards", strings(deckCards(d)));
        o.add("catalog", catalog());
        return o;
    }

    /**
     * GET /api/deck/hints?file=x.txt -> {"ok":true,"file","groups":[{"words","hints":{"plan","cards":{name:[hint words]}},
     * "text","problems"}],"combined":{"plan","cards"},"notes":[],"cards":[names],"catalog":{"plans","cardHints"}}.
     */
    static JsonObject get(File decks, String file) throws IOException {
        Deck d = deckIn(decks, file);
        return answer(file, d, parseFile(text(new File(decks, file)), d));
    }

    /**
     * POST /api/deck/hints {"file","groups":[{"words","text"}],"save":false} -> the same answer as GET for these hints
     * (each text is read and checked). With "save":true they are saved, those without a rule left out. {"text"} alone is
     * one hint without words.
     */
    static JsonObject check(File decks, JsonObject req) throws IOException {
        String file = str(req, "file");
        Deck d = deckIn(decks, file);
        List<Group> groups = new ArrayList<>();
        if (req.has("groups") && req.get("groups").isJsonArray()) {
            for (var e : req.getAsJsonArray("groups")) {
                if (!e.isJsonObject()) continue;
                Read r = parse(str(e.getAsJsonObject(), "text"), d);
                groups.add(new Group(str(e.getAsJsonObject(), "words"), r.hints(), r.problems()));
            }
        } else {
            Read r = parse(str(req, "text"), d);
            groups.add(new Group("", r.hints(), r.problems()));
        }
        boolean save = req.has("save") && req.get("save").isJsonPrimitive() && req.get("save").getAsBoolean();
        if (save) {
            save(new File(decks, file), groups);
            groups.removeIf(g -> g.hints().isEmpty());
        }
        JsonObject o = answer(file, d, groups);
        o.addProperty("saved", save);
        return o;
    }

    /**
     * POST /api/deck/hints/prompt {"file","wish","skip"} -> {"ok":true,"prompt"}: the text to paste into a chatbot. The
     * deck's other hints go with it (skip: the number, from 0, of the hint being changed, which is left out).
     */
    static JsonObject promptFor(File decks, JsonObject req) throws IOException {
        String file = str(req, "file");
        Deck d = deckIn(decks, file);
        List<Group> others = new ArrayList<>(parseFile(text(new File(decks, file)), d));
        int skip = req.has("skip") && req.get("skip").isJsonPrimitive() ? req.get("skip").getAsInt() : -1;
        if (skip >= 0 && skip < others.size()) others.remove(skip);
        JsonObject o = new JsonObject();
        o.addProperty("ok", true);
        o.addProperty("prompt", prompt(file.replaceFirst("(?i)\\.(txt|dck|dec)$", ""), d, str(req, "wish"), combine(others).hints()));
        return o;
    }

    private static String str(JsonObject o, String field) {
        return o != null && o.has(field) && o.get(field).isJsonPrimitive() ? o.get(field).getAsString() : "";
    }

    private static JsonArray strings(List<String> list) {
        JsonArray a = new JsonArray();
        list.forEach(a::add);
        return a;
    }

    // ------------------------------------------------------------------ names, JSON, the prompt

    /** Every card of the deck (main, sideboard, commanders...), by key(name) and by key(face name) -> the Forge name. */
    static Map<String, String> cardNames(Deck deck) {
        Map<String, String> out = new LinkedHashMap<>();
        for (Map.Entry<DeckSection, forge.deck.CardPool> sec : deck) {
            for (Map.Entry<PaperCard, Integer> e : sec.getValue()) {
                String name = e.getKey().getName();
                out.putIfAbsent(key(name), name);
                for (String face : name.split("\\s*//\\s*")) out.putIfAbsent(key(face), name);
            }
        }
        return out;
    }

    /** The deck's card names, each once, in deck order (commanders first). */
    static List<String> deckCards(Deck deck) {
        Set<String> out = new LinkedHashSet<>();
        if (deck.has(DeckSection.Commander)) for (PaperCard pc : deck.get(DeckSection.Commander).toFlatList()) out.add(pc.getName());
        for (Map.Entry<DeckSection, forge.deck.CardPool> sec : deck) for (Map.Entry<PaperCard, Integer> e : sec.getValue()) out.add(e.getKey().getName());
        return new ArrayList<>(out);
    }

    /** Lower case, letters and digits only: "Sakura-Tribe Elder" and "sakura tribe elder" are the same name. */
    static String key(String s) {
        return s == null ? "" : java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFD).replaceAll("\\p{M}", "")
                .toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    /** What the AI can be told, for the page: plans and card hints with their words and meaning. */
    static JsonObject catalog() {
        JsonObject o = new JsonObject();
        JsonArray plans = new JsonArray();
        PLANS.forEach((id, about) -> { JsonObject p = new JsonObject(); p.addProperty("id", id); p.addProperty("about", about); plans.add(p); });
        o.add("plans", plans);
        JsonArray hints = new JsonArray();
        for (CardHint h : CardHint.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", h.words);
            j.addProperty("group", h.group);
            j.addProperty("about", h.about);
            hints.add(j);
        }
        JsonObject choose = new JsonObject();   // the one hint with a value: the page asks for the type
        choose.addProperty("id", CHOOSE);
        choose.addProperty("group", CHOOSE);
        choose.addProperty("about", CHOOSE_ABOUT);
        choose.addProperty("value", "type");
        hints.add(choose);
        o.add("cardHints", hints);
        JsonArray styles = new JsonArray();
        for (Style x : Style.values()) {
            JsonObject j = new JsonObject();
            j.addProperty("id", x.words);
            j.addProperty("group", x.group);
            j.addProperty("about", x.about);
            styles.add(j);
        }
        o.add("styles", styles);
        return o;
    }

    static JsonObject json(Hints h) {
        JsonObject o = new JsonObject();
        o.addProperty("plan", h.plan());
        JsonArray styles = new JsonArray();
        h.styles().forEach(x -> styles.add(x.words));
        o.add("styles", styles);
        JsonArray combos = new JsonArray();
        for (List<String> c : h.combos()) { JsonArray a = new JsonArray(); c.forEach(a::add); combos.add(a); }
        o.add("combos", combos);
        JsonArray wins = new JsonArray();
        h.wins().forEach(wins::add);
        o.add("wins", wins);
        o.addProperty("keep", keepWords(h.keep()));
        JsonArray counters = new JsonArray();
        h.counters().forEach(counters::add);
        o.add("counters", counters);
        JsonObject cards = new JsonObject();
        for (String card : h.hinted()) { JsonArray a = new JsonArray(); h.wordsOf(card).forEach(a::add); cards.add(card, a); }
        o.add("cards", cards);
        return o;
    }

    /**
     * The text a person pastes into a chatbot of their choice, with what they want in their own words: the deck list,
     * what the AI can be told, and the exact form of the answer, which they paste back (parse reads it).
     */
    static String prompt(String deckName, Deck deck, String wish, Hints now) {
        StringBuilder b = new StringBuilder();
        b.append("I play Magic: The Gathering against a computer opponent (the Forge rules engine). The computer will play my deck \"")
                .append(deckName).append("\", and I can give its AI a few hints about how to play it.\n\n");
        b.append("Turn what I want (below) into hints. Answer ONLY with lines in this exact form, nothing else:\n");
        b.append("deck: <one plan>\nstyle: <style>, <style>\ncombo: <card> + <card>\nwin: <card>, <card>\nkeep: <what the opening hand needs>\ncounter: <card>; <card>\ncard: <card name from the list> = <hint>, <hint>\n\n");
        b.append("Plans (at most one \"deck:\" line; leave it out if none fits):\n");
        PLANS.forEach((id, about) -> b.append("- ").append(id).append(": ").append(about).append('\n'));
        b.append("\nPlay styles (how the whole deck plays; only these words, never two of the same kind):\n");
        for (Style x : Style.values()) b.append("- ").append(x.words).append(": ").append(x.about).append(" [kind: ").append(x.group).append("]\n");
        b.append("\nCombos (\"combo:\" lines, at most ").append(MAX_COMBOS).append("): two or more cards of the list that win or swing the game together, joined with +. The AI keeps their pieces and tries to put them together.\n");
        b.append("Win cards (one \"win:\" line): the cards the deck wins with. The AI keeps them: it doesn't discard or sacrifice them.\n");
        b.append("Opening hand (one \"keep:\" line): what the AI mulligans for, from these: \"a 1-drop creature\", \"a 2-drop\", a card name, \"at least 2 lands\", \"all colors\", and \"mulligan to 5\" (the smallest hand it goes down to).\n");
        b.append("Always counter (one \"counter:\" line): the opponent's cards, by their exact names, that the AI always counters when it can, split with ;.\n");
        b.append("\nCard hints (only these words; never two of the same kind on one card):\n");
        for (CardHint h : CardHint.values()) b.append("- ").append(h.words).append(": ").append(h.about).append(" [kind: ").append(h.group).append("]\n");
        b.append("- choose <type>: ").append(CHOOSE_ABOUT).append(" Write the type in English, as on cards (Elemental, Goblin, Forest...). Example: card: Collective Inferno = choose Elemental. No condition after it.\n");
        b.append("A card hint may hold only for part of the game: put a condition after it, one of \"until max speed\", \"at max speed\", \"from turn 3\", \"before turn 3\", \"while my life is above 10\", \"while my life is 10 or less\", \"when the opponent is at 5 or less\", \"from 4 lands\", \"while <card> is in play\", \"while the opponent controls <card>\", \"with 3+ creatures\", \"while the opponent has no flyers\", \"with an empty hand\", \"with 7+ cards in my graveyard\" (any kind of card: lands, creatures, artifacts, enchantments, instants or sorceries, tokens, goblins...), several joined with \"and\"; \"then <hint>\" holds when the condition before it no longer does. Example: card: X = always attack until max speed, then keep home.\n");
        b.append("\nOnly give hints that clearly follow from what I want or from how the deck works. Use card names exactly as in the list.\n\n");
        b.append("What I want (in my own words, any language):\n").append(wish == null || wish.isBlank() ? "<write here what the deck is about and how some cards should be played>" : wish.strip()).append("\n\n");
        if (now != null && !now.isEmpty()) b.append("Hints the deck already has (they stay; don't repeat them, answer only with what is new or different):\n").append(format(now)).append('\n');
        b.append("The deck:\n");
        for (String c : deckCards(deck)) b.append(c).append('\n');
        return b.toString();
    }
}
