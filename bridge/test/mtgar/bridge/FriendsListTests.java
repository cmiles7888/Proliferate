// Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;

/**
 * Friends list and open tables (Friends.java, OnlineHost, tools/relay-cloudflare/src/friends.js), whole apps on one relay:
 *   friendsList     two apps: request by code, yes, who is there, invite and join, no thanks, remove, block, the line breaks, the app starts again
 *   openTables      four apps: find a game, knock, let in, only ready words, full, remove, block, started, the host leaves
 *   friendsOldRelay a relay without this part: the app says so, and rooms work as before
 *   oneAgainstOne   two people and no AI, through the relay, in Commander and in Constructed: whole games, then back to the room
 * friendsList and openTables need the Cloudflare relay: RELAY=cloudflare (and RELAY_NODE = node 22 or newer).
 */
public class FriendsListTests {
    private static void check(boolean ok, String what) { LiveTests.check(ok, what); }
    private static String str(JsonObject o, String k) { return ScriptPolicy.str(o, k); }
    private static boolean cloudflare() { return "cloudflare".equals(System.getenv("RELAY")); }

    /** One installed Proliferate with its own data folder. */
    static final class App implements AutoCloseable {
        final String name;
        final Path tmp;
        final int relay, lan = OnlineTests.freePort();
        AppServer app;
        OnlineHost on;

        App(String name, int relay) throws Exception {
            this.name = name;
            this.relay = relay;
            tmp = Files.createTempDirectory("friends-" + name);
            start();
        }

        void start() throws Exception {
            Files.createDirectories(tmp.resolve("my-decks"));
            app = new AppServer(tmp.resolve("my-decks").toFile(), LiveTests.bridge.resolve("web"), OnlineTests.freePort());
            app.prefs = null;
            app.value.setRecords(tmp.resolve("rec.json"));
            app.configureOnline(lan, "127.0.0.1", "ws://127.0.0.1:" + relay);
            on = app.online();
            on.friendsDir = tmp.resolve("friends");
        }

        JsonObject open() throws Exception {
            does("open", "{'name':'" + name + "'}");
            OnlineTests.waitFor(() -> "ready".equals(str(view(), "status")), 20000, () -> name + "'s line: " + view());
            return view();
        }

        JsonObject view() { try { return on.friends().api("", new JsonObject(), ""); } catch (RuntimeException e) { throw e; } }
        JsonObject ask(String what, String body) { return on.friendsApi(what, OnlineTests.obj(body)); }
        void does(String what, String body) { JsonObject r = ask(what, body); check(FriendSeatTests.ok(r), name + " " + what + ": " + r.get("error")); }
        String no(String what, String body) { JsonObject r = ask(what, body); check(!FriendSeatTests.ok(r), name + " " + what + " is refused: " + r); return str(r, "error"); }

        /** The entry of this name in one of the lists, or null. */
        JsonObject in(String list, String who) {
            for (var e : view().getAsJsonArray(list)) if (who.equals(str(e.getAsJsonObject(), "name"))) return e.getAsJsonObject();
            return null;
        }

        String state(String who) { JsonObject f = in("friends", who); return f == null ? "no friend" : str(f, "state"); }
        void sees(String who, String state) throws Exception { OnlineTests.waitFor(() -> state(who).equals(state), 15000, () -> name + " sees " + who + " " + state + ": " + view()); }
        JsonObject gets(String list, String who) throws Exception { OnlineTests.waitFor(() -> in(list, who) != null, 15000, () -> name + " has " + who + " in " + list + ": " + view()); return in(list, who); }
        void loses(String list, String who) throws Exception { OnlineTests.waitFor(() -> in(list, who) == null, 15000, () -> name + " has " + who + " no more in " + list + ": " + view()); }

        JsonObject host(String more) throws Exception {
            JsonObject h = on.host(OnlineTests.obj("{'name':'" + name + "','format':'commander','deck':{'random':true},'lan':false,'online':true," + more + "}"));
            check(FriendSeatTests.ok(h), name + " hosts: " + h);
            OnlineTests.waitFor(() -> "ready".equals(str(on.hostView().getAsJsonObject("online"), "status")), 30000, "the room is online");
            return on.hostView();
        }

