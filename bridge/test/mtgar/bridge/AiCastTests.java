// mtg-ar bridge tests. Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.BoardsQaTests.many;

import java.util.List;

import forge.ai.SmartAi;

/**
 * 0.3.6: cards marked "not for the AI" that it plays now (engine/patches SmartCasts, switch "casts").
 *   aiCastOutlet    Goblin Bombardment: for a creature that is lost anyway, a win, a better creature; not for nothing
 *   aiCastWelder    Goblin Welder trades the small artifact for the big one
 *   aiCastGift      Beast Within, Curse of the Swine: for what is worth clearly more than the creature they give back
 *   aiCastWipe      Toxic Deluge, Black Sun's Zenith: the X that kills theirs and spares its own; never X = 0
 *   aiCastCharm     Rakdos Charm: a real artifact or the win, not a Sol Ring and not a graveyard alone
 *   aiCastRecruiter Goblin Recruiter: the best Goblin it can cast next turn comes first
 *   aiCastAttack    Hunter's Insight, Biomass Mutation after the blocks, Reconnaissance for an attacker that would die for nothing
 *   aiCastDefence   Illusionist's Gambit, Reins of Power against a deadly attack; Call the Coppercoats at the end of your turn
 *   aiCastX         Profane Command, Sylvan Offering with all the mana, Patriarch's Bidding only for the better graveyard
 *   aiCastRedirect  Bolt Bend, Misdirection, Wild Ricochet, Commandeer: your Murder hits your own best creature
 *   aiCastTwice     Strionic Resonator copies a good trigger; Throes of Chaos is cast
 */
final class AiCastTests {
    private AiCastTests() {}

    static final String[][] TESTS = { { "aiCastOutlet", "always" }, { "aiCastWelder", "always" },
            { "aiCastGift", "always" }, { "aiCastWipe", "always" }, { "aiCastCharm", "always" }, { "aiCastRecruiter", "always" },
            { "aiCastAttack", "always" }, { "aiCastDefence", "always" }, { "aiCastX", "always" }, { "aiCastTwice", "always" }, { "aiCastRedirect", "always" },
            { "aiCastMana", "always" }, { "aiCastRisk", "always" }, { "aiCastCreatures", "always" },
            { "aiCastAbilities", "always" }, { "aiCastPrecons", "always" } };

    static void run(String name) throws Exception {
        try {
            switch (name) {
                case "aiCastOutlet" -> outlet();
                case "aiCastWelder" -> welder();
                case "aiCastGift" -> gift();
                case "aiCastWipe" -> wipe();
                case "aiCastCharm" -> charm();
                case "aiCastRecruiter" -> recruiter();
                case "aiCastAttack" -> attack();
                case "aiCastDefence" -> defence();
                case "aiCastX" -> x();
                case "aiCastTwice" -> twice();
                case "aiCastRedirect" -> redirect();
                case "aiCastMana" -> mana();
                case "aiCastRisk" -> risk();
                case "aiCastCreatures" -> creatures();
                case "aiCastAbilities" -> abilities();
                case "aiCastPrecons" -> precons();
                default -> throw new IllegalArgumentException("no such test " + name);
            }
        } finally { SmartAi.test = null; }
    }

    /** What you do: made anew for each game, "cast it once" remembers that it did. */
    private interface Brain { java.util.function.Function<com.google.gson.JsonObject, com.google.gson.JsonObject> make(); }

    /** The new AI's game, after the old AI's on the same board: that one must not have used the card. */
    private static AiChoiceTests.Seat play(AiChoiceTests.Findings f, String card, int until, Brain you, String... lines) throws Exception {
        SmartAi.test = (p, piece) -> !SmartAi.CASTS.equals(piece);
        List<String> old = AiChoiceTests.board(2, until, you == null ? null : you.make(), lines).cast("Opponent", card);
        f.check(old.isEmpty(), "before: " + card + " isn't used " + old);
        SmartAi.test = null;
        return AiChoiceTests.board(2, until, you == null ? null : you.make(), lines);
    }

