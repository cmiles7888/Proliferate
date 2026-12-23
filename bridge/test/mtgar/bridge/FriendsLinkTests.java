// Copyright (C) 2026 Smiles. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 0.3.6 play with friends, the connection on the host's side. Everything over the wire, as a friend's page does it.
 *   friendSettings   what a friend sets at the table counts at once and with an answer; the host's Pause and things of the wrong kind don't
 *   relayKeepsClicks 1,000 messages at once from one friend: all arrive, in order, and the friend stays connected
 *   friendCutSeatWaits  the host cuts a friend's connection over the relay: the seat is "away" at once and its time runs
 *   friendDeckTypos  a deck list full of typos keeps nobody else waiting
 *   fourFriendsHome, fourFriendsOnline  a host and four friends, all behind one address, each in the lobby and at the table, one reloading
 *   friendComesBack  a friend is back in the seat with the browser's key, and on another device with the host's code; nobody else is
 */
public class FriendsLinkTests {
    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    /** A host with a room (home network, and through a relay if asked) and friends in it. */
    static final class Party implements AutoCloseable {
        final Path tmp = Files.createTempDirectory("friends-link");
        final int ws = OnlineTests.freePort(), lan = OnlineTests.freePort(), relayPort = OnlineTests.freePort();
        final AppServer app;
        final OnlineHost on;
        Process relay;
        String code;
        final List<Friend> friends = new ArrayList<>();
        WebSocketClientChannel table;
        final RandomPolicy hana = new RandomPolicy(7);

        Party(int friendSeats, int aiSeats, boolean online) throws Exception {
            Files.createDirectories(tmp.resolve("my-decks"));
            if (online) relay = OnlineTests.startRelay(relayPort);
            app = new AppServer(tmp.resolve("my-decks").toFile(), LiveTests.bridge.resolve("web"), ws);
            app.prefs = null;
            app.value.setRecords(tmp.resolve("rec.json"));
            app.configureOnline(lan, "127.0.0.1", online ? "ws://127.0.0.1:" + relayPort : "");
            on = app.online();
            StringBuilder seats = new StringBuilder();
            for (int i = 0; i < friendSeats; i++) seats.append(i > 0 ? "," : "").append("{'kind':'friend'}");
            for (int i = 0; i < aiSeats; i++) seats.append(",{'kind':'ai'}");
            JsonObject h = on.host(OnlineTests.obj("{'name':'Hana','format':'commander','deck':{'random':true},'seats':[" + seats + "],'lan':true,'online':" + online + "}"));
            check(h.has("code"), "hosting: " + h);
            code = h.get("code").getAsString();
            if (online) relayReady();
        }

        void relayReady() throws Exception {
            OnlineTests.waitFor(() -> "ready".equals(on.hostView().getAsJsonObject("online").get("status").getAsString()), 60000,
                    () -> "relay ready: " + on.hostView().getAsJsonObject("online"));
        }

        String url(boolean online) { return online ? "ws://127.0.0.1:" + relayPort + "/g/" + code : "ws://127.0.0.1:" + lan + "/r/" + code; }

        /** A friend says hello, picks a random precon and is ready. */
        Friend join(String name, boolean online) throws Exception {
            Friend f = new Friend(name, url(online));
            JsonObject lobby = f.hello("");
            check("lobby".equals(ScriptPolicy.str(lobby, "type")), name + " is in the lobby: " + lobby);
            f.key = ScriptPolicy.str(lobby, "key");
            f.lobby.send(OnlineTests.obj("{'type':'deck','random':true}"));
            check(f.lobby.nextOfType("deckOk", 30000) != null, name + " has a deck");
            f.lobby.send(OnlineTests.obj("{'type':'ready','ready':true}"));
            friends.add(f);
            return f;
        }

        /** The game starts: the host's table and every friend's, all answering by themselves. */
        void start() throws Exception {
            OnlineTests.waitFor(() -> { int n = 0; for (var s : on.hostView().getAsJsonArray("seats")) if (s.getAsJsonObject().has("id") && s.getAsJsonObject().get("ready").getAsBoolean()) n++; return n == friends.size(); },
                    15000, "all friends are ready");
            JsonObject st = on.start(new JsonObject());
            check(st.has("ws"), "the game started: " + st);
            WebSocketClientChannel ht = table = new WebSocketClientChannel(st.get("ws").getAsString(), 1);
            Thread t = new Thread(() -> { JsonObject m; while ((m = ht.receive()) != null) { JsonObject r = hana.onMessage(m); if (r != null && !r.has("concede")) ht.send(r); } }, "host-table");
            t.setDaemon(true);
            t.start();
            for (Friend f : friends) {
                JsonObject s = f.lobby.nextOfType("start", 20000);
                check(s != null, f.name + " is told that the game starts");
                f.token = ScriptPolicy.str(s, "token");
                f.sit();
            }
        }