        String url(String code) { return "ws://127.0.0.1:" + relay + "/g/" + code; }

        /** As the page does it: with my friend code, and with the pass if I was let in. */
        FriendsLinkTests.Friend join(String code, String pass) throws Exception {
            var f = new FriendsLinkTests.Friend(name, url(code));
            JsonObject l = f.hello(",'friend':'" + str(view(), "code") + "','pass':'" + pass + "'");
            check("lobby".equals(str(l, "type")), name + " is in the room: " + l);
            f.key = str(l, "key");
            return f;
        }

        void quit() { if (on.hosting()) on.stopHosting("The host closed Proliferate."); on.friends().end(); app.stop("over"); }
        @Override public void close() { quit(); }
    }

    /** Two apps become friends. */
    private static void friends(App a, App b) throws Exception {
        a.does("add", "{'code':'" + Friends.show(str(b.view(), "code")).toLowerCase() + "'}");
        b.does("accept", "{'id':'" + str(b.gets("asks", a.name), "id") + "'}");
        a.sees(b.name, "online");
        b.sees(a.name, "online");
    }

    static void friendsList() throws Exception {
        if (!cloudflare()) { System.out.println("  (needs RELAY=cloudflare; not run)"); return; }
        int port = OnlineTests.freePort();
        Process relay = OnlineTests.startRelay(port);
        try (App ann = new App("Ann", port); App ben = new App("Ben", port)) {
            JsonObject v = ann.open();
            String mine = str(v, "code");
            check(mine.matches("[A-HJ-NP-Z2-9]{12}"), "a friend code: " + mine);
            check(ann.no("add", "{'code':'" + mine + "'}").contains("your own"), "my own code");
            check(ann.no("add", "{'code':'K7QP'}").contains("12 letters"), "half a code: what one looks like");
            String key = Files.readString(ann.tmp.resolve("friends/key"));
            check(!v.toString().contains(key.substring(0, 40)) && !Files.readString(ann.tmp.resolve("friends/friends.json")).contains(key.substring(0, 40)), "the key stays in its own file");
            ben.open();
            friends(ann, ben);
            check(ann.view().getAsJsonArray("wants").isEmpty() && ben.view().getAsJsonArray("asks").isEmpty(), "nothing is open any more");
            check(ann.no("add", "{'code':'" + str(ben.view(), "code") + "'}").contains("already"), "already friends");
            ann.does("state", "{'playing':true}");
            ben.sees("Ann", "game");
            ann.does("state", "{'playing':false}");
            ben.sees("Ann", "online");

            // an invite into a room for friends only
            String annsBen = str(ann.in("friends", "Ben"), "id"), bensAnn = str(ben.in("friends", "Ann"), "id");
            check(ann.no("invite", "{'id':'" + annsBen + "'}").contains("Open a table"), "no room, no invite");
            JsonObject room = ann.host("'seats':[{'kind':'friend'},{'kind':'ai'}]");
            check(ben.view().getAsJsonArray("tables").isEmpty() && !ann.on.hostView().get("open").getAsBoolean(), "friends only is what a room is by itself");
            ann.does("invite", "{'id':'" + annsBen + "'}");
            JsonObject inv = ben.gets("invites", "Ann");
            check(str(inv, "code").equals(str(room, "code")) && inv.get("free").getAsInt() == 1 && "commander".equals(str(inv, "format")), "Ann invites Ben, one seat free: " + inv);
            check("sent".equals(str(ann.in("friends", "Ben"), "invited")), "Ann sees that it is on its way");
            check(ben.app.status().getAsJsonObject("people").getAsJsonArray("invites").size() == 1, "every page of Ben's window hears of it (/api/status)");
            ben.does("answer", "{'id':'" + bensAnn + "','ok':false}");
            OnlineTests.waitFor(() -> "no".equals(str(ann.in("friends", "Ben"), "invited")), 5000, "Ben says no thanks");
            ann.does("invite", "{'id':'" + annsBen + "'}");
            String code = str(ben.gets("invites", "Ann"), "code");
            var seat = ben.join(code, "");
            check(str(OnlineTests.hostSeat(ann.on, "Ben"), "friend").equals(str(ben.view(), "code")), "Ann's room knows Ben's friend code");
            check(ann.no("invite", "{'id':'" + annsBen + "'}").contains("taken"), "the seat is taken");
            seat.lobby.send(OnlineTests.obj("{'type':'chat','text':'We talk as before'}"));
            OnlineTests.waitFor(() -> ann.on.hostView().getAsJsonArray("chat").toString().contains("We talk as before"), 5000, "free words among friends");
            ann.on.stopHosting("closed");
            ben.loses("invites", "Ann");

            // the line breaks; the app starts again; the list is kept, without anybody opening the page
            relay.destroy();
            relay.waitFor(5, TimeUnit.SECONDS);
            ann.sees("Ben", "offline");
            relay = OnlineTests.startRelay(port);
            ann.sees("Ben", "online");
            ben.sees("Ann", "online");
            String id = str(ann.view(), "code");
            ann.quit();
            ben.sees("Ann", "offline");
            check(ben.no("invite", "{'id':'" + bensAnn + "'}").contains("Open a table"), "no room there either");
            ben.host("'seats':[{'kind':'friend'}]");
            check(ben.no("invite", "{'id':'" + bensAnn + "'}").contains("Copy the link"), "not there: send the link");
            ben.on.stopHosting("closed");
            ann.start();
            check(ann.app.status().has("people") || Friends.used(ann.on.friendsDir), "the list is there");
            ann.on.friendsNews();
            ann.sees("Ben", "online");
            check(id.equals(str(ann.view(), "code")), "still the same person");

            // remove, no thanks, block
            ann.does("remove", "{'id':'" + annsBen + "'}");
            ben.loses("friends", "Ann");
            check(ann.in("friends", "Ben") == null, "gone on both sides");
            ann.does("add", "{'code':'" + str(ben.view(), "code") + "','name':'Ben'}");
            ben.does("refuse", "{'id':'" + str(ben.gets("asks", "Ann"), "id") + "'}");
            ann.loses("wants", "Ben");
            check(str(ann.view(), "note").contains("Ben did not take"), "Ann reads it: " + ann.view().get("note"));
            ann.does("add", "{'code':'" + str(ben.view(), "code") + "','name':'Ben'}");
            ann.loses("wants", "Ben");
            check(ben.view().getAsJsonArray("asks").isEmpty(), "Ben is not asked twice");
            friends(ben, ann);
            ben.does("block", "{'id':'" + bensAnn + "'}");
            ann.sees("Ben", "offline");
            check(ben.in("friends", "Ann") == null && ben.in("blocked", "Ann") != null, "blocked: out of the list");
            ann.does("remove", "{'id':'" + annsBen + "'}");
            ann.does("add", "{'code':'" + str(ben.view(), "code") + "','name':'Ben'}");
            Thread.sleep(800);
            check(ben.view().getAsJsonArray("asks").isEmpty() && ann.in("wants", "Ben") != null, "a blocked one can't ask, and isn't told");
            JsonObject bens = ben.host("'seats':[{'kind':'friend'}]");
            JsonObject no = new FriendsLinkTests.Friend("Ann", ann.url(str(bens, "code"))).hello(",'friend':'" + str(ann.view(), "code") + "'");
            check("refused".equals(str(no, "type")), "nor come in with the code: " + no);
            ben.does("unblock", "{'code':'" + str(ann.view(), "code") + "'}");
            ben.gets("asks", "Ann");
            // and away while nobody needs the line (nobody in the list, page closed) is Friends.wanted(): see friendslist.check.mjs for the page
        } finally {
            relay.destroy();
            relay.waitFor(5, TimeUnit.SECONDS);
        }
    }