    private static void outlet() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String gb = "Goblin Bombardment";
        AiChoiceTests.Seat a = play(f, gb, 2, () -> AiChoiceTests.castAt("Doom Blade", "Hill Giant"), "p0hand=Doom Blade", "p0battlefield=Swamp;Swamp;Llanowar Elves", "p1battlefield=" + gb + ";Hill Giant;Grizzly Bears");
        f.check(a.cast("Opponent", gb).size() == 1 && a.on("Opponent", "Hill Giant") == 0 && a.on("Opponent", "Grizzly Bears") == 1 && a.on("You", "Llanowar Elves") == 0,
                "Doom Blade on the Hill Giant: that one pays and kills the Llanowar Elves: " + a.log);
        AiChoiceTests.Seat b = play(f, gb, 3, null, "p0life=3", "p0battlefield=Forest;" + many("Wall of Wood", 3), "p1battlefield=" + gb + ";" + many("Grizzly Bears", 3));
        f.check(b.cast("Opponent", gb).size() == 3, "3 life and three Bears: it wins: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 3, null, "p0life=20", "p0battlefield=Forest;" + many("Wall of Wood", 3), "p1battlefield=" + gb + ";" + many("Grizzly Bears", 3));
        f.check(c.cast("Opponent", gb).isEmpty(), "20 life and nothing worth it: no creature is thrown away: " + c.cast("Opponent", gb));
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1hand=" + gb, "p1battlefield=Mountain;Mountain;Grizzly Bears");
        f.check(d.on("Opponent", gb) == 1, "it is cast");
        f.done();
    }

    private static void gift() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String bw = "Beast Within", cs = "Curse of the Swine", forests = many("Forest", 3), islands = many("Island", 5);
        AiChoiceTests.Seat a = play(f, bw, 3, null, "p1hand=" + bw, "p1battlefield=" + forests, "p0battlefield=Forest;Wurmcoil Engine;Hill Giant");
        f.check(a.cast("Opponent", bw).size() == 1 && a.on("You", "Wurmcoil Engine") == 0 && a.on("You", "Hill Giant") == 1, bw + " on the Wurmcoil Engine: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + bw, "p1battlefield=" + forests, "p0battlefield=Forest;Hill Giant;Sol Ring");
        f.check(b.cast("Opponent", bw).isEmpty(), "not on a Hill Giant or a Sol Ring: " + b.cast("Opponent", bw));
        AiChoiceTests.Seat c = play(f, cs, 3, null, "p1hand=" + cs, "p1battlefield=" + islands, "p0battlefield=Forest;Wurmcoil Engine;Serra Angel;Llanowar Elves");
        f.check(c.cast("Opponent", cs).size() == 1 && c.on("You", "Wurmcoil Engine") + c.on("You", "Serra Angel") == 0 && c.on("You", "Llanowar Elves") == 1, cs + " on the two big ones only: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1hand=" + cs, "p1battlefield=" + islands, "p0battlefield=Forest;Grizzly Bears;Llanowar Elves");
        f.check(d.cast("Opponent", cs).isEmpty(), "not on small creatures: " + d.cast("Opponent", cs));
        f.done();
    }

    private static void wipe() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String td = "Toxic Deluge", bz = "Black Sun's Zenith", lands = many("Swamp", 5);
        AiChoiceTests.Seat a = play(f, td, 3, null, "p1hand=" + td, "p1battlefield=" + lands + ";Wurmcoil Engine", "p0battlefield=Forest;" + many("Hill Giant", 4));
        f.check(a.cast("Opponent", td).size() == 1 && a.on("You", "Hill Giant") == 0 && a.on("Opponent", "Wurmcoil Engine") == 1 && a.has("X=3"), td + " with X = 3: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + td, "p1battlefield=" + lands + ";" + many("Hill Giant", 3), "p0battlefield=Forest;" + many("Hill Giant", 3));
        f.check(b.cast("Opponent", td).isEmpty(), "three against three: it keeps the card " + b.cast("Opponent", td));
        AiChoiceTests.Seat c = play(f, bz, 3, null, "p1hand=" + bz, "p1battlefield=" + lands + ";Hill Giant", "p0battlefield=Forest;" + many("Grizzly Bears", 4));
        f.check(c.cast("Opponent", bz).size() == 1 && c.on("You", "Grizzly Bears") == 0 && c.on("Opponent", "Hill Giant") == 1, bz + " with X = 2: " + c.log);
        f.done();
    }