        boolean hostSaw(String what) {
            synchronized (hana.received()) { for (JsonObject m : hana.received()) if (m.toString().contains(what)) return true; }
            return false;
        }

        @Override
        public void close() throws Exception {
            for (Friend f : friends) f.stop = true;
            on.stopHosting("test over");
            app.stop("test over");
            if (relay != null) { relay.destroy(); relay.waitFor(5, TimeUnit.SECONDS); }
        }
    }

    /** One friend: a lobby connection and a table that answers by itself (not while "quiet"). */
    static final class Friend {
        final String name, url;
        final RandomPolicy policy;
        volatile OnlineTests.Ws lobby, ws;
        volatile String key = "", token = "";
        volatile boolean stop, quiet, over, rejoined;
        volatile JsonObject open, welcome, waiting, ended;
        volatile String error;
        final AtomicInteger asked = new AtomicInteger();
        final List<JsonObject> got = java.util.Collections.synchronizedList(new ArrayList<>());

        Friend(String name, String url) { this.name = name; this.url = url; this.policy = new RandomPolicy(name.hashCode()); }

        JsonObject hello(String more) throws Exception {
            lobby = OnlineTests.Ws.open(url);
            lobby.send(OnlineTests.obj("{'type':'hello','room':'" + url.substring(url.length() - 6) + "','name':'" + name + "','v':1" + (key.isEmpty() ? "" : ",'key':'" + key + "'") + more + "}"));
            String t = lobby.next(20000);
            return t == null ? new JsonObject() : JsonParser.parseString(t).getAsJsonObject();
        }

        void sit() throws Exception {
            OnlineTests.Ws w = ws = OnlineTests.Ws.open(url);
            w.send("{\"type\":\"join\",\"token\":\"" + token + "\"}");
            Thread t = new Thread(() -> {
                while (!stop && ws == w) try {
                    String s = w.next(200);
                    if (s == null) { if (w.closeCode >= 0) return; continue; }
                    JsonObject m = JsonParser.parseString(s).getAsJsonObject();
                    String type = ScriptPolicy.str(m, "type");
                    if (!type.equals("update")) got.add(m);
                    switch (type) {
                        case "welcome" -> { welcome = m; rejoined = m.has("rejoined"); }
                        case "waitingFor" -> waiting = m;
                        case "gameOver" -> over = true;
                        case "ended" -> ended = m;
                        case "error" -> error = s;
                        default -> { }
                    }
                    if (!type.equals("decision")) continue;
                    asked.incrementAndGet();
                    open = m;
                    if (!quiet) answer(null);
                } catch (InterruptedException | RuntimeException e) { return; }
            }, "table-" + name);
            t.setDaemon(true);
            t.start();
        }

        /** Answers the open question, with these extra fields. */
        void answer(JsonObject extra) {
            JsonObject r = policy.onMessage(open);
            if (r == null) return;
            r.remove("concede");
            if (extra != null) for (var e : extra.entrySet()) r.add(e.getKey(), e.getValue());
            ws.send(r);
        }

        /** The settings the game told this friend about last. */
        JsonObject stops() {
            JsonObject last = new JsonObject();
            synchronized (got) { for (JsonObject m : got) if (m.has("smartStops")) last = m.getAsJsonObject("smartStops"); }
            return last;
        }
    }

    static boolean on(JsonObject o, String k) { return o.has(k) && o.get(k).getAsBoolean(); }

