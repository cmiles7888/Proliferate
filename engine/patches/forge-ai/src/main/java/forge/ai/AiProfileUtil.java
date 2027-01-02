/*
 * Forge: Play Magic: the Gathering.
 * Copyright (C) 2013  Forge Team
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 * 
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * 
 * You should have received a copy of the GNU General Public License
 * along with this program.  If not, see <http://www.gnu.org/licenses/>.
 */
package forge.ai;

import com.google.common.base.Enums;
import forge.LobbyPlayer;
import forge.game.player.Player;
import forge.util.Aggregates;
import forge.util.FileUtil;
import forge.util.TextUtil;
import org.apache.commons.lang3.ArrayUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Holds default AI personality profile values in an enum.
 * Loads profile from the given text file when setProfile is called.
 * If a requested value is not loaded from a profile, default is returned.
 * 
 * @author Forge
 * @version $Id: AIProfile.java 20169 2013-03-08 08:24:17Z Agetian $
 */
public class AiProfileUtil {
    private static Map<String, Map<AiProps, String>> loadedProfiles = new java.util.LinkedHashMap<>();

    private static String AI_PROFILE_DIR;
    private static final String AI_PROFILE_EXT = ".ai";

    public static final String AI_PROFILE_RANDOM_MATCH = "Random (Every Match)";
    public static final String AI_PROFILE_RANDOM_DUEL = "Random (Every Game)";

    public enum AISideboardingMode {
        Off,
        AI,
        HumanForAI;

        public static AISideboardingMode normalizedValueOf(String value) {
            return valueOf(value.replace(" ", ""));
        }
    }

    private static AISideboardingMode aiSideboardingMode = AISideboardingMode.Off;

    public static AISideboardingMode getAISideboardingMode() {
        return aiSideboardingMode;
    }

    public static void setAiSideboardingMode(AISideboardingMode mode) {
        aiSideboardingMode = mode;
    }

    /** Builds an AI profile file name with full relative 
     * path based on the profile name. 
     * @param profileName the name of the profile.
     * @return the full relative path and file name for the given profile.
     */
    private static String buildFileName(final String profileName) {
        return TextUtil.concatNoSpace(AI_PROFILE_DIR, "/", profileName, AI_PROFILE_EXT);
    }
    
    /**
     * Load all profiles
     */
    public static final void loadAllProfiles(String aiProfileDir) {
        AI_PROFILE_DIR = aiProfileDir;

        loadedProfiles.clear();
        List<String> availableProfiles = getAvailableProfiles();
        for (String profile : availableProfiles) {
            loadedProfiles.put(profile, loadProfile(profile));
        }
    }
    
    /**
     * Load a single profile.
     * @param profileName a profile to load.
     */
    private static Map<AiProps, String> loadProfile(final String profileName) {
        Map<AiProps, String> profileMap = new java.util.LinkedHashMap<>();

        List<String> lines = FileUtil.readFile(buildFileName(profileName));
        for (String line : lines) {
            if (line.startsWith("#") || line.length() == 0) {
                continue;
            }

            final String[] split = line.split("=");

            AiProps prop = Enums.getIfPresent(AiProps.class, split[0]).orNull();
            if (prop == null) {
                continue;
            }

            if (split.length == 2) {
                profileMap.put(prop, split[1]);
            } else if (split.length == 1 && line.endsWith("=")) {
                profileMap.put(prop, "");
            }
        }

        return profileMap;
    }

    public static String getProperty(final Player p, final AiProps propName) {
        final String own = deckProperty(p, propName);   // Proliferate (deck AI hints): the deck's own play style
        if (own != null) {
            return own;
        }
        String prop = AiProfileUtil.getAIProp(p.getLobbyPlayer(), propName);

        if (prop == null || prop.isEmpty()) {
            // TODO if p is human try to predict some values from previous plays or something
            return propName.getDefault();
        }

        return prop;
    }
    /** Proliferate (deck AI hints): the start of a profile setting that a deck gives its own AI, "AiProp$PLAY_AGGRO$true". */
    public static final String DECK_PROP = "AiProp$";

    /** The settings of each deck, worked out once per version of its hints (the AI reads settings thousands of times a turn). */
    private static final Map<forge.deck.Deck, Object[]> DECK_PROPS = java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

    /**
     * Proliferate (deck AI hints): the value the player's deck gives this profile setting ("AiProp$NAME$value" in the deck's
     * AI hints: a play style its owner chose, see bridge DeckHints), or null. It goes before the profile, for this player only.
     */
    static String deckProperty(final Player p, final AiProps propName) {
        final Map<String, String> own = deckProperties(p);
        return own == null ? null : own.get(propName.name());
    }