    private static void charm() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String rc = "Rakdos Charm", lands = "Swamp;Mountain";
        AiChoiceTests.Seat a = play(f, rc, 3, null, "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;Sol Ring;Wurmcoil Engine");
        f.check(a.cast("Opponent", rc).size() == 1 && a.on("You", "Wurmcoil Engine") == 0, rc + " on the Wurmcoil Engine: " + a.log);
        AiChoiceTests.Seat b = play(f, rc, 3, null, "p0life=4", "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;" + many("Wall of Wood", 5));
        f.check(b.cast("Opponent", rc).size() == 1 && b.game.getPhaseHandler().getTurn() == 1, "5 creatures and 4 life: it wins: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 3, null, "p1hand=" + rc, "p1battlefield=" + lands, "p0battlefield=Forest;Sol Ring;Grizzly Bears", "p0graveyard=Shock");
        f.check(c.cast("Opponent", rc).isEmpty(), "not for a Sol Ring or one card in a graveyard: " + c.cast("Opponent", rc));
        f.done();
    }

    private static void recruiter() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String gr = "Goblin Recruiter";
        AiChoiceTests.Seat a = play(f, gr, 5, null, "p1hand=" + gr, "p1battlefield=" + many("Mountain", 4), "p0battlefield=Forest;" + many("Wall of Wood", 3),
                "p1library=Mountain;Mountain;Raging Goblin;Mountain;Siege-Gang Commander;Mountain;Goblin Chieftain;Mountain");
        f.check(a.cast("Opponent", gr).size() >= 1 && !a.cast("Opponent", "Siege-Gang Commander").isEmpty(), gr + ", then a strong Goblin next turn: " + a.log);
        f.done();
    }

    private static void attack() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String hi = "Hunter's Insight", bm = "Biomass Mutation", re = "Reconnaissance";
        AiChoiceTests.Seat a = play(f, hi, 3, null, "p1hand=" + hi, "p1battlefield=" + many("Forest", 3) + ";Colossal Dreadmaw", "p0battlefield=Forest");
        f.check(a.has("CAST Opponent " + hi) && a.has("[Colossal Dreadmaw") && a.has("COMBAT_DECLARE_BLOCKERS of Opponent"), hi + " on the Dreadmaw that got through: " + a.log);
        AiChoiceTests.Seat b = play(f, bm, 3, null, "p0life=15", "p1hand=" + bm, "p1battlefield=" + many("Forest", 7) + ";" + many("Llanowar Elves", 3), "p0battlefield=Forest");
        f.check(!b.has("ATTACK Opponent") || b.cast("Opponent", bm).size() == 1, bm + " wins once the small ones got through: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 3, null, "p1hand=" + bm, "p1battlefield=" + many("Forest", 4) + ";Colossal Dreadmaw", "p0battlefield=Forest");
        f.check(c.cast("Opponent", bm).isEmpty(), "not to make a Dreadmaw smaller: " + c.cast("Opponent", bm));
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1battlefield=Plains;" + re + ";Juggernaut", "p0battlefield=Forest;Wurmcoil Engine");
        f.check(!d.has("ATTACK Opponent") || d.on("Opponent", "Juggernaut") == 1, re + ": the Juggernaut that has to attack comes home when it is blocked: " + d.log);
        f.done();
    }

    private static void defence() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String ig = "Illusionist's Gambit", rp = "Reins of Power", cc = "Call the Coppercoats", maws = "p0battlefield=Forest;" + many("Colossal Dreadmaw", 3);
        AiChoiceTests.Seat a = AiChoiceTests.board(3, 4, AiChoiceTests.attackAll(), "p1life=16", "p2life=16", "p1hand=" + ig, "p1battlefield=" + many("Island", 4), "p2battlefield=Forest", maws);
        f.check(!a.has("-> Opponent") || a.cast("Opponent", ig).size() == 1, ig + " when attacked for 18: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 2, AiChoiceTests.attackAll(), "p1life=16", "p1hand=" + rp, "p1battlefield=" + many("Island", 4), maws);
        f.check(b.cast("Opponent", rp).size() == 1 && b.life("Opponent") == 16, rp + " takes the attackers: " + b.life("Opponent") + " " + b.log);
        AiChoiceTests.Seat c = play(f, cc, 2, null, "p1hand=" + cc, "p1battlefield=" + many("Plains", 3), "p0battlefield=Forest;" + many("Wall of Wood", 4));
        f.check(c.cast("Opponent", cc).size() == 1 && c.has("END_OF_TURN of You"), cc + " for four creatures at the end of your turn: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 2, null, "p1hand=" + cc, "p1battlefield=" + many("Plains", 3), "p0battlefield=Forest;Wall of Wood");
        f.check(d.cast("Opponent", cc).isEmpty(), "not for one creature: " + d.cast("Opponent", cc));
        f.done();
    }

    private static void x() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String pc = "Profane Command", so = "Sylvan Offering", pb = "Patriarch's Bidding", swamps = "p1battlefield=" + many("Swamp", 7);
        AiChoiceTests.Seat a = play(f, pc, 3, null, "p1hand=" + pc, swamps, "p1graveyard=Juggernaut", "p0battlefield=Forest;Serra Angel");
        f.check(a.cast("Opponent", pc).size() == 1 && a.on("You", "Serra Angel") == 0 && a.on("Opponent", "Juggernaut") == 1, pc + " kills the Angel and brings the Juggernaut back: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + pc, "p1battlefield=" + many("Swamp", 3), "p0battlefield=Forest;Serra Angel");
        f.check(b.cast("Opponent", pc).isEmpty(), "not with X = 1: " + b.cast("Opponent", pc));
        AiChoiceTests.Seat c = play(f, so, 3, null, "p1hand=" + so, "p1battlefield=" + many("Forest", 6), "p0battlefield=Forest");
        f.check(c.cast("Opponent", so).size() == 1 && c.has("X=6"), so + " with X = 6: " + c.log);
        AiChoiceTests.Seat d = play(f, pb, 3, null, "p1hand=" + pb, swamps, "p1graveyard=Siege-Gang Commander;Goblin Chieftain;Raging Goblin", "p0battlefield=Forest", "p0graveyard=Llanowar Elves");
        f.check(d.cast("Opponent", pb).size() == 1 && d.on("Opponent", "Siege-Gang Commander") == 1, pb + " for three Goblins: " + d.log);
        AiChoiceTests.Seat e = AiChoiceTests.board(2, 3, null, "p1hand=" + pb, swamps, "p1graveyard=Raging Goblin", "p0battlefield=Forest", "p0graveyard=Colossal Dreadmaw");
        f.check(e.cast("Opponent", pb).isEmpty(), "not when yours is the better graveyard: " + e.cast("Opponent", pb));
        f.done();
    }

    private static void twice() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String sr = "Strionic Resonator", tc = "Throes of Chaos";
        AiChoiceTests.Seat a = AiChoiceTests.board(2, 3, null, "p1hand=Cloudkin Seer", "p1battlefield=" + many("Island", 6) + ";" + sr, "p0battlefield=Forest");
        f.check(!a.cast("Opponent", sr).isEmpty(), sr + " copies the Seer's card: " + a.log);
        AiChoiceTests.Seat b = play(f, tc, 3, null, "p1hand=" + tc, "p1battlefield=" + many("Mountain", 4), "p1library=Mountain;Hill Giant;Shock;Mountain", "p0battlefield=Forest");
        f.check(b.cast("Opponent", tc).size() == 2 && !b.cast("Opponent", "Shock").isEmpty(), tc + " is cast, and what it finds: " + b.log);
        f.done();
    }

    private static void mana() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String ht = "High Tide", pf = "Past in Flames", gi = "Grinning Ignus";
        AiChoiceTests.Seat a = play(f, ht, 3, null, "p1hand=" + ht + ";Air Elemental", "p1battlefield=" + many("Island", 4), "p1library=" + many("Shock", 9), "p0battlefield=Forest");
        f.check(a.cast("Opponent", ht).size() == 1 && a.on("Opponent", "Air Elemental") == 1, ht + " pays for the Air Elemental: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + ht, "p1battlefield=" + many("Island", 6), "p1library=" + many("Shock", 9), "p0battlefield=Forest");
        f.check(b.cast("Opponent", ht).isEmpty(), "not with nothing to pay for: " + b.log);
        AiChoiceTests.Seat c = play(f, pf, 3, null, "p1hand=" + pf, "p1battlefield=" + many("Mountain", 8), "p1graveyard=Lava Axe;Lava Spike;Lightning Strike", "p1library=" + many("Mountain", 9), "p0battlefield=Forest;Hill Giant");
        f.check(c.cast("Opponent", pf).size() == 1 && c.log.stream().filter(l -> l.startsWith("CAST Opponent")).count() >= 2, pf + " and then a spell from the graveyard: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p1hand=" + pf, "p1battlefield=" + many("Mountain", 4), "p1graveyard=Lava Axe", "p1library=" + many("Mountain", 9), "p0battlefield=Forest");
        f.check(d.cast("Opponent", pf).isEmpty(), "not without mana for what it gives back: " + d.log);
        AiChoiceTests.Seat e = play(f, gi, 3, null, "p1hand=" + gi, "p1battlefield=" + many("Mountain", 3), "p0battlefield=Forest");
        f.check(e.on("Opponent", gi) == 1, gi + " as the 2/2 it is: " + e.log);
        f.done();
    }

    private static void risk() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String an = "Ad Nauseam", ff = "Final Fortune", dc = "Demonic Consultation", ma = "Minds Aglow", mw = "Master Warcraft";
        String deck = "p1library=" + many("Hill Giant", 12) + ";" + many("Swamp", 14) + ";" + many("Raging Goblin", 24);
        AiChoiceTests.Seat a = play(f, an, 2, null, "p1life=40", "p1hand=" + an, "p1battlefield=" + many("Swamp", 5), deck, "p0battlefield=Forest");
        f.check(a.cast("Opponent", an).size() == 1 && a.life("Opponent") >= 12 && a.life("Opponent") < 40, an + " at the end of your turn, and it stops in time: life " + a.life("Opponent") + " " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 2, null, "p1life=15", "p1hand=" + an, "p1battlefield=" + many("Swamp", 5), deck, "p0battlefield=Forest");
        f.check(b.cast("Opponent", an).isEmpty(), "not at 15 life: " + b.log);
        AiChoiceTests.Seat c = play(f, ff, 4, null, "p0life=17", "p1hand=" + ff, "p1battlefield=" + many("Mountain", 2) + ";" + many("Hill Giant", 4), "p0battlefield=Forest;Wall of Wood");
        f.check(!c.cast("Opponent", ff).isEmpty() , ff + " when the extra turn wins: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 3, null, "p0life=20", "p1hand=" + ff, "p1battlefield=" + many("Mountain", 2) + ";Hill Giant", "p0battlefield=Forest;Wall of Wood");
        f.check(d.cast("Opponent", ff).isEmpty(), "not when it only loses the game: " + d.log);
        AiChoiceTests.Seat e = play(f, dc, 3, null, "p1life=30", "p1hand=" + dc + ";Hill Giant;Colossal Dreadmaw", "p1battlefield=Swamp;Swamp", deck, "p0battlefield=Forest");
        f.check(e.cast("Opponent", dc).size() == 1 && e.on("Opponent", "Swamp") == 3, dc + " finds the third land: " + e.log);
        AiChoiceTests.Seat g = AiChoiceTests.board(2, 3, null, "p1life=30", "p1hand=" + dc + ";Swamp;Swamp", "p1battlefield=Swamp;Swamp", deck, "p0battlefield=Forest");
        f.check(g.cast("Opponent", dc).isEmpty(), "not with a land in hand: " + g.log);
        AiChoiceTests.Seat h = play(f, mw, 2, AiChoiceTests::attackAll, "p1life=14", "p1hand=" + mw, "p1battlefield=Plains;Plains;Mountain;Mountain", "p0battlefield=Forest;" + many("Colossal Dreadmaw", 2));
        f.check(h.cast("Opponent", mw).size() == 1 && h.life("Opponent") == 14, mw + ": nobody attacks this turn: life " + h.life("Opponent") + " " + h.log);
        AiChoiceTests.Seat i = play(f, ma, 3, null, "p1hand=" + ma, "p1battlefield=" + many("Island", 5), deck, "p0hand=" + many("Shock", 5), "p0battlefield=Forest");
        f.check(i.cast("Opponent", ma).size() == 1, ma + " with an empty hand: " + i.log);
        f.done();
    }

    private static void creatures() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String dr = "Disaster Radius", sd = "Synthetic Destiny", te = "Tortured Existence", wr = "Wave of Reckoning", ws = "Wild Magic Surge";
        AiChoiceTests.Seat a = play(f, dr, 3, null, "p1hand=" + dr + ";Colossal Dreadmaw;Raging Goblin", "p1battlefield=" + many("Mountain", 7), "p0battlefield=Forest;Serra Angel;Hill Giant;Hill Giant");
        f.check(a.cast("Opponent", dr).size() == 1 && a.on("You", "Serra Angel") + a.on("You", "Hill Giant") == 0, dr + " shows the Dreadmaw, not the Goblin: " + a.log);
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 3, null, "p1hand=" + dr + ";Raging Goblin", "p1battlefield=" + many("Mountain", 7), "p0battlefield=Forest;Serra Angel;Hill Giant");
        f.check(b.cast("Opponent", dr).isEmpty(), "not for 1 damage: " + b.log);
        AiChoiceTests.Seat c = play(f, sd, 4, null, "p1hand=" + sd, "p1battlefield=" + many("Island", 6) + ";" + many("Raging Goblin", 3), "p1library=" + many("Island", 9) + ";" + many("Colossal Dreadmaw", 9), "p0battlefield=Forest;Colossal Dreadmaw");
        f.check(!c.cast("Opponent", sd).isEmpty() && c.on("Opponent", "Colossal Dreadmaw") == 3, sd + " turns three Goblins into Dreadmaws: " + c.log);
        AiChoiceTests.Seat d = AiChoiceTests.board(2, 4, null, "p1hand=" + sd, "p1battlefield=" + many("Island", 6) + ";" + many("Colossal Dreadmaw", 3), "p1library=" + many("Island", 9) + ";" + many("Raging Goblin", 9), "p0battlefield=Forest");
        f.check(d.cast("Opponent", sd).isEmpty(), "and not the other way round: " + d.log);
        AiChoiceTests.Seat e = play(f, te, 3, null, "p1battlefield=Swamp;Mountain;Swamp;Swamp;" + te, "p1hand=Raging Goblin", "p1graveyard=Juggernaut", "p1library=" + many("Swamp", 9), "p0battlefield=Forest");
        f.check(e.has(te) || e.on("Opponent", "Juggernaut") == 1, te + ": the Juggernaut back for a Goblin: " + e.log);
        AiChoiceTests.Seat g = play(f, wr, 3, null, "p1hand=" + wr, "p1battlefield=" + many("Plains", 5), "p0battlefield=Forest;Hill Giant;Hill Giant;Colossal Dreadmaw");
        f.check(g.cast("Opponent", wr).size() == 1 && g.on("You", "Hill Giant") == 0, wr + ": " + g.log);
        AiChoiceTests.Seat h = play(f, ws, 3, null, "p1hand=" + ws, "p1battlefield=Mountain;Mountain", "p0battlefield=Forest;Colossal Dreadmaw;Llanowar Elves", "p0library=" + many("Llanowar Elves", 12));
        f.check(h.cast("Opponent", ws).size() == 1 && h.on("You", "Colossal Dreadmaw") == 0, ws + " on the Dreadmaw: " + h.log);
        AiChoiceTests.Seat i = AiChoiceTests.board(2, 3, null, "p1hand=" + ws, "p1battlefield=Mountain;Mountain", "p0battlefield=Forest;Llanowar Elves", "p0library=" + many("Llanowar Elves", 12));
        f.check(i.cast("Opponent", ws).isEmpty(), "not on an Elf: " + i.log);
        f.done();
    }

    /** Cards that were cast and then only lay there. */
    private static void abilities() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String sr = "Scroll Rack", is = "Isochron Scepter", le = "Lady Evangela", va = "Vanishing", me = "Mirror Entity", gg = "Ghoulcaller Gisa", lib = "p1library=" + many("Hill Giant", 20);
        AiChoiceTests.Seat a = AiChoiceTests.board(2, 3, null, "p1hand=" + many("Forest", 4), "p1battlefield=" + many("Forest", 6) + ";" + sr, lib, "p0battlefield=Forest");
        f.check(a.cast("Opponent", sr).size() == 1 && !a.cast("Opponent", "Hill Giant").isEmpty() | a.has(sr), sr + " changes spare lands for new cards: " + a.log);
        AiChoiceTests.Seat b = play(f, is, 5, null, "p1hand=" + is + ";Terminate", "p1battlefield=" + many("Mountain", 4), "p1library=" + many("Mountain", 20), "p0battlefield=Forest;Serra Angel;Hill Giant");
        f.check(!b.cast("Opponent", "Terminate").isEmpty(), is + " casts the Terminate it has no black mana for: " + b.log);
        AiChoiceTests.Seat c = AiChoiceTests.board(2, 2, AiChoiceTests.attackAll(), "p1life=20", "p1battlefield=Plains;Island;Swamp;" + le, lib, "p0battlefield=Forest;Colossal Dreadmaw");
        f.check(c.cast("Opponent", le).size() == 1 && c.life("Opponent") == 20, le + " stops the Dreadmaw: " + c.life("Opponent") + " " + c.log);
        AiChoiceTests.Seat d = play(f, va, 4, null, "p1hand=" + va, "p1battlefield=" + many("Island", 5), "p1library=" + many("Island", 20), "p0battlefield=Forest;Colossal Dreadmaw");
        f.check(d.cast("Opponent", va).size() >= 2, va + " sits on the Dreadmaw and takes it away before it attacks: " + d.log);
        AiChoiceTests.Seat e = AiChoiceTests.board(2, 3, null, "p0life=12", "p1battlefield=" + many("Plains", 6) + ";" + me + ";Raging Goblin;Raging Goblin", "p1library=" + many("Plains", 20), "p0battlefield=Forest");
        f.check(!e.has("ATTACK Opponent") || !e.cast("Opponent", me).isEmpty(), me + " makes what got through big: " + e.log);
        AiChoiceTests.Seat g = AiChoiceTests.board(2, 3, null, "p1battlefield=" + many("Swamp", 3) + ";" + gg + ";Ball Lightning;Colossal Dreadmaw", "p1library=" + many("Swamp", 20), "p0battlefield=Forest;Wall of Wood");
        f.check(!g.cast("Opponent", gg).isEmpty(), gg + " makes Zombies of a big one: " + g.log);
        f.done();
    }

    private static void precons() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String ll = "Life's Legacy", fc = "Fire Covenant", ps = "Pact of the Serpent", so = "Selective Obliteration", tf = "Turn to Frog", br = "Barter in Blood", lib = "p1library=" + many("Hill Giant", 25);
        AiChoiceTests.Seat a = play(f, ll, 3, null, "p1hand=" + ll, "p1battlefield=" + many("Forest", 2) + ";Phyrexian Dreadnought;Llanowar Elves", lib, "p0battlefield=Forest;Wall of Wood");
        f.check(a.cast("Opponent", ll).size() == 1 && a.on("Opponent", "Phyrexian Dreadnought") == 0, ll + " with the 12/12: " + a.log);
        AiChoiceTests.Seat b = play(f, fc, 3, null, "p1life=30", "p1hand=" + fc, "p1battlefield=Swamp;Mountain;Swamp", lib, "p0battlefield=Forest;Serra Angel;Air Elemental;Hill Giant");
        f.check(b.cast("Opponent", fc).size() == 1 && b.on("You", "Serra Angel") + b.on("You", "Air Elemental") == 0 && b.life("Opponent") >= 12, fc + " kills the two best: life " + b.life("Opponent") + " " + b.log);
        AiChoiceTests.Seat c = play(f, ps, 3, null, "p1hand=" + ps, "p1battlefield=" + many("Swamp", 3) + ";" + many("Raging Goblin", 3), lib, "p0battlefield=Forest;Wall of Wood");
        f.check(c.cast("Opponent", ps).size() == 1 && c.life("Opponent") == 27, ps + " for three Goblins: life " + c.life("Opponent") + " " + c.log);
        AiChoiceTests.Seat d = play(f, tf, 2, AiChoiceTests::attackAll, "p1hand=" + tf, "p1battlefield=Island;Island", lib, "p0battlefield=Forest;" + many("Colossal Dreadmaw", 1));
        f.check(d.cast("Opponent", tf).size() <= 1, tf + ": " + d.life("Opponent") + " " + d.log);
        AiChoiceTests.Seat e = play(f, br, 3, null, "p1hand=" + br, "p1battlefield=" + many("Swamp", 4), lib, "p0battlefield=Forest;Serra Angel;Air Elemental");
        f.check(e.cast("Opponent", br).size() == 1 && e.on("You", "Serra Angel") == 0, br + " (the general rule): " + e.log);
        AiChoiceTests.Seat g = AiChoiceTests.board(2, 3, null, "p1hand=" + br, "p1battlefield=" + many("Swamp", 4) + ";Juggernaut;Juggernaut", lib, "p0battlefield=Forest;Llanowar Elves");
        f.check(g.cast("Opponent", br).isEmpty(), "not when it costs more itself: " + g.log);
        f.done();
    }

    private static void redirect() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        String you = "p0battlefield=Swamp;Swamp;Swamp;Serra Angel;Llanowar Elves";
        for (String[] c : new String[][] { { "Bolt Bend", many("Mountain", 4) }, { "Misdirection", many("Island", 5) }, { "Imp's Mischief", "Swamp;Swamp" },
                { "Wild Ricochet", many("Mountain", 4) }, { "Commandeer", many("Island", 7) } }) {
            AiChoiceTests.Seat a = play(f, c[0], 2, () -> AiChoiceTests.castAt("Murder", "Colossal Dreadmaw"), "p0hand=Murder", you, "p1hand=" + c[0], "p1battlefield=" + c[1] + ";Colossal Dreadmaw");
            f.check(a.cast("Opponent", c[0]).size() == 1 && a.on("You", "Serra Angel") == 0 && a.on("Opponent", "Colossal Dreadmaw") == 1, c[0] + ": Murder goes to the Angel: " + a.log);
        }
        AiChoiceTests.Seat b = AiChoiceTests.board(2, 2, AiChoiceTests.castAt("Murder", "Llanowar Elves"), "p0hand=Murder", "p0battlefield=Swamp;Swamp;Swamp", "p1hand=Misdirection", "p1battlefield=" + many("Island", 5) + ";Llanowar Elves");
        f.check(b.cast("Opponent", "Misdirection").isEmpty(), "not without another creature to hit: " + b.log);
        f.done();
    }

    private static void welder() throws Exception {
        AiChoiceTests.Findings f = new AiChoiceTests.Findings();
        AiChoiceTests.Seat a = play(f, "Goblin Welder", 5, null, "p1battlefield=Goblin Welder;Pilgrim's Eye;Mountain", "p1graveyard=Wurmcoil Engine", "p0battlefield=Forest;Wall of Wood");
        f.check(a.on("Opponent", "Wurmcoil Engine") == 1, "Goblin Welder: Pilgrim's Eye for the Wurmcoil Engine: " + a.log);
        f.done();
    }
}