    /** Fix 1: a friend's "settings" went nowhere, and what came inside an answer reached the game as it was. */
    static void friendSettings() throws Exception {
        try (Party p = new Party(1, 0, false)) {
            Friend g = p.join("Gus", false);
            p.start();
            OnlineTests.waitFor(() -> g.stops().has("stopOnEveryOpponentSpell"), 90000, "Gus gets a question with his settings");
            check(!on(g.stops(), "stopOnEveryOpponentSpell"), "that stop is off at first");
            g.ws.send("{\"type\":\"settings\",\"smartStops\":{\"stopOnEveryOpponentSpell\":true}}");
            OnlineTests.waitFor(() -> on(g.stops(), "stopOnEveryOpponentSpell") || g.over, 60000, () -> "a friend's setting counts: " + g.stops());
            check(!g.over, "the game still runs");
            // many at once: none is lost, the newest counts
            for (int i = 0; i < 60; i++) g.ws.send("{\"type\":\"settings\",\"smartStops\":{\"stopBeforeMyTurn\":" + (i % 2 == 0) + ",\"stopWhenTargeted\":" + (i % 2 == 1) + "}}");
            g.ws.send("{\"type\":\"settings\",\"smartStops\":{\"stopWhenTargeted\":false}}");
            OnlineTests.waitFor(() -> !on(g.stops(), "stopBeforeMyTurn") && !on(g.stops(), "stopWhenTargeted") || g.over, 60000, () -> "61 settings at once, the last ones count: " + g.stops());
            // not a friend's: the host's Pause, Watch the AI; and things that would throw in the middle of the game
            g.quiet = true;
            int before = g.asked.get();
            g.answer(null);   // (the one that may be open)
            OnlineTests.waitFor(() -> g.asked.get() > before || g.over, 60000, "Gus is asked again");
            g.ws.send("{\"type\":\"settings\",\"smartStops\":{\"pause\":true,\"watch\":{\"paused\":true},\"myStops\":5,\"holdUp\":{\"a\":1},\"hold\":\"x\"}}");
            int now = g.asked.get();
            g.quiet = false;
            g.answer(OnlineTests.obj("{'type':null,'concede':[1,2],'autoPass':[{}],'gone':true,'smartStops':{'pause':true,'watch':{},'myStops':5,'theirStops':[[1]],'enabled':[1,2]}}"));
            OnlineTests.waitFor(() -> g.asked.get() > now + 3 || g.over, 60000, () -> "the game goes on after an answer with wrong parts: " + g.error);
            check(!p.hostSaw("\"paused\":true"), "a friend can't pause the host's game");
            check(p.app.status().get("running").getAsBoolean(), "the host's game is alive");
            check(g.ws.closeCode < 0, "Gus is still connected");
        }
    }

    /** Fix 2: the relay cut a friend off at the 121st quick message (over 40 a second), with the clicks that were on their way. */
    static void relayKeepsClicks() throws Exception {
        int port = OnlineTests.freePort(), n = 1000;
        Process relay = OnlineTests.startRelay(port);
        try {
            OnlineTests.Ws host = OnlineTests.Ws.open("ws://127.0.0.1:" + port + "/host");
            host.send("HCLK234:" + "k".repeat(24));
            check("KCLK234".equals(host.next(5000)), "the room is open");
            OnlineTests.Ws gus = OnlineTests.Ws.open("ws://127.0.0.1:" + port + "/g/CLK234");
            String id = host.next(5000).substring(1);
            long t0 = System.currentTimeMillis();
            Thread sends = new Thread(() -> { try { for (int i = 0; i < n; i++) gus.send("click" + i); } catch (RuntimeException e) { /* cut: seen below */ } }, "clicks");
            sends.start();
            for (int i = 0; i < n; i++) {
                String t = host.next(5000);
                check(("M" + id + ":click" + i).equals(t), "message " + i + " of " + n + " arrives, in order: " + t + " (closed: " + gus.closeCode + " " + gus.closeReason + ")");
            }
            check(gus.closeCode < 0, "the friend is still connected");
            System.out.println("  " + n + " messages at once: all there after " + (System.currentTimeMillis() - t0) + " ms");
        } finally {
            relay.destroy();
            relay.waitFor(5, TimeUnit.SECONDS);
        }
    }

    static void friendCutSeatWaits() throws Exception {
        try (Party p = new Party(1, 0, true)) {
            Friend g = p.join("Gus", true);
            p.start();
            OnlineTests.waitFor(() -> g.asked.get() >= 2, 90000, "Gus plays");
            int before = g.asked.get();
            g.quiet = true;
            OnlineTests.waitFor(() -> g.asked.get() > before || g.over, 60000, "a question is open for Gus");
            check(!p.hostSaw("\"disconnected\":true"), "Gus is there");
            OnlineHost.Session at = FriendLimitTests.session(p.on);
            FriendLimitTests.budget(at, -1e6);
            for (int i = 0; i < 40 && g.ws.closeCode < 0; i++) try { g.ws.send("{\"type\":\"junk\"}"); } catch (RuntimeException e) { break; }
            check(g.ws.waitClosed(10000), "the host cut the connection");
            OnlineTests.waitFor(() -> p.hostSaw("\"disconnected\":true"), 5000, "the host's table hears that Gus is away");
            g.quiet = false;
            g.sit();
            OnlineTests.waitFor(() -> g.rejoined, 20000, () -> "Gus is back in his seat: " + g.error);
        }
    }

