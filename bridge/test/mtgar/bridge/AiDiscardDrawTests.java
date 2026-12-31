package mtgar.bridge;

import forge.ai.LobbyPlayerAi;
import forge.deck.Deck;
import forge.game.Game;
import forge.game.GameRules;
import forge.game.GameStage;
import forge.game.GameType;
import forge.game.Match;
import forge.game.ability.AbilityUtils;
import forge.game.ability.ApiType;
import forge.game.card.Card;
import forge.game.phase.PhaseType;
import forge.game.player.Player;
import forge.game.player.RegisteredPlayer;
import forge.game.spellability.SpellAbility;
import forge.game.trigger.Trigger;
import forge.game.zone.ZoneType;
import forge.model.FModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** fb-0661: what an AI gives up for "discard up to N cards, then draw that many". Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later. */
final class AiDiscardDrawTests {
    static void run() throws Exception {
        List<String> bad = new ArrayList<>();
        discardDraw(bad);
        LiveTests.check(bad.isEmpty(), String.join("; ", bad));
    }

    private static Card put(String name, Player p, ZoneType zone) {
        Card c = Card.fromPaperCard(FModel.getMagicDb().getCommonCards().getCard(name), p);
        c.setGameTimestamp(p.getGame().getNextTimestamp());
        p.getZone(zone).add(c);
        if (zone == ZoneType.Battlefield) c.setSickness(false);
        return c;
    }

    /** fb-0661: "discard up to two cards, then draw that many": what is worth less than a new card goes, the rest stays, and the library never runs out. */
    private static void discardDraw(List<String> bad) {
        String[][] boards = {   // the card, lands in play, in hand, more in play, library, what is discarded, cards drawn
            { "Daretti, Scrap Savant", "8", "Mountain;Mountain;Lightning Bolt", "", "20", "Mountain, Mountain", "2" },
            { "Daretti, Scrap Savant", "8", "Mountain;Mountain;Mountain;Lightning Bolt", "", "20", "Mountain, Mountain", "2" },
            { "Daretti, Scrap Savant", "3", "Mountain;Mountain;Lightning Bolt;Hill Giant", "", "20", "", "0" },
            { "Daretti, Scrap Savant", "8", "Shivan Dragon;Lightning Bolt", "", "20", "", "0" },
            { "Daretti, Scrap Savant", "4", "Stormtide Leviathan;Mountain;Lightning Bolt", "", "20", "Stormtide Leviathan", "1" },
            { "Daretti, Scrap Savant", "6", "Krenko, Mob Boss;Lightning Bolt", "Krenko, Mob Boss", "20", "Krenko, Mob Boss", "1" },
            { "Daretti, Scrap Savant", "8", "Mountain;Mountain;Lightning Bolt", "", "4", "Mountain", "1" },
            { "Daretti, Scrap Savant", "8", "Mountain;Mountain;Lightning Bolt", "", "3", "", "0" },
            { "Daretti, Scrap Savant", "8", "Mountain;Mountain;Lightning Bolt", "", "0", "", "0" },
            { "Tersa Lightshatter", "8", "Mountain;Mountain;Lightning Bolt", "", "20", "Mountain, Mountain", "2" },
            { "Colossus of the Blood Age", "8", "Mountain;Mountain;Mountain;Lightning Bolt", "", "20", "Mountain, Mountain, Mountain", "4" },
        };
        for (String[] b : boards) {
            List<RegisteredPlayer> seats = new ArrayList<>();
            for (int i = 0; i < 2; i++) seats.add(new RegisteredPlayer(new Deck()).setPlayer(new LobbyPlayerAi("P" + i, null)));
            GameRules rules = new GameRules(GameType.Constructed);
            Game g = new Game(seats, rules, new Match(rules, seats, "Test"));
            g.setAge(GameStage.Play);
            Player ai = g.getPlayers().get(0);
            for (int i = 0; i < Integer.parseInt(b[4]); i++) put("Runeclaw Bear", ai, ZoneType.Library);
            for (int i = 0; i < 20; i++) put("Runeclaw Bear", g.getPlayers().get(1), ZoneType.Library);
            g.setStartingPlayer(ai);
            g.getPhaseHandler().devModeSet(PhaseType.MAIN2, ai);
            for (int i = 0; i < Integer.parseInt(b[1]); i++) put("Mountain", ai, ZoneType.Battlefield);
            for (String c : b[2].split(";")) put(c, ai, ZoneType.Hand);
            if (!b[3].isEmpty()) put(b[3], ai, ZoneType.Battlefield);
            Card card = put(b[0], ai, ZoneType.Battlefield);
            SpellAbility sa = null;
            for (SpellAbility s : card.getSpellAbilities()) if (s.getApi() == ApiType.Discard) sa = s;
            for (Trigger t : card.getTriggers()) if (sa == null) for (SpellAbility s = t.ensureAbility(); s != null; s = s.getSubAbility()) if (s.getApi() == ApiType.Discard) sa = s;
            sa.setActivatingPlayer(ai);
            AbilityUtils.resolve(sa);
            List<String> gone = new ArrayList<>();
            for (Card c : ai.getCardsIn(ZoneType.Graveyard)) gone.add(c.getName());
            Collections.sort(gone);
            int drawn = Integer.parseInt(b[4]) - ai.getCardsIn(ZoneType.Library).size();
            String got = String.join(", ", gone) + " / " + drawn, want = b[5] + " / " + b[6];
            System.out.println("  " + b[0] + ", " + b[1] + " lands, hand " + b[2] + ", library " + b[4] + ": " + got);
            if (!got.equals(want)) bad.add(b[0] + " with " + b[1] + " lands, " + b[2] + ", library " + b[4] + ": " + got + " instead of " + want);
        }
    }
}