    static void openTables() throws Exception {
        if (!cloudflare()) { System.out.println("  (needs RELAY=cloudflare; not run)"); return; }
        int port = OnlineTests.freePort();
        Process relay = OnlineTests.startRelay(port);
        try (App hana = new App("Hana", port); App ben = new App("Ben", port); App cat = new App("Cat", port); App dan = new App("Dan", port)) {
            for (App a : new App[] {hana, ben, cat, dan}) a.open();
            for (App a : new App[] {ben, cat, dan}) { a.does("look", "{'on':true}"); check(a.view().getAsJsonArray("tables").isEmpty(), "nobody plays yet"); }
            check(!FriendSeatTests.ok(hana.on.host(OnlineTests.obj("{'name':'Hana','deck':{'random':true},'open':true,'online':true,'lan':false,'seats':[{'kind':'friend'},{'kind':'friend'},{'kind':'friend'},{'kind':'friend'}]}"))), "four people at most");
            JsonObject room = hana.host("'open':true,'power':2,'seats':[{'kind':'friend'},{'kind':'friend'}]");
            String code = str(room, "code");
            JsonObject t = ben.gets("tables", "Hana");
            check(t.get("people").getAsInt() == 3 && t.get("free").getAsInt() == 2 && t.get("power").getAsInt() == 2 && "commander".equals(str(t, "format")), "the table on the list: " + t);
            check(!ben.view().toString().contains(code), "its code is not");
            check(!hana.on.hostView().has("talk"), "no voice room with strangers");
            // Ben knocks and is let in; he gets no code before
            ben.does("knock", "{'table':'" + str(t, "id") + "'}");
            JsonObject at = hana.gets("knocks", "Ben");
            check("waiting".equals(str(ben.view().getAsJsonObject("knock"), "state")) && !ben.view().toString().contains(code), "Ben waits");
            hana.does("let", "{'id':'" + str(at, "id") + "','ok':true}");
            OnlineTests.waitFor(() -> "in".equals(str(ben.view().getAsJsonObject("knock"), "state")), 5000, "Ben is let in");
            JsonObject in = ben.view().getAsJsonObject("knock");
            check(code.equals(str(in, "code")), "with the code");
            var b = ben.join(code, str(in, "pass"));
            OnlineTests.waitFor(() -> cat.in("tables", "Hana") != null && cat.in("tables", "Hana").get("free").getAsInt() == 1, 5000, "one seat less on the list");
            JsonObject seat = OnlineTests.hostSeat(hana.on, "Ben");
            check(str(seat, "friend").equals(str(ben.view(), "code")) && seat.has("stranger"), "who he is, from the relay: " + seat);
            // only the ready words, no names of own decks
            b.lobby.send(OnlineTests.obj("{'type':'chat','text':'my address is ...'}"));
            check(b.lobby.nextOfType("notice", 5000) != null, "free words: told that there are only the ready ones");
            b.lobby.send(OnlineTests.obj("{'type':'chat','text':'Good game'}"));
            OnlineTests.waitFor(() -> hana.on.hostView().getAsJsonArray("chat").toString().contains("Good game"), 5000, "a ready one goes through");
            check(!hana.on.hostView().getAsJsonArray("chat").toString().contains("address") && !FriendSeatTests.ok(hana.on.hostChat("hello stranger")), "nothing free in either direction");
            JsonObject deck = new JsonObject();
            deck.addProperty("type", "deck");
            deck.addProperty("name", "call 555 1234");
            deck.addProperty("text", "Commander\n1 Krenko, Mob Boss\n\nDeck\n99 Mountain");
            b.lobby.send(deck);
            check(b.lobby.nextOfType("deckOk", 30000) != null, "Ben's own deck");
            check("Own deck".equals(str(OnlineTests.hostSeat(hana.on, "Ben"), "deck")) && str(OnlineTests.hostSeat(hana.on, "Ben"), "commander").contains("Krenko"), "its name is his own words: not shown; the commander is");
            // no to Cat; Dan takes the last seat; full = off the list
            cat.does("knock", "{'table':'" + str(t, "id") + "'}");
            hana.does("let", "{'id':'" + str(hana.gets("knocks", "Cat"), "id") + "','ok':false}");
            OnlineTests.waitFor(() -> "no".equals(str(cat.view().getAsJsonObject("knock"), "state")), 5000, "Cat hears no");
            dan.does("knock", "{'table':'" + str(t, "id") + "'}");
            hana.does("let", "{'id':'" + str(hana.gets("knocks", "Dan"), "id") + "','ok':true}");
            cat.loses("tables", "Hana");   // (promised: nobody else is let in meanwhile)
            var d = dan.join(code, str(dan.view().getAsJsonObject("knock"), "pass"));
            cat.loses("tables", "Hana");
            // removed: the seat is free again, on a new code
            check(FriendSeatTests.ok(hana.on.kick(str(OnlineTests.hostSeat(hana.on, "Dan"), "id"))), "Dan is removed");
            check(d.lobby.nextOfType("kicked", 5000) != null, "he is told");
            check(!code.equals(str(hana.on.hostView(), "code")), "the code he knows is worth nothing any more");
            check("refused".equals(str(new FriendsLinkTests.Friend("Dan", dan.url(code)).hello(""), "type")), "he can't come back with it");
            JsonObject again = cat.gets("tables", "Hana");
            check(b.lobby.closeCode < 0, "Ben noticed nothing");
            hana.does("block", "{'code':'" + str(dan.view(), "code") + "','name':'Dan'}");
            dan.loses("tables", "Hana");
            check(cat.in("tables", "Hana") != null, "for the others it is there");
            // the game starts: off the list
            b.lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            OnlineTests.waitFor(() -> OnlineTests.hostSeat(hana.on, "Ben").get("ready").getAsBoolean(), 5000, "Ben is ready");
            cat.does("knock", "{'table':'" + str(again, "id") + "'}");
            hana.gets("knocks", "Cat");
            JsonObject st = hana.on.start(new JsonObject());
            check(st.has("ws"), "the game starts: " + st);
            cat.loses("tables", "Hana");
            OnlineTests.waitFor(() -> java.util.List.of("gone", "no").contains(str(cat.view().getAsJsonObject("knock"), "state")), 5000, () -> "Cat, who waited, hears it: " + cat.view().get("knock"));
            hana.app.stop("over");
            check(FriendSeatTests.ok(hana.on.again()), "back in the room");
            cat.gets("tables", "Hana");
            // the host closes the app: gone at once
            long now = System.currentTimeMillis();
            hana.quit();
            cat.loses("tables", "Hana");
            check(System.currentTimeMillis() - now < 4000, "at once");
        } finally {
            relay.destroy();
            relay.waitFor(5, TimeUnit.SECONDS);
        }
    }