    static void friendDeckTypos() throws Exception {
        try (Party p = new Party(2, 0, true)) {
            Friend a = new Friend("Ann", p.url(true)), b = new Friend("Ben", p.url(true));
            a.hello("");
            b.hello("");
            StringBuilder list = new StringBuilder();
            for (int i = 0; i < 20; i++) list.append("1 Qwzx Vrlk ").append((char) ('a' + i)).append("jk Ptho\n");
            JsonObject d = new JsonObject();
            d.addProperty("type", "deck");
            d.addProperty("text", list.toString());
            long t0 = System.currentTimeMillis();
            a.lobby.send(d);
            Thread.sleep(200);
            b.lobby.send("{\"type\":\"chat\",\"text\":\"still there?\"}");
            check(b.lobby.nextOfType("chat", 120000) != null, "Ben's chat goes through");
            long chat = System.currentTimeMillis() - t0;
            check(a.lobby.nextOfType("deckError", 120000) != null, "Ann hears what is wrong with her list");
            long deck = System.currentTimeMillis() - t0;
            System.out.println("  Ben's message took " + chat + " ms, Ann's list " + deck + " ms");
            check(chat < 2000 || chat < deck / 3, "Ben does not wait for Ann's list: " + chat + " of " + deck + " ms");
        }
    }

    /** Fix 3: 12 connections per address: two friends in one house, each with a browser loading files, were the most. */
    static void fourFriendsHome() throws Exception {
        List<java.net.Socket> files = new ArrayList<>();
        try (Party p = new Party(4, 0, false)) {
            for (int i = 0; i < 24; i++) files.add(new java.net.Socket("127.0.0.1", p.lan));   // four browsers, six files each on their way
            List<OnlineTests.Ws> all = new ArrayList<>();
            for (int i = 0; i < 16; i++) {   // lobby and table of each, and all four reload at once
                OnlineTests.Ws w = OnlineTests.Ws.tryOpen(p.url(false));
                check(w != null, "connection " + (i + 1) + " of 16 opens");
                all.add(w);
            }
            for (int i = 16; i < 60; i++) { OnlineTests.Ws w = OnlineTests.Ws.tryOpen(p.url(false)); if (w == null) break; all.add(w); }
            check(all.size() <= 32, "one address still can't take them all: " + all.size());
            check(OnlineTests.httpStatus("http://127.0.0.1:" + p.lan + "/app/table/table.js", "GET") == 200, "files are still served");
            for (OnlineTests.Ws w : all) w.abort();
        } finally {
            for (java.net.Socket s : files) try { s.close(); } catch (java.io.IOException e) { /* closed */ }
        }
    }

    static void fourFriendsOnline() throws Exception {
        try (Party p = new Party(4, 0, true)) {
            for (String n : List.of("Ann", "Ben", "Cid", "Dot")) p.join(n, true);
            p.start();
            for (Friend f : p.friends) OnlineTests.waitFor(() -> f.welcome != null && f.asked.get() >= 1, 120000, () -> f.name + " is at the table and asked: " + f.error);
            Friend d = p.friends.get(3);   // a reload: lobby and table again, before the old ones are gone
            OnlineTests.Ws oldLobby = d.lobby, oldTable = d.ws;
            check("lobby".equals(ScriptPolicy.str(d.hello(""), "type")), "Dot's page is back in the room");
            d.sit();
            OnlineTests.waitFor(() -> d.rejoined, 20000, () -> "Dot has her seat back: " + d.error);
            check(oldLobby.waitClosed(5000) && oldTable.waitClosed(5000), "the old page's connections are closed");
            for (Friend f : p.friends) check(f.ws.closeCode < 0 && f.lobby.closeCode < 0, f.name + " is connected");
        }
    }

