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
            Abyssal Persecutor
            Acorn Catapult
            Act of Authority
            Aeon Chronicler
            Aeon Engine
            Aethermage's Touch
            Alliance of Arms
            Angel of Salvation
            Archon of Valor's Reach
            Ashling the Pilgrim
            Aven Mimeomancer
            Barter in Blood
            Bathe in Light
            Benevolent Offering
            Blood Rites
            Bloodthirsty Adversary
            Boltbender
            Brass Squire
            Brave the Elements
            Breath of Fury
            Carnage Altar
            Cauldron of Souls
            Chromeshell Crab
            Cleansing Beam
            Collective Voyage
            Commune with Lava
            Confiscation Coup
            Cream of the Crop
            Creeping Renaissance
            Crown of Doom
            Dance of the Manse
            Dauntless Escort
            Divine Reckoning
            Djinn Illuminatus
            Djinn of Infinite Deceits
            Djinn of Wishes
            Dominate
            Domineering Will
            Doomsday Confluence
            Drawn from Dreams
            Dregs of Sorrow
            Dulcet Sirens
            Eight-and-a-Half-Tails
            Elsewhere Flask
            Entrancing Melody
            Esix, Fractal Bloom
            Evolution Charm
            Evolutionary Leap
            Eye of Doom
            Fiery Gambit
            Firespout
            Flickerform
            Flickering Ward
            Footbottom Feast
            Frenetic Sliver
            Ghoulcaller Gisa
            Gideon Jura
            Gideon, Champion of Justice
            Gift of Doom
            Goblin Archaeologist
            Goblin Cadets
            God-Eternal Bontu
            Grab the Reins
            Grell Philosopher
            Grimoire of the Dead
            Grixis Charm
            Harsh Mercy
            Havengul Lich
            Hua Tuo, Honored Physician
            Immoral Bargain
            Immovable Rod
            Improbable Alliance
            Incandescent Soulstoke
            Incite Rebellion
            Infernal Offering
            Inkfathom Witch
            Intellectual Offering
            Ion Storm
            Jar of Eyeballs
            Jund Charm
            Kami of Ancient Law
            Karplusan Minotaur
            Kheru Spellsnatcher
            Knollspine Dragon
            Lady Evangela
            Lavabrink Floodgates
            Long-Term Plans
            Magma Giant
            Magmatic Insight
            Magus of the Candelabra
            Manascape Refractor
            Marauding Raptor
            Marsh Flitter
            Masterful Replication
            Mirror of the Forebears
            Mission Briefing
            Moonlight Bargain
            Nahiri, the Lithomancer
            Nantuko Cultivator
            Netherborn Altar
            Night Soil
            Nightshade Assassin
            Nullmage Shepherd
            Ob Nixilis of the Black Oath
            Obscuring Aether
            Odric, Master Tactician
            Overcharged Amalgam
            Patron of the Nezumi
            Pavel Chekov, First Posting
            Peel from Reality
            Perpetual Timepiece
            Phyrexian Plaguelord
            Phyrexian Processor
            Plague Boiler
            Polymorphist's Jest
            Portal Mage
            Predict
            Primordial Mist
            Prismatic Strands
            Promise of Power
            Proteus Staff
            Psionic Ritual
            Quagmire Druid
            Read the Runes
            Recurring Insight
            Reshape
            Sacred Mesa
            Scrap Mastery
            Selesnya Eulogist
            Serene Master
            Shaper Parasite
            Shared Fate
            Shared Trauma
            Shielded by Faith
            Single Combat
            Skeletal Scrying
            Skyscribing
            Skyship Plunderer
            Slate of Ancestry
            Slaughter the Strong
            Slobad, Goblin Tinkerer
            Snakeform
            Soothsaying
            Space Beleren
            Spelltwine
            Squallmonger
            Squee's Revenge
            Strategic Planning
            Stronghold Assassin
            Sudden Demise
            Suffer the Past
            Surveyor's Scope
            Sword of the Paruns
            Syr Elenora, the Discerning
            Tahngarth, First Mate
            Taigam, Sidisi's Hand
            Tergrid's Shadow
            Titan's Presence
            Trench Gorger
            Turn to Frog
            Vanishing
            Vault 21: House Gambit
            Vedalken Plotter
            Vish Kal, Blood Arbiter
            Wake the Dead
            Wall of Limbs
            Willbender
            Winding Way
            Winter, Cynical Opportunist
            Xenagos, the Reveler
            Zedruu the Greathearted
            Zombie Infestation
            Zur's Weirding
            Pact of the Serpent
            Selective Obliteration
            Fire Covenant
            Profane Transfusion
            Call for Aid
            Cruel Entertainment
            Hellish Rebuke
            Memory Plunder
            Life's Legacy
            Momentous Fall
            Summary Dismissal
            Time Stop
            Armed and Armored
            Marath, Will of the Wild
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
