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
    static final Set<String> PLAYS = Set.of("""
            Wild Magic Surge
            Shred Memory
            Grinning Ignus
            Lion's Eye Diamond
            Isochron Scepter
            High Tide
            Bubbling Muck
            Demonic Consultation
            Spoils of the Vault
            Past in Flames
            Scroll Rack
            Ad Nauseam
            Final Fortune
            Last Chance
            Warrior's Oath
            Tortured Existence
            Praetor's Grasp
            Scheming Symmetry
            Minds Aglow
            Master Warcraft
            Synthetic Destiny
            Mass Polymorph
            Disaster Radius
            Wave of Reckoning
            Abundance
            Aethersnatch
            Altar of Dementia
            Assault Suit
            Bane of the Living
            Beast Within
            Biomass Mutation
            Black Sun's Zenith
            Bolt Bend
            Bosh, Iron Golem
            Call the Coppercoats
            Carpet of Flowers
            Cataclysmic Gearhulk
            Chainer, Nightmare Adept
            Champion of Stray Souls
            Clock of Omens
            Commandeer
            Copy Enchantment
            Corpse Augur
            Curse of Chaos
            Curse of the Swine
            Daretti, Scrap Savant
            Darksteel Mutation
            Dawnglare Invoker
            Deadly Tempest
            Decree of Pain
            Deflection
            Devoted Druid
            Disciple of Bolas
            Divert
            Eater of Hope
            Embercleave
            Emrakul, the Promised End
            Epic Experiment
            Faithless Looting
            Fresh Meat
            Gaze of Granite
            Ghave, Guru of Spores
            Gitaxian Probe
            Goblin Bombardment
            Goblin Recruiter
            Goblin Welder
            Greater Good
            Hull Breach
            Hunter's Insight
            Illusionist's Gambit
            Imp's Mischief
            Izzet Chemister
            Jolrael, Mwonvuli Recluse
            Kenrith's Transformation
            Kiora's Follower
            Krark-Clan Ironworks
            Magus of the Wheel
            Manifold Key
            Marshal's Anthem
            Meddle
            Mindbreak Trap
            Mirage Mirror
            Mirror Entity
            Misdirection
            Mishra's Bauble
            Misleading Signpost
            Mizzix's Mastery
            Mystic Confluence
            Nightmare Unmaking
            Nyx Weaver
            Oblivion Stone
            Oreskos Explorer
            Patriarch's Bidding
            Phyrexian Reclamation
            Profane Command
            Rakdos Charm
            Rebound
            Reconnaissance
            Redirect
            Reins of Power
            Run Away Together
            Selvala, Explorer Returned
            Shunt
            Springleaf Drum
            Strionic Resonator
            Swerve
            Sylvan Library
            Sylvan Offering
            Sylvan Safekeeper
            Throes of Chaos
            Toxic Deluge
            Trading Post
            Tragic Arrogance
            Treacherous Terrain
            Viscera Seer
            Wild Ricochet
            """.strip().split("\n"));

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