    static void friendsOldRelay() throws Exception {
        int port = OnlineTests.freePort();
        Process relay = OnlineTests.startRelay(false, port);
        try (App ann = new App("Ann", port)) {
            ann.does("open", "{'name':'Ann'}");
            OnlineTests.waitFor(() -> "old".equals(str(ann.view(), "status")), 20000, () -> "an older relay: the page can say so: " + ann.view());
            JsonObject r = ann.host("'open':true,'seats':[{'kind':'friend'}]");
            var g = new FriendsLinkTests.Friend("Gus", ann.url(str(r, "code")));
            check("lobby".equals(str(g.hello(""), "type")), "the room works as before, with the code");
        } finally {
            relay.destroy();
            relay.waitFor(5, TimeUnit.SECONDS);
        }
    }

    /** 1 against 1, no AI, through the relay: a whole game, back to the room, and a second one. */
    static void oneAgainstOne() throws Exception {
        for (boolean commander : new boolean[] {true, false}) {
            int port = OnlineTests.freePort();
            Process relay = OnlineTests.startRelay(port);
            try (App hana = new App("Hana", port)) {
                String[] list = commander ? new String[] {"Commander\n1 Krenko, Mob Boss\n\nDeck\n40 Mountain\n59 Mountain", "Commander\n1 Krenko, Mob Boss\n\nDeck\n99 Mountain"}
                        : new String[] {"Deck\n24 Mountain\n4 Raging Goblin\n4 Goblin Piker\n4 Shock\n4 Lightning Strike\n4 Hill Giant\n4 Fire Elemental\n4 Goblin Chieftain\n4 Lava Axe\n4 Volcanic Hammer",
                                "Deck\n24 Forest\n4 Grizzly Bears\n4 Llanowar Elves\n4 Centaur Courser\n4 Giant Growth\n4 Elvish Mystic\n4 Trained Armodon\n4 Spined Wurm\n4 Runeclaw Bear\n4 Garruk's Companion"};
                Files.writeString(hana.tmp.resolve("my-decks/Mine.txt"), list[0]);
                JsonObject h = hana.on.host(OnlineTests.obj("{'name':'Hana','format':'" + (commander ? "commander" : "constructed") + "','deck':{'file':'Mine.txt'},'lan':false,'online':true,'seats':[{'kind':'friend'}]}"));
                check(FriendSeatTests.ok(h), "the room: " + h);
                OnlineTests.waitFor(() -> "ready".equals(str(hana.on.hostView().getAsJsonObject("online"), "status")), 30000, "online");
                var gus = new FriendsLinkTests.Friend("Gus", hana.url(str(h, "code")));
                JsonObject l = gus.hello("");
                check(l.getAsJsonArray("seats").size() == 2 && !l.toString().contains("\"ai\""), "two seats, no AI: " + l);
                for (int game = 1; game <= 2; game++) {
                    boolean whole1 = game > 1;   // (the first Constructed game goes to its own end)
                    JsonObject deck = new JsonObject();
                    deck.addProperty("type", "deck");
                    deck.addProperty("name", "Gus's deck");
                    deck.addProperty("text", list[1]);
                    gus.lobby.in.clear();
                    gus.lobby.send(deck);
                    check(gus.lobby.nextOfType("deckOk", 30000) != null, "his deck");
                    gus.lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
                    OnlineTests.waitFor(() -> OnlineTests.hostSeat(hana.on, "Gus").get("ready").getAsBoolean(), 5000, "ready");
                    JsonObject st = hana.on.start(new JsonObject());
                    check(st.has("ws") && st.getAsJsonArray("players").size() == 2, "a game of two: " + st);
                    RandomPolicy mine = new RandomPolicy(5 + game);
                    WebSocketClientChannel table = new WebSocketClientChannel(st.get("ws").getAsString(), 1);
                    Thread t = new Thread(() -> { JsonObject m; while ((m = table.receive()) != null) { JsonObject r = mine.onMessage(m); if (r != null && !r.has("concede")) table.send(r); } }, "hana");
                    t.setDaemon(true);
                    t.start();
                    gus.over = false;
                    gus.token = str(gus.lobby.nextOfType("start", 20000), "token");
                    int before = gus.asked.get();
                    gus.sit();
                    OnlineTests.waitFor(() -> gus.over || gus.asked.get() - before > (commander || whole1 ? 40 : 5000), 200000, () -> "the game goes on: " + gus.asked.get() + " " + gus.error);
                    int asked = gus.asked.get() - before;
                    boolean whole = gus.over;
                    if (!whole) {   // (long: one of them gives up, as people do)
                        gus.quiet = true;
                        Thread.sleep(300);
                        gus.ws.send("{\"concede\":true}");
                        OnlineTests.waitFor(() -> gus.over, 30000, "Gus gives up: the game is over for both");
                        gus.quiet = false;
                    }
                    OnlineTests.waitFor(() -> "over".equals(str(hana.app.status(), "status")), 10000, "over for the host");
                    System.out.println("  " + (commander ? "Commander" : "Constructed") + " game " + game + ": Gus was asked " + asked + " times" + (whole ? ", played to the end" : ", then gave up") + "; winners " + hana.app.status().get("winners"));
                    gus.stop = true;
                    check(FriendSeatTests.ok(hana.on.again()), "back in the room");
                    Thread.sleep(300);
                    gus.stop = false;
                }
            } finally {
                relay.destroy();
                relay.waitFor(5, TimeUnit.SECONDS);
            }
        }
    }
}
