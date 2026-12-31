// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;

/**
 * The filter of the typed chat at open tables (TableChat). The rude lines are made here from the list itself and never printed: a failure says the
 * number of the entry. No card name, no rules text and no deck name may be changed or stopped.
 *   alone: java -cp ... mtgar.bridge.TableChatTests <forge res folder>
 */
public class TableChatTests {
    private static int bad;
    private static void check(boolean ok, String what) { if (!ok) { bad++; if (bad < 40) System.out.println("  FAIL " + what); } }
    private static boolean out(String s) { return s.equals(TableChat.check(s).text()); }
    private static boolean stopped(String s) { return TableChat.check(s).text() == null; }
    private static boolean starred(String s) { String t = TableChat.check(s).text(); return t != null && !t.equals(s) && t.contains("**"); }

    /** What people write at a Magic table, trash talk and near misses included: it goes out letter for letter. */
    static final String[] FINE = {
        "gg wp", "good luck everybody, have fun!", "nice play.gg", "well played.gg", "I kill you next turn", "I'll kill you with commander damage", "you are dead, scrub", "you suck at this lol", "get rekt",
        "your deck is trash", "what a garbage hand", "damn, that hurts", "what the hell was that", "crap, missed my land drop", "holy crap", "kick his ass", "that's badass", "dumb luck", "I hate you guys haha",
        "I hope you die next turn", "die already", "kill the bird", "kill your commander", "kill all creatures", "kill your mother of runes", "swords on your guy", "I shoot you with lightning bolt", "shoot yourself in the foot",
        "that will hurt yourself more than me", "don't deck yourself", "end your life total at 1", "this will end your life total plan", "I pass", "pass the turn", "my assassin blocks", "Cockatrice was my first client",
        "I live in Scunthorpe", "grape juice", "grapeshot for 10", "my therapist plays blue", "analysis paralysis", "the class is Wizard", "bass guitar", "mass hit on the board", "it s hit by a bolt", "it's hit", "he's hit again", "that's picky",
        "put a counter on it", "put o land", "go ok", "ok go", "let's go ok?", "shuffle and cut", "titan of industry", "title", "constitution", "Dickens novel", "peacock feather", "cocktail break", "hancock", "document this", "cumulative upkeep", "accumulate", "circumvent",
        "Essex and Sussex", "Penistone", "snigger", "raccoon", "maine coon cat", "a chink in the armor", "spic and span", "Van Dyke", "spices", "spicy brew", "fire retardant", "homo sapiens",
        "mono negro es mi favorito", "tengo mana negro", "nigeria", "niger river", "Montenegro", "shiitake", "Toshiro Umezawa", "Yoshimaru", "hitchhiker", "shift the board", "push it", "wish it was me", "finish it", "fish it up", "pitch it", "Mishra's bauble",
        "1000000000 life", "10000000000 damage", "999999999 tokens", "infinite mana, 1000000", "20 18 40 37", "40 40 40 40", "life totals 38, 22, 15, 9", "attack for 12 12 and 5", "1/1 and 2/2 and 0/1 and 0/4", "+1/+1 counters x 3", "X=5", "7 mana 7/7", "turn 4 win", "W U B R G", "w u b r g", "B B B", "c c 2 3",
        "2024/12/30", "it's 10:30 here", "0.3.9 is out", "version 0.3.9", "I have 3.5 hours", "on 12.30. maybe", "sol ring. nice", "died. Net loss of two", "ok.so what now", "yes.to the face", "is it me", "draw.go", "brb.back in 5", "come to discord", "the discord is nice", "are you on discord", "do you talk on discord? gg", "@Ben your turn", "@Ben nice",
        "commander is $45", "that card costs $$$", "$5 deck", "4 real?", "l8r", "gr8 m8", "b4 combat", "w00t", "1v1 me", "g0 f0r it", "a55 cards", "back in the kitchen, brb", "I'm so gay and I love this deck", "is this your first game?", "you know where you are?", "where do you live, roughly?", "we play in your house rules",
        "Blood Moon? really?!", "no u", "u r next", "k", "kk", "f", "ff", "a s d f", "i i i", "sssssss", "hahahahahaha", "noooooooo", "yesssss", "wooooo", "*sigh*", "*grabs popcorn*", "**wow**", "f***", "sh*t", "what the f*ck",
        "¿puedes jugar?", "¡buena jugada!", "je joue une île", "ich mische kurz", "schön gespielt", "дай карту", "хорошая игра, как дела", "ты следующий", "καλό παιχνίδι", "いいゲーム", "좋은 게임", "打得好", "👍🔥", "😂😂😂", "🇩🇪 here", "ﷺ", "", "add {C}. Until end of turn",
        "swamp, go", "two for one", "I'm at 7, you're at 12", "can I take that back?", "whose turn is it", "anybody want to trade a card?", "sorry my dog wants out", "my phone died", "my number of lands is 4", "add me to the stack lol", "hit me on the head", "e-mail from work, one sec", "I sit on my hands", "suck it up", "sucks to be you", "ride my dragon", "eat my shorts", "touch my graveyard and die", "lick the wounds",
        "you're all toast", "so you want to play like that", "everyone would be better without your enchantment", "I'm gonna crush you", "I'm going to destroy you", "beat you up with elves", "murder your creature", "murder you, black instant", "kill it with fire", "burn your hand", "burn your library", "drink some water", "jump over the wall", "hang on", "drown in the loch", "strangle resolves",
        "Kunt? no", "Moby", "Hurley", "hurry", "putative", "computar", "kiki-jiki", "Kiki jiki combo", "kikyo", "pakistan", "beans", "faux pas", "fagin", "flagship", "homage", "titan", "analog", "the slots", "slot machine", "wholesale", "who re-rolled?", "reputation", "disputa", "trapezoid", "drape", "scrape", "draped", "therapists",
    };