    /** What the host's own page asks (no Java call: an older build answers "no such route"). */
    static JsonObject host(Party p, String route, String key, String value) throws Exception {
        JsonObject b = new JsonObject();
        b.addProperty(key, value);
        HttpCall c = (HttpCall) java.lang.reflect.Proxy.newProxyInstance(HttpCall.class.getClassLoader(), new Class<?>[] {HttpCall.class},
                (x, m, a) -> m.getName().equals("getRequestBody") ? new java.io.ByteArrayInputStream(b.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8)) : null);
        JsonObject o = p.on.api(c, "/api/online/" + route, "POST");
        return o == null ? new JsonObject() : o;
    }

    /** Fix 4. */
    static void friendComesBack() throws Exception {
        try (Party p = new Party(1, 0, false)) {
            Friend g = p.join("Gus", false);
            p.start();
            OnlineTests.waitFor(() -> g.asked.get() >= 2, 90000, "Gus plays");
            String oldKey = g.key, oldTicket = g.token;
            // the same browser: closed, opened again
            g.lobby.abort();
            g.ws.abort();
            check("lobby".equals(ScriptPolicy.str(g.hello(""), "type")), "the browser's key: back in the room");
            JsonObject s = g.lobby.nextOfType("start", 5000);
            check(s != null && s.get("token").getAsString().equals(g.token), "and told the seat again");
            g.sit();
            OnlineTests.waitFor(() -> g.rejoined && !g.over || g.over, 20000, "Gus is back");
            check(ScriptPolicy.str(g.welcome, "token").equals(g.token), "the table keeps the friend's own ticket");
            // another device: no key
            Friend phone = new Friend("Gus", p.url(false)), thief = new Friend("Gus", p.url(false));
            JsonObject no = phone.hello("");
            check("refused".equals(ScriptPolicy.str(no, "type")), "without the key nobody gets into a running game: " + no);
            String id = ScriptPolicy.str(OnlineTests.hostSeat(p.on, "Gus"), "id");
            JsonObject code = host(p, "back", "id", id);
            check(ScriptPolicy.str(code, "code").matches("[A-Z2-9]{6}"), "the host gets a code for that seat: " + code);
            JsonObject bad = thief.hello(",'back':'AAAAAA'");
            check("refused".equals(ScriptPolicy.str(bad, "type")) && on(bad, "back"), "a wrong code is refused: " + bad);
            JsonObject in = phone.hello(",'back':'" + ScriptPolicy.str(code, "code").toLowerCase() + "'");
            check("lobby".equals(ScriptPolicy.str(in, "type")) && ScriptPolicy.str(in, "name").equals("Gus"), "the code: Gus is in the room on his phone: " + in);
            phone.token = phone.lobby.nextOfType("start", 5000).get("token").getAsString();
            phone.sit();
            p.friends.add(phone);
            OnlineTests.waitFor(() -> phone.welcome != null, 20000, () -> "and has his seat: " + phone.error);
            check(phone.welcome.get("seat").getAsInt() == 2, "seat 2");
            OnlineTests.waitFor(() -> g.ws.closeCode == 4000 && g.lobby.closeCode == 4000, 5000, () -> "the old device is told: " + g.ws.closeCode + " " + g.lobby.closeCode);
            // the old device's key and ticket are worth nothing now; the code works once
            check(!phone.token.equals(oldTicket), "a new ticket");
            JsonObject again = thief.hello(",'key':'" + oldKey + "'"), twice = thief.hello(",'back':'" + ScriptPolicy.str(code, "code") + "'");
            check("refused".equals(ScriptPolicy.str(again, "type")) && "refused".equals(ScriptPolicy.str(twice, "type")), "the old key, the same code again: refused: " + again + twice);
            thief.token = oldTicket;
            thief.sit();
            OnlineTests.waitFor(() -> thief.error != null, 5000, "the old ticket joins nothing");
            check(phone.ws.closeCode < 0 && thief.welcome == null, "Gus keeps his seat");
            // guessing: ten wrong ones, then the right one is void too (the address waits as well: asked from the relay's side)
            String right = ScriptPolicy.str(host(p, "back", "id", id), "code");
            OnlineHost.Room r = room(p.on);
            for (int i = 0; i < 10; i++) guess(p.on, r, "QQQQQ" + (char) ('A' + i));
            check("refused".equals(guess(p.on, r, right)), "after ten wrong codes the right one is void");
            check("lobby".equals(guess(p.on, r, ScriptPolicy.str(host(p, "back", "id", id), "code"))), "a new one works");
        }
    }

    static OnlineHost.Room room(OnlineHost on) throws Exception {
        var f = OnlineHost.class.getDeclaredField("room");
        f.setAccessible(true);
        return (OnlineHost.Room) f.get(on);
    }

    /** A return code from a new connection "over the relay"; the type of the first answer. */
    static String guess(OnlineHost on, OnlineHost.Room r, String code) {
        String[] first = {null};
        OnlineHost.Session s = on.new Session(new OnlineHost.Conn() {
            @Override public void send(String t) { if (first[0] == null) first[0] = ScriptPolicy.str(JsonParser.parseString(t).getAsJsonObject(), "type"); }
            @Override public void close(int c, String why) { }
            @Override public String via() { return "online"; }
            @Override public String address() { return "relay"; }
        }, r);
        s.onText("{\"type\":\"hello\",\"room\":\"" + r.code + "\",\"name\":\"x\",\"v\":1,\"back\":\"" + code + "\"}");
        return first[0];
    }
}