    private static Map<String, String> deckProperties(final Player p) {
        final forge.deck.Deck deck;
        try {
            if (p == null || p.getGame() == null || p.getGame().getMatch() == null) {
                return null;
            }
            final forge.game.player.RegisteredPlayer rp = p.getRegisteredPlayer();
            deck = rp == null ? null : rp.getDeck();
        } catch (final RuntimeException e) {   // indexOf -1: a player still being made, or outside the match's list
            return null;
        }
        if (deck == null || deck.getAiHints().isEmpty()) {
            return null;
        }
        final int version = deck.getAiHints().hashCode();
        final Object[] known = DECK_PROPS.get(deck);
        if (known != null && (Integer) known[0] == version) {
            @SuppressWarnings("unchecked") final Map<String, String> m = (Map<String, String>) known[1];
            return m;
        }
        Map<String, String> m = null;
        for (final String h : deck.getAiHints()) {
            if (!h.regionMatches(true, 0, DECK_PROP, 0, DECK_PROP.length())) {
                continue;
            }
            final String[] part = h.substring(DECK_PROP.length()).split("\\$", 2);
            if (part.length == 2 && Enums.getIfPresent(AiProps.class, part[0].trim()).isPresent()) {
                if (m == null) {
                    m = new java.util.HashMap<>();
                }
                m.put(part[0].trim(), part[1].trim());
            }
        }
        DECK_PROPS.put(deck, new Object[] { version, m });
        return m;
    }

    public static int getIntProperty(final Player p, final AiProps propName) {
        return Integer.parseInt(getProperty(p, propName));
    }
    public static boolean getBoolProperty(final Player p, final AiProps propName) {
        return Boolean.parseBoolean(getProperty(p, propName));
    }

    /**
     * Returns an AI property value for the current profile.
     * 
     * @param fp0 an AI property.
     * @return String
     */
    public static String getAIProp(final LobbyPlayer p, final AiProps fp0) {
        String val = null;
        if (!(p instanceof LobbyPlayerAi))
            return "";
        String profile = ((LobbyPlayerAi) p).getAiProfile();
       
        if (loadedProfiles.get(profile) != null) {
            val = loadedProfiles.get(profile).get(fp0);
        }
        if (val == null) { val = fp0.getDefault(); }

        return val;
    }

    /**
     * Returns an array of strings containing all available profiles.
     * @return ArrayList<String> - an array of strings containing all 
     * available profiles.
     */
    public static List<String> getAvailableProfiles() {
        final List<String> availableProfiles = new ArrayList<>();

        final File dir = new File(AI_PROFILE_DIR);
        final String[] children = dir.list();
        if (children == null) {
            System.err.println("AIProfile > can't find AI profile directory!");
        } else {
            for (String child : children) {
                if (child.endsWith(AI_PROFILE_EXT)) {
                    availableProfiles.add(child.substring(0, child.length() - AI_PROFILE_EXT.length()));
                }
            }
        }

        return availableProfiles;
    }
    
    /**
     * Returns an array of strings containing all available profiles including 
     * the special "Random" profiles.
     * @return ArrayList<String> - an array list of strings containing all 
     * available profiles including special random profile tags.
     */
    public static List<String> getProfilesDisplayList() {
        final List<String> availableProfiles = new ArrayList<>();
        availableProfiles.add(AI_PROFILE_RANDOM_MATCH);
        availableProfiles.add(AI_PROFILE_RANDOM_DUEL);
        availableProfiles.addAll(getAvailableProfiles());

        return availableProfiles;
    }
    
    public static String[] getProfilesArray() {
        return getProfilesDisplayList().toArray(ArrayUtils.EMPTY_STRING_ARRAY);
    }

    /**
     * Returns a random personality from the currently available ones.
     * @return String - a string containing a random profile from all the
     * currently available ones.
     */
    public static String getRandomProfile() {
        return Aggregates.random(getAvailableProfiles());
    }

    /**
     * Simple class test facility for AiProfileUtil.
     *-/
    public static void selfTest() {
        final LobbyPlayer activePlayer = Singletons.getControl().getPlayer().getLobbyPlayer();
        System.out.println(String.format("Current profile = %s", activePlayer.getAiProfile()));
        ArrayList<String> profiles = getAvailableProfiles();
        System.out.println(String.format("Available profiles: %s", profiles));
        if (profiles.size() > 0) {
            System.out.println(String.format("Loading all profiles..."));
            loadAllProfiles();
            System.out.println(String.format("Setting profile %s...", profiles.get(0)));
            activePlayer.setAiProfile(profiles.get(0));
            for (AiProps property : AiProps.values()) {
                System.out.println(String.format("%s = %s", property, getAIProp(activePlayer, property)));
            }
            String randomProfile = getRandomProfile();
            System.out.println(String.format("Loading random profile %s...", randomProfile));
            activePlayer.setAiProfile(randomProfile);
            for (AiProps property : AiProps.values()) {
                System.out.println(String.format("%s = %s", property, getAIProp(activePlayer, property)));
            }
        }
    }
    */
}