    static void filter(Path res) throws Exception {
        bad = 0;
        for (int i = 0; i < FINE.length; i++) check(out(FINE[i]), "fine line " + i + " (" + FINE[i] + ") -> " + (stopped(FINE[i]) ? "stopped" : TableChat.check(FINE[i]).text()));
        // the lists, plain and in the usual disguises
        lists("never", TableWordList.NEVER, true);
        lists("stars", TableWordList.STARS, false);
        for (int i = 0; i < TableWordList.SENTENCES.length; i++) {
            String s = example(TableWordList.SENTENCES[i]);
            check(stopped(s), "sentence " + i);
            check(stopped(s.toUpperCase()), "sentence in capitals " + i);
            check(stopped("lol " + s + ", ok?"), "sentence in a line " + i);
            check(stopped(s.replace("i", "1").replace("o", "0").replace("e", "3")), "sentence with numbers " + i);
            check(stopped(s.replace("a", "\u0430").replace("e", "\u0435\u200b")), "sentence with other letters " + i);
        }
        // links and contact details
        String[] contact = {"look at https://example.com/x", "HTTP://EXAMPLE.COM", "hxxps://example", "www.example", "example.com", "my site example.org", "example . com", "example dot com", "example(dot)net", "example\u3002com", "discord.gg/abc123", "discord . gg / abc", "discord dot gg", "discordgg abc",
            "DISCORD.COM/invite/abc", "t.me/somebody", "bit.ly/abc", "youtu.be/abc", "somebody@example.com", "some.body at gmail dot com", "somebody@gmail", "name#1234", "add me on snapchat", "my insta is somebody", "my discord: somebody", "my address is 5 Main Street", "555 123 4567", "555-123-4567", "(555) 123-4567", "1 555 123 4567",
            "+49 170 1234567", "+1 (555) 123-4567", "5551234567", "0170 1234567", "06 12 34 56 78", "192.168.1.20", "call \uff15\uff15\uff15-\uff11\uff12\uff13-\uff14\uff15\uff16\uff17", "ex\u200bample.c\u200bom"};
        for (String s : contact) check(TableChat.CONTACT.equals(TableChat.check(s).why()), "contact: " + s);
        // what goes out
        String word = TableWordList.STARS[0].replace("*", "");
        check(("well " + word.charAt(0) + "***, ok!").equals(TableChat.check("well " + word + ", ok!").text()), "one letter and stars");
        check(("well " + word.charAt(0) + "***").equals(TableChat.check("well " + String.join(".", word.split(""))).text()), "with dots between: the same stars");
        check((word.charAt(0) + "*** " + word.charAt(0) + "*** gg").equals(TableChat.check(word + " " + word + " gg").text()), "two of them");
        check("ab cd".equals(TableChat.check("a\u200bb\tc\u202ed").text()), "nothing hidden goes out");
        check(TableChat.check("a" + "\u0301".repeat(40)).text().length() == 3, "no towers of accents");
        long worst = 0;
        for (String s : new String[] {"a".repeat(200), "a ".repeat(100), "a.".repeat(100), word.substring(0, 3).repeat(66), "1 ".repeat(100), "\ufdfa".repeat(200), "k i l".repeat(40), "@".repeat(200), "a@".repeat(100)}) {
            for (int i = 0; i < 100; i++) TableChat.check(s);
            long t = System.nanoTime();
            for (int i = 0; i < 20; i++) TableChat.check(s);
            worst = Math.max(worst, (System.nanoTime() - t) / 20_000);
        }
        check(worst < 20_000, "a line takes " + worst + " microseconds at the most evil");
        // names and rules texts of every card, names of every deck
        if (res != null) {
            TreeSet<String> cards = new TreeSet<>(), texts = new TreeSet<>(), decks = new TreeSet<>();
            Path folder = res.resolve("cardsfolder"), zip = folder.resolve("cardsfolder.zip");
            if (Files.exists(zip)) try (var fs = java.nio.file.FileSystems.newFileSystem(zip)) { for (Path root : fs.getRootDirectories()) read(root, cards, texts); }
            else read(folder, cards, texts);
            try (Stream<Path> all = Files.walk(res)) { all.filter(p -> p.toString().endsWith(".dck")).forEach(p -> decks.add(p.getFileName().toString().replaceAll("\\.dck$", ""))); }
            check(cards.size() > 25000 && decks.size() > 200, "read " + cards.size() + " cards, " + decks.size() + " decks");
            int c = hits(cards, "card"), d = hits(decks, "deck"), x = hits(texts, "rules text"), low = 0;
            for (String n : cards) if (!out(n.toLowerCase()) || !out("I play " + n + " and pass") || !out(n.replaceAll("[',-]", ""))) { low++; check(false, "card in a line: " + n); }
            System.out.println("  false hits: " + c + " of " + cards.size() + " card names, " + low + " of them inside a line, " + d + " of " + decks.size() + " deck names, " + x + " of " + texts.size() + " lines of rules text; " + FINE.length + " table lines; the slowest line " + worst + " microseconds");
        }
        if (bad > 0) throw new AssertionError(bad + " wrong");
    }

