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
}
