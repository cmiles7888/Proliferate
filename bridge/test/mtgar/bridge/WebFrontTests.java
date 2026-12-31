// Proliferate, server version. Copyright (C) 2026 Smiles and contributors; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.WebSocket;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.TimeUnit;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import io.netty.handler.codec.http.DefaultHttpHeaders;

/**
 * The server version's door (WebFront, docs/UBUNTU-SERVER.md): who is not signed in gets the first page, a room with its code and nothing of
 * the app; the passcode opens the rest; other sites can do nothing; friends' sockets arrive with their own address.
 * Run: java bridge/Launcher.java test webFront
 */
final class WebFrontTests {
    private WebFrontTests() {}

    private static final HttpClient HTTP = HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).build();

    static void check(boolean ok, String what) { LiveTests.check(ok, what); }

    private static HttpResponse<String> ask(int port, String method, String path, String body, String... headers) throws Exception {
        HttpRequest.Builder b = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path))
                .method(method, body == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(body));
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        return HTTP.send(b.build(), HttpResponse.BodyHandlers.ofString());
    }

    /** The first message a socket gets after saying text, or "refused". */
    private static String socket(int port, String path, String say, String... headers) {
        CompletableFuture<String> first = new CompletableFuture<>();
        WebSocket.Builder b = HTTP.newWebSocketBuilder();
        for (int i = 0; i + 1 < headers.length; i += 2) b.header(headers[i], headers[i + 1]);
        try {
            WebSocket w = b.buildAsync(URI.create("ws://127.0.0.1:" + port + path), new WebSocket.Listener() {
                private final StringBuilder all = new StringBuilder();
                @Override public CompletionStage<?> onText(WebSocket ws, CharSequence t, boolean last) {
                    all.append(t);
                    if (last) first.complete(all.toString());
                    ws.request(1);
                    return null;
                }
            }).get(5, TimeUnit.SECONDS);
            if (say != null) w.sendText(say, true);
            String got = first.get(5, TimeUnit.SECONDS);
            w.abort();
            return got;
        } catch (Exception e) {
            return "refused";
        }
    }

    // ------------------------------------------------------------------ passkeys: a device made here

    private static final String SITE = "https://mtg.example.org";

    /** What a device answers: {id, clientData, authData, ...}, signed with its key. flags: 1 touched, 4 unlocked, 64 a new key. */
    private static JsonObject device(java.security.KeyPair pair, byte[] id, String type, String challenge, String origin, String rp, int flags, int count) throws Exception {
        java.io.ByteArrayOutputStream d = new java.io.ByteArrayOutputStream();
        d.write(Passkeys.sha256(rp.getBytes()));
        d.write(flags);
        d.write(java.nio.ByteBuffer.allocate(4).putInt(count).array());
        if ((flags & 64) != 0) { d.write(new byte[16]); d.write(id.length >> 8); d.write(id.length); d.write(id); d.write(new byte[] {1, 2, 3}); }
        byte[] client = ("{\"type\":\"" + type + "\",\"challenge\":\"" + challenge + "\",\"origin\":\"" + origin + "\",\"crossOrigin\":false}").getBytes();
        JsonObject o = new JsonObject();
        o.addProperty("id", Passkeys.b64(id));
        o.addProperty("clientData", Passkeys.b64(client));
        o.addProperty("authData", Passkeys.b64(d.toByteArray()));
        o.addProperty("publicKey", Passkeys.b64(pair.getPublic().getEncoded()));
        java.security.Signature s = java.security.Signature.getInstance(pair.getPublic().getAlgorithm().equals("EC") ? "SHA256withECDSA" : "SHA256withRSA");
        s.initSign(pair.getPrivate());
        s.update(d.toByteArray());
        s.update(Passkeys.sha256(client));
        o.addProperty("signature", Passkeys.b64(s.sign()));
        return o;
    }

    private static java.security.KeyPair pair(String kind, int size) throws Exception {
        java.security.KeyPairGenerator g = java.security.KeyPairGenerator.getInstance(kind);
        g.initialize(size);
        return g.generateKeyPair();
    }

    private static String challenge(int port, String purpose, String cookie) throws Exception {
        return JsonParser.parseString(ask(port, "GET", "/passkeys/challenge?for=" + purpose, null, "Cookie", cookie).body()).getAsJsonObject().get("challenge").getAsString();
    }

    private static HttpResponse<String> send(int port, String path, JsonObject body, String cookie, String ip) throws Exception {
        return ask(port, "POST", path, body.toString(), "Cookie", cookie, "X-Forwarded-For", ip);
    }

    private static boolean ok(HttpResponse<String> r) { return r.statusCode() == 200 && r.body().contains("\"ok\":true"); }

    private static void passkeys(int p, String cookie, Path data) throws Exception {
        check("mtg.example.org".equals(Passkeys.hostOf(SITE)) && "localhost".equals(Passkeys.hostOf("http://localhost:7790")), "a passkey's address is its host name");
        for (String none : new String[] {null, "", "null", "http://mtg.example.org", "https://10.0.0.5", "https://[::1]:7790"}) check(Passkeys.hostOf(none) == null, "no passkeys at " + none);
        java.security.KeyPair pair = pair("EC", 256);
        byte[] id = {9, 8, 7, 6, 5, 4, 3, 2, 1, 0, 1, 2, 3, 4, 5, 6};
        String none = "x=1", rp = "mtg.example.org", ip = "203.0.113.70";
        // --- strangers
        check(ask(p, "GET", "/passkeys", null).statusCode() == 401 && ask(p, "GET", "/passkeys/challenge?for=add", null).statusCode() == 401, "a stranger sees no passkeys and can't add one");
        for (String path : new String[] {"/passkeys/add", "/passkeys/remove", "/passkeys/passcode-off", "/passkeys/passcode-on"}) check(ask(p, "POST", path, "{}").statusCode() == 401, "nor change them: " + path);
        check(ask(p, "POST", "/passkeys/login", "x".repeat(5000)).statusCode() == 413, "no big uploads from strangers here either");
        // --- adding one: only at a page of this address, unlocked by its owner, with a challenge for this
        String add = challenge(p, "add", cookie);
        JsonObject good = device(pair, id, "webauthn.create", add, SITE, rp, 1 | 4 | 64, 0);
        check(!ok(ask(p, "POST", "/passkeys/add", good.toString(), "Cookie", cookie)), "not without a page's address");
        Passkeys keys = new Passkeys(Files.createTempDirectory("proliferate-passkeys-test"), WebFront.secret(data));
        for (JsonObject bad : new JsonObject[] {
                device(pair, id, "webauthn.create", keys.challenge("login"), SITE, rp, 69, 0), device(pair, id, "webauthn.create", keys.challenge("add", 1), SITE, rp, 69, 0),
                device(pair, id, "webauthn.create", "bm9uc2Vuc2U", SITE, rp, 69, 0), device(pair, id, "webauthn.get", keys.challenge("add"), SITE, rp, 69, 0),
                device(pair, id, "webauthn.create", keys.challenge("add"), "https://evil.example", rp, 69, 0), device(pair, id, "webauthn.create", keys.challenge("add"), SITE, "evil.example", 69, 0),
                device(pair, id, "webauthn.create", keys.challenge("add"), SITE, rp, 65, 0), device(pair, id, "webauthn.create", keys.challenge("add"), SITE, rp, 5, 0),
                device(pair("EC", 384), id, "webauthn.create", keys.challenge("add"), SITE, rp, 69, 0), new JsonObject()}) check(refused(() -> keys.add(bad, SITE)), "not added: " + bad);
        check(keys.list().size() == 0, "none of those was kept");
        // (the HTTP client may not say another Host, so this one is kept for localhost)
        String here = "http://localhost:" + p;
        JsonObject mine = device(pair, id, "webauthn.create", add, here, "localhost", 69, 0);
        mine.addProperty("name", " My <b>phone ");
        check(ok(local(p, "/passkeys/add", mine, cookie, ip)), "a signed-in page adds one");
        check(!ok(local(p, "/passkeys/add", mine, cookie, ip)), "once");
        check(Files.readString(data.resolve("web-passkeys.json")).contains("My bphone"), "with its name");
        if (!Platform.WINDOWS) check(Files.getPosixFilePermissions(data.resolve("web-passkeys.json")).size() == 2, "only the owner can read the file");
        String seen = ask(p, "GET", "/passkeys", null, "Cookie", cookie).body();
        check(seen.contains(Passkeys.b64(id)) && !seen.contains("\"key\""), "Settings lists it");
        check(ask(p, "GET", "/server.json", null).body().contains("\"passkeys\":false")
                && HTTP.send(HttpRequest.newBuilder(URI.create(here + "/server.json")).build(), HttpResponse.BodyHandlers.ofString()).body().contains("\"passkeys\":true"), "the first page offers it only where it works");
        // --- signing in
        JsonObject in = device(pair, id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 1);
        in.addProperty("next", "//evil.example");
        HttpResponse<String> r = local(p, "/passkeys/login", in, none, ip);
        String mark = r.headers().firstValue("Set-Cookie").orElse("").replaceAll(";.*", "");
        check(ok(r) && mark.startsWith("pl_session=") && r.body().contains("\"next\":\"/app/\""), "the passkey signs in, and never leads to another site: " + r.body());
        check(ask(p, "GET", "/api/status", null, "Cookie", mark).statusCode() == 200, "that cookie opens the app");
        check(ask(p, "GET", "/api/status", null, "Cookie", mark.replaceFirst("\\.[^.]+\\.", ".")).statusCode() == 401, "the passkey's name can't be cut out of it");
        check(!ok(local(p, "/passkeys/login", in, none, ip)), "the same answer doesn't work twice");
        for (JsonObject bad : new JsonObject[] {
                device(pair("EC", 256), id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 2), device(pair, id, "webauthn.get", challenge(p, "add", cookie), here, "localhost", 5, 2),
                device(pair, id, "webauthn.get", challenge(p, "login", none), "https://evil.example", "localhost", 5, 2), device(pair, id, "webauthn.get", challenge(p, "login", none), here, "evil.example", 5, 2),
                device(pair, id, "webauthn.get", challenge(p, "login", none), here, "localhost", 1, 2), device(pair, id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 1),
                device(pair, new byte[] {1}, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 2)}) {
            r = local(p, "/passkeys/login", bad, none, ip);
            check(!ok(r) && r.headers().firstValue("Set-Cookie").isEmpty(), "no sign-in: " + bad);
        }
        for (int i = 0; i < 10; i++) local(p, "/passkeys/login", new JsonObject(), none, ip);
        check(local(p, "/passkeys/login", device(pair, id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 3), none, ip).body().contains("ten minutes"), "after ten wrong ones that address waits");
        // --- kept over a restart, both kinds of key
        java.security.KeyPair rsa = pair("RSA", 2048);
        keys.add(device(rsa, id, "webauthn.create", keys.challenge("add"), SITE, rp, 69, 0), SITE);
        check(keys.anyAt("MTG.example.org:443") && !keys.anyAt("other.example.org"), "known at its own address");
        check(refused(() -> keys.login(device(pair, id, "webauthn.get", keys.challenge("login"), SITE, rp, 5, 0))), "another device's key is refused");
        check(keys.knows(keys.login(device(rsa, id, "webauthn.get", keys.challenge("login"), SITE, rp, 5, 0))), "an RSA key signs in");
        check(new Passkeys(data, WebFront.secret(data)).list().size() == 1, "a restart keeps them");
        // --- passkeys only: turned off with a passkey's answer, never without one
        JsonObject gone = new JsonObject();
        gone.addProperty("id", Passkeys.b64(id));
        String ip2 = "203.0.113.71", code = "passcode=" + WebFront.passcode(null, data);
        check(!ok(send(p, "/passkeys/passcode-off", new JsonObject(), cookie, ip2)) && !ok(local(p, "/passkeys/passcode-off", device(pair("EC", 256), id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 7), cookie, ip2))
                && ask(p, "GET", "/api/status", null, "Cookie", cookie).statusCode() == 200, "the passcode can't be turned off without a passkey that works");
        JsonObject yes = device(pair, id, "webauthn.get", challenge(p, "login", none), here, "localhost", 5, 7);
        check(local(p, "/passkeys/passcode-off", yes, none, ip2).statusCode() == 401, "nor by a stranger");
        r = local(p, "/passkeys/passcode-off", yes, cookie, ip2);
        String only = r.headers().firstValue("Set-Cookie").orElse("").replaceAll(";.*", "");
        check(ok(r) && ask(p, "GET", "/api/status", null, "Cookie", only).statusCode() == 200, "with one it can, and this browser stays signed in: " + r.body());
        check(ask(p, "GET", "/api/status", null, "Cookie", cookie).statusCode() == 401 && ask(p, "GET", "/api/status", null, "Cookie", mark).statusCode() == 200, "browsers that used the passcode are signed out, the passkey's are not");
        HttpResponse<String> shut = ask(p, "POST", "/login", code, "X-Forwarded-For", ip2);
        check(shut.headers().firstValue("Set-Cookie").isEmpty() && shut.headers().firstValue("Location").orElse("").equals(ask(p, "POST", "/login", "passcode=nope", "X-Forwarded-For", ip2).headers().firstValue("Location").orElse("?")), "the passcode opens nothing, and right or wrong looks the same");
        check(ask(p, "GET", "/server.json", null).body().contains("\"passcodeOff\":true") && new Passkeys(data, WebFront.secret(data)).passcodeOff(), "the first page knows, also after a restart");
        check(!ok(send(p, "/passkeys/remove", gone, only, ip2)) && ask(p, "GET", "/api/status", null, "Cookie", only).statusCode() == 200, "the last passkey stays while the passcode is off");
        check(ask(p, "POST", "/passkeys/passcode-on", "{}").statusCode() == 401, "a stranger can't turn it on");
        check(ok(send(p, "/passkeys/passcode-on", new JsonObject(), only, ip2)) && ask(p, "POST", "/login", code, "X-Forwarded-For", ip2).headers().firstValue("Set-Cookie").isPresent(), "turned on, the passcode works again");
        // --- removing it
        check(ok(send(p, "/passkeys/remove", gone, cookie, ip)), "it can be removed");
        check(ask(p, "GET", "/api/status", null, "Cookie", mark).statusCode() == 401, "which signs its browsers out");
        check(ask(p, "GET", "/api/status", null, "Cookie", cookie).statusCode() == 200, "and nobody else");
    }

    private interface Try { void run() throws Exception; }

    private static boolean refused(Try t) throws Exception {
        try { t.run(); return false; } catch (Passkeys.Refused e) { return true; }
    }

    /** From a page at http://localhost: the same door by its name. */
    private static HttpResponse<String> local(int port, String path, JsonObject body, String cookie, String ip) throws Exception {
        String here = "http://localhost:" + port;
        return HTTP.send(HttpRequest.newBuilder(URI.create(here + path)).header("Cookie", cookie).header("Origin", here).header("X-Forwarded-For", ip)
                .POST(HttpRequest.BodyPublishers.ofString(body.toString())).build(), HttpResponse.BodyHandlers.ofString());
    }

    static void webFront() throws Exception {
        check(WebFront.next("/app/#/online?tab=host").equals("/app/#/online?tab=host"), "after signing in: back to the screen");
        for (String bad : new String[] {null, "", "//evil.example", "/\\evil.example", "https://evil.example", "/a\r\nSet-Cookie: x=1", "/a b"}) check(WebFront.next(bad).equals("/app/"), "never to another site: " + bad);
        check(!WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "https://evil.example")), "another site's page is refused");
        check(!WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "null")), "a page without an address is refused");
        check(WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "https://mtg.example.org")), "our own page behind an https proxy");
        check(WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "10.0.0.5:7790").set("Origin", "http://10.0.0.5:7790")), "our own page at a plain address");

        Path tmp = Files.createTempDirectory("proliferate-webfront-test");
        String code = WebFront.passcode(null, tmp);
        check(code.equals("1234") && WebFront.passcode(null, tmp).equals(code), "the passcode starts as 1234");
        Path own = Files.createTempDirectory("proliferate-passcode-test"), kept = own.resolve("web-passcode.txt");
        Files.writeString(kept, "wxyz\n");
        check(WebFront.passcode(null, own).equals("wxyz"), "one of four characters in the file is kept");
        Files.writeString(kept, "abc\n");
        boolean said = false;
        try { WebFront.passcode(null, own); } catch (java.io.IOException e) { said = true; }
        check(said && Files.readString(kept).equals("abc\n"), "a shorter one is refused and stays in the file");
        check(WebFront.passcode("none", tmp).isEmpty() && WebFront.passcode("my own one", tmp).equals("my own one"), "none, or one of my own");
        if (!Platform.WINDOWS) check(Files.getPosixFilePermissions(tmp.resolve("web-passcode.txt")).size() == 2, "only the owner can read the passcode file");

        int wsPort = OnlineTests.freePort(), friends = OnlineTests.freePort();
        TesterServer t = new TesterServer(tmp.resolve("decks").toFile(), tmp.resolve("results").toFile(), LiveTests.bridge.resolve("web/tester.html").toFile());
        AppServer app = new AppServer(tmp.resolve("decks").toFile(), LiveTests.bridge.resolve("web"), wsPort);
        t.enableApp(wsPort);
        app.prefs = null;
        app.configureOnline(friends, "127.0.0.1", "");
        WebFront w = new WebFront(t, LiveTests.bridge.resolve("web/app"), wsPort, friends, code, WebFront.secret(tmp), new Passkeys(tmp, WebFront.secret(tmp)), true,
                () -> app.online().hosting(), (ip, c) -> app.online().knowsRoom(ip, c));
        w.start("127.0.0.1", 0);
        int p = w.port();
        String self = "http://127.0.0.1:" + p;
        try {
            // --- not signed in
            check(ask(p, "GET", "/", null).body().contains("Setup passcode"), "the first page asks for the passcode");
            for (String path : new String[] {"/api/decks", "/api/prefs", "/api/status", "/api/online/lobby", "/api//decks"}) check(ask(p, "GET", path, null).statusCode() == 401, "closed without the passcode: " + path);
            for (String path : new String[] {"/tester", "/results/x", "/app/views/online.js", "/app/table/standalone.html", "/app/common/../views/online.js", "/app/common/%2e%2e/views/online.js"}) check(ask(p, "GET", path, null).statusCode() == 404, "nothing there without the passcode: " + path);
            check(ask(p, "POST", "/api/deck/delete", "{}").statusCode() == 401, "nothing can be changed without the passcode");
            check(ask(p, "GET", "/app/", null).statusCode() == 303, "the app itself leads to the first page");
            check(ask(p, "GET", "/app/common/lobby.js", null).statusCode() == 200, "the files of the join page are open");
            check(ask(p, "GET", "/r/ABCDEF", null).statusCode() == 404, "no room, no page");
            check(socket(p, "/ws", null).equals("refused"), "the host's socket is closed");
            // --- signing in
            HttpResponse<String> wrong = ask(p, "POST", "/login", "passcode=nope&next=%2Fapp%2F");
            check(wrong.headers().firstValue("Set-Cookie").isEmpty() && wrong.headers().firstValue("Location").orElse("").contains("wrong=1"), "a wrong passcode gets no cookie");
            check(ask(p, "POST", "/login", "passcode=" + code, "Origin", "https://evil.example").statusCode() == 403, "no sign-in from another site");
            check(ask(p, "POST", "/login", "x".repeat(5000)).statusCode() == 413, "no big uploads from strangers");
            check(ask(p, "GET", "/app/common/lobby.js", "x".repeat(5000)).statusCode() == 413, "nor with a request that only reads");
            HttpResponse<String> in = ask(p, "POST", "/login", "passcode=" + code + "&next=%2Fapp%2F%23%2Fonline");
            String set = in.headers().firstValue("Set-Cookie").orElse(""), cookie = set.replaceAll(";.*", "");
            check(set.contains("HttpOnly") && set.contains("SameSite=Lax") && in.headers().firstValue("Location").orElse("").equals("/app/#/online"), "the right one does, and goes on");
            check(ask(p, "POST", "/login", "passcode=" + code, "X-Forwarded-Proto", "https").headers().firstValue("Set-Cookie").orElse("").contains("; Secure"), "behind https the cookie stays there");
            // --- signed in
            JsonObject st = JsonParser.parseString(ask(p, "GET", "/api/status", null, "Cookie", cookie).body()).getAsJsonObject();
            check(st.has("server") && st.get("server").getAsBoolean(), "the pages know that this is the server version");
            check(ask(p, "GET", "/app/", null, "Cookie", cookie).body().contains("class=\"server\""), "the app opens");
            check(ask(p, "GET", "/api/status", null, "Cookie", cookie.replaceFirst("=\\d", "=9")).statusCode() == 401, "a changed cookie is worth nothing");
            check(ask(p, "GET", "/api/status", null, "Cookie", "pl_session=" + w.session(System.currentTimeMillis() - 1)).statusCode() == 401, "nor is an old one");
            check(ask(p, "POST", "/api/deck/delete", "{}", "Cookie", cookie, "Origin", "https://evil.example").statusCode() == 403, "another site can't use the cookie");
            check(ask(p, "POST", "/api/run/cancel", "{}", "Cookie", cookie, "Origin", self).statusCode() == 200, "our own page can");
            check(ask(p, "POST", "/api/app/quit", "{}", "Cookie", cookie, "Origin", self).body().contains("\"ok\":false"), "nobody ends the server from a page");
            passkeys(p, cookie, tmp);
            // --- a room: friends come in through the same port
            JsonObject host = JsonParser.parseString("{\"name\":\"Hanna\",\"format\":\"constructed\",\"deck\":{\"text\":\"60 Forest\",\"name\":\"F\"},\"seats\":[{\"kind\":\"friend\"}],\"lan\":false}").getAsJsonObject();
            LiveGame.initForge();
            JsonObject room = app.online().host(host);
            check(room.has("served") && room.get("served").getAsBoolean() && room.has("code"), "a room opens: " + room);
            String c = room.get("code").getAsString();
            check(ask(p, "GET", "/r/" + c, null).body().contains("Join the game"), "the link opens the join page");
            check(ask(p, "GET", "/r/ZZZZZZ", null).statusCode() == 404, "another code doesn't");
            String hello = "{\"type\":\"hello\",\"room\":\"" + c + "\",\"name\":\"Gus\",\"protocol\":" + OnlineHost.PROTOCOL + "}";
            check(socket(p, "/r/" + c, hello, "Origin", self, "X-Forwarded-For", "203.0.113.9").contains("\"type\""), "a friend's socket gets an answer without a passcode");
            check(socket(p, "/r/" + c, hello, "Origin", "https://evil.example").equals("refused"), "not from another site's page");
            check(ask(friends, "GET", "/r/" + c, null).statusCode() == 200 && app.online().hostView().toString().contains("Gus"), "the friend is at the table");
            for (int i = 0; i < 12; i++) ask(p, "GET", "/r/ZZZZZZ", null, "X-Forwarded-For", "203.0.113.60");
            check(ask(p, "GET", "/r/" + c, null, "X-Forwarded-For", "203.0.113.60").statusCode() == 404, "after ten wrong room codes that address can't go on guessing");
            check(ask(p, "GET", "/r/" + c, null, "X-Forwarded-For", "203.0.113.61").statusCode() == 200, "and everybody else still gets in");
            for (int i = 0; i < 12; i++) ask(p, "POST", "/login", "passcode=nope", "X-Forwarded-For", "203.0.113.50");
            check(ask(p, "POST", "/login", "passcode=" + code, "X-Forwarded-For", "203.0.113.50").headers().firstValue("Set-Cookie").isEmpty(), "after ten wrong ones that address waits");
            check(ask(p, "POST", "/login", "passcode=" + code, "X-Forwarded-For", "203.0.113.51").headers().firstValue("Set-Cookie").isPresent(), "and nobody else does");
        } finally {
            app.online().stopHosting("test over");
            w.stop();
        }
        check(!WebFront.on, "closed again");
    }
}