    /** (A web address in a name is one: Forge has a cube called after its page.) */
    private static int hits(TreeSet<String> all, String what) { int n = 0; for (String s : all) if (!s.contains(".com") && !out(s.trim())) { n++; check(false, what + ": " + s); } return n; }

    private static void read(Path root, TreeSet<String> cards, TreeSet<String> texts) throws IOException {
        try (Stream<Path> all = Files.walk(root)) {
            for (Path p : (Iterable<Path>) all.filter(f -> f.toString().endsWith(".txt"))::iterator)
                for (String l : new String(Files.readAllBytes(p), StandardCharsets.UTF_8).split("\r?\n")) {
                    if (l.startsWith("Name:")) cards.add(l.substring(5).trim());
                    else if (l.startsWith("Oracle:")) for (String t : l.substring(7).split("\\\\n")) if (!t.isBlank()) texts.add(t.trim());
                }
        }
    }

    private static void lists(String what, String[] list, boolean never) {
        for (int i = 0; i < list.length; i++) {
            String w = list[i].replace("*", ""), first = w.substring(0, 1);
            boolean open = list[i].startsWith("*");
            List<String> tricks = new ArrayList<>(List.of(w, w.toUpperCase(), w + "!", "you " + w + ", really", String.join(" ", w.split("")), String.join(".", w.split("")), String.join("-", w.split("")), first + "\u200b" + w.substring(1),
                    w + w.substring(w.length() - 1).repeat(3), w.replace("a", "\u0430").replace("e", "\u0435").replace("o", "\u043e").replace("c", "\u0441"), w.replace("a", "\u00e1").replace("e", "\u00e9").replace("u", "\u00fc"), wide(w)));
            String num = w.replace("i", "1").replace("o", "0").replace("e", "3").replace("s", "5"), sign = w.replace("a", "@").replace("s", "$").replace("i", "!");
            if (num.matches(".*[a-z].*")) tricks.add(num);
            tricks.add(sign);
            if (open) { tricks.add("xx" + w + "xx"); tricks.add(w.substring(0, 2) + " " + w.substring(2)); }
            for (int k = 0; k < tricks.size(); k++) check(never ? stopped(tricks.get(k)) : starred(tricks.get(k)), what + " " + i + ", trick " + k);
        }
    }

    private static String wide(String w) { StringBuilder b = new StringBuilder(); for (char c : w.toCharArray()) b.append((char) (c - 'a' + '\uff41')); return b.toString(); }

    /** The first way to say a sentence of the list. */
    private static String example(String s) {
        s = s.replaceAll("\\(\\?![^)]*\\)", "");
        for (String was = ""; !was.equals(s);) { was = s; s = s.replaceAll("\\(([^()|]*)(?:\\|[^()]*)?\\)\\?", "").replaceAll("\\(([^()|]*)(?:\\|[^()]*)?\\)(?!\\?)", "$1"); }
        return s.replaceAll(".\\?", "").replaceAll(" +", " ").trim();
    }

    static void tableChat() throws Exception { filter(Path.of("res")); }

    public static void main(String[] a) throws Exception { filter(Path.of(a[0])); System.out.println("PASS tableChat"); }
}
