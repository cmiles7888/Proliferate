// mtg-ar bridge tests. Copyright (C) 2026 Tyler Domingue. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import static mtgar.bridge.LiveTests.check;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;

/** My Collection with Forge's real card list, DeckImport and the app's server (a server of its own on empty folders). Registered in LiveTests. */
final class CollectionForgeTests {
    private CollectionForgeTests() {}

    private static final class Srv {
        final Path root = Files.createTempDirectory("collection-app"), decks = Files.createDirectories(root.resolve("decks"));
        final int port = OnlineTests.freePort();
        Srv() throws Exception {
            TesterServer.forHost(decks.toFile(), root.resolve("results").toFile(), LiveTests.bridge.resolve("web/tester.html").toFile(), OnlineTests.freePort(), null, root.resolve("records.json").toFile()).start(port);
        }
        JsonObject send(HttpRequest.Builder b) throws Exception { return JsonParser.parseString(HttpClient.newHttpClient().send(b.build(), HttpResponse.BodyHandlers.ofString()).body()).getAsJsonObject(); }
        JsonObject get(String path) throws Exception { return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))); }
        JsonObject post(String path, String json) throws Exception { return send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).POST(HttpRequest.BodyPublishers.ofString(json))); }
    }

    static void cards() {
        long t = System.currentTimeMillis();
        CollectionCards c = CollectionCards.forge();
        System.out.println("  " + c.size() + " cards in " + (System.currentTimeMillis() - t) + " ms");
        check(c.size() > 30_000, "all cards: " + c.size());
        for (String[] x : new String[][] {{"Akoum Warrior // Akoum Teeth", "Akoum Warrior"}, {"Brazen Borrower // Petty Theft", "Brazen Borrower"}, {"Fire // Ice", "Fire // Ice"}, {"Lim-Dul's Vault", "Lim-D\u00FBl's Vault"},
                {"Aang's Shelter", "Teferi's Protection"}, {"Sol Ring (Extended Art)", "Sol Ring"}, {"Grave Researcher // Reanimate", "Grave Researcher"}})
            check(x[1].equals(c.name(x[0])), x[0] + " -> " + c.name(x[0]));
        check(c.print("Sol Ring", "cmr", "", "472", false).sure(), "Sol Ring CMR 472");
        check(c.print("Abzan Charm", "LIST", "The List Reprints", "C16-177", false).toString().contains("PLST"), "The List: " + c.print("Abzan Charm", "LIST", "The List Reprints", "C16-177", false));
        check("Norman Osborn".equals(c.name("Goben, Gene-Splice Savant")) && c.print("Norman Osborn", "OM1", "", "30", false).equals(new CollectionCards.Print("OM1", "30", true)), "a set that prints another name: " + c.name("Goben, Gene-Splice Savant") + " " + c.print("Norman Osborn", "OM1", "", "30", false));
        for (String messy : new String[] {"41 or 442", "41; 442 if foil", "41/442", "41\u2013442"})
            check(c.print("Sphinx's Approach", "FRA", "", messy, false).equals(new CollectionCards.Print("FRA", "41", false)), messy + " -> " + c.print("Sphinx's Approach", "FRA", "", messy, false));
        CollectionReader.Read read = new CollectionReader.Read();
        new CollectionReader(c).read(read, "a.csv", "Quantity,Card,Set code,Pack,Deck or use\n1,Sol Ring,CMR,one,x\n");
        check(read.notes.toString().contains("left aside: Pack, Deck or use."), "columns we don't use are named: " + read.notes);
        check(c.staple("Sol Ring") > 50 && c.staple("Sol Ring") > c.staple("Atraxa, Praetors' Voice"), "staples from the precons: " + c.staple("Sol Ring"));
    }

    static void server() throws Exception {
        Srv s = new Srv();
        String precon = LiveGame.preconNames().get(40);
        JsonObject o = s.post("/api/collection/deck/own", "{\"precon\":" + new com.google.gson.JsonPrimitive(precon) + "}");
        check(o.get("ok").getAsBoolean() && o.get("size").getAsInt() >= 99 && o.getAsJsonArray("commanders").size() > 0, "a precon in one step: " + o);
        int size = o.get("owned").getAsInt();
        String list = s.post("/api/collection/deck/own", "{\"precon\":" + new com.google.gson.JsonPrimitive(precon) + "}").get("error").getAsString();
        check(list.contains("already"), "not by mistake a second time: " + list);
        // a deck of the player's, through DeckImport: commander found by the blank line, maybeboard left out, versions kept
        Files.writeString(s.decks.resolve("Mine.txt"), "1 Atraxa, Praetors' Voice\n\n1 Sol Ring (CMR) 472\n1 Naturalize\n97 Forest\n\nMaybeboard\n1 Rhystic Study\n");
        o = s.post("/api/collection/deck/own", "{\"file\":\"Mine.txt\"}");
        check(o.get("ok").getAsBoolean() && o.get("size").getAsInt() == 100 && o.get("commanders").toString().equals("[\"Atraxa, Praetors' Voice\"]"), "My Decks: " + o);
        int id = o.get("id").getAsInt();
        JsonObject d = s.get("/api/collection/deck?deck=" + id);
        check(d.get("list").getAsString().contains("Sol Ring (CMR) 472") && !d.get("list").getAsString().contains("Rhystic"), "its list: " + d.get("list"));
        check(!d.get("listChanged").getAsBoolean() && !d.get("fileGone").getAsBoolean(), "" + d);
        o = s.get("/api/collection/card?name=naturalize");
        check(o.get("owned").getAsInt() >= 1 && o.get("text").getAsString().contains("Mine 1"), "where it is: " + o);
        // the file's new name, its name taken by a new deck after a delete, and back
        s.post("/api/deck/rename", "{\"from\":\"Mine.txt\",\"to\":\"Yours\"}");
        check(s.get("/api/collection/deck?deck=" + id).get("file").getAsString().equals("Yours.txt"), "follows a rename");
        String key = s.post("/api/deck/delete", "{\"file\":\"Yours.txt\"}").get("trashed").getAsString();
        check(s.get("/api/collection/deck?deck=" + id).get("fileGone").getAsBoolean() && s.get("/api/collection").get("owned").getAsInt() == size + 100, "the deck file deleted: the paper cards are still owned");
        s.post("/api/deck/save", "{\"name\":\"Yours\",\"text\":\"1 Sol Ring\"}");
        check(!s.get("/api/collection/deck?deck=" + id).get("file").getAsString().equals("Yours.txt"), "another deck of that name isn't the owned one");
        // import, over HTTP
        o = s.post("/api/collection/import", "{\"text\":\"3 Sol Ring\\n1 Opt (XLN) 65\\n2 Nobody Knows This Card\\n\"}");
        check(o.get("ok").getAsBoolean() && o.get("imported").getAsInt() == 4 && o.get("notRecognised").getAsInt() == 2, "import: " + o.get("text"));
        check(Files.isRegularFile(s.root.resolve("collection/collection.json.gz")), "in the data folder");
        check(s.post("/api/collection/undo", "{\"confirm\":true}").get("owned").getAsInt() == size + 100, "undone");
        check(!s.get("/api/collection/import").get("ok").getAsBoolean(), "a change needs POST");
        check(!s.post("/api/collection/import", "nonsense").get("ok").getAsBoolean(), "not JSON");
        check(s.post("/api/collection/deck/own", "{\"file\":\"../records.json\"}").has("error"), "only files from My Decks");
        JsonArray a = s.get("/api/collection/decks").getAsJsonArray("decks");
        check(a.size() == 2 && a.toString().contains(precon.replace("\"", "")), "" + a.size());
    }
}
