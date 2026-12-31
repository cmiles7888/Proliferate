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

    static void webFront() throws Exception {
        check(WebFront.next("/app/#/online?tab=host").equals("/app/#/online?tab=host"), "after signing in: back to the screen");
        for (String bad : new String[] {null, "", "//evil.example", "/\\evil.example", "https://evil.example", "/a\r\nSet-Cookie: x=1", "/a b"}) check(WebFront.next(bad).equals("/app/"), "never to another site: " + bad);
        check(!WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "https://evil.example")), "another site's page is refused");
        check(!WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "null")), "a page without an address is refused");
        check(WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "mtg.example.org").set("Origin", "https://mtg.example.org")), "our own page behind an https proxy");
        check(WebFront.sameOrigin(new DefaultHttpHeaders().set("Host", "10.0.0.5:7790").set("Origin", "http://10.0.0.5:7790")), "our own page at a plain address");

        Path tmp = Files.createTempDirectory("proliferate-webfront-test");
        String code = WebFront.passcode(null, tmp);
        check(code.length() >= 12 && WebFront.passcode(null, tmp).equals(code), "a passcode is made up once and kept");
        check(WebFront.passcode("none", tmp).isEmpty() && WebFront.passcode("my own one", tmp).equals("my own one"), "none, or one of my own");
        if (!Platform.WINDOWS) check(Files.getPosixFilePermissions(tmp.resolve("web-passcode.txt")).size() == 2, "only the owner can read the passcode file");

        int wsPort = OnlineTests.freePort(), friends = OnlineTests.freePort();
        TesterServer t = new TesterServer(tmp.resolve("decks").toFile(), tmp.resolve("results").toFile(), LiveTests.bridge.resolve("web/tester.html").toFile());
        AppServer app = new AppServer(tmp.resolve("decks").toFile(), LiveTests.bridge.resolve("web"), wsPort);
        t.enableApp(wsPort);
        app.prefs = null;
        app.configureOnline(friends, "127.0.0.1", "");
        WebFront w = new WebFront(t, LiveTests.bridge.resolve("web/app"), wsPort, friends, code, WebFront.secret(tmp), true,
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
