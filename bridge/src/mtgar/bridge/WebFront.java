// Proliferate, server version (changed 2026-12-31). Copyright (C) 2026 Smiles and contributors; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.google.gson.JsonObject;

import io.netty.bootstrap.Bootstrap;
import io.netty.bootstrap.ServerBootstrap;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.channel.Channel;
import io.netty.channel.ChannelFuture;
import io.netty.channel.ChannelFutureListener;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelInboundHandlerAdapter;
import io.netty.channel.ChannelInitializer;
import io.netty.channel.ChannelOption;
import io.netty.channel.EventLoopGroup;
import io.netty.channel.SimpleChannelInboundHandler;
import io.netty.channel.nio.NioEventLoopGroup;
import io.netty.channel.socket.SocketChannel;
import io.netty.channel.socket.nio.NioServerSocketChannel;
import io.netty.channel.socket.nio.NioSocketChannel;
import io.netty.handler.codec.http.DefaultFullHttpResponse;
import io.netty.handler.codec.http.DefaultHttpHeaders;
import io.netty.handler.codec.http.FullHttpRequest;
import io.netty.handler.codec.http.FullHttpResponse;
import io.netty.handler.codec.http.HttpContentCompressor;
import io.netty.handler.codec.http.HttpHeaders;
import io.netty.handler.codec.http.HttpObjectAggregator;
import io.netty.handler.codec.http.HttpRequest;
import io.netty.handler.codec.http.HttpResponse;
import io.netty.handler.codec.http.HttpResponseStatus;
import io.netty.handler.codec.http.HttpServerCodec;
import io.netty.handler.codec.http.HttpServerKeepAliveHandler;
import io.netty.handler.codec.http.HttpUtil;
import io.netty.handler.codec.http.HttpVersion;
import io.netty.handler.timeout.IdleStateHandler;
import io.netty.util.ReferenceCountUtil;

/**
 * The server version's one door to the network (docs/UBUNTU-SERVER.md): java bridge/Launcher.java server.
 *
 * The app itself stays as it is: its page server (7778), its game socket (7779) and its friends' port (7780) listen on
 * 127.0.0.1 only and believe only this computer. This class listens on the network, on ONE port (so one line in a
 * reverse proxy is enough), decides who may do what, and passes the rest on:
 *
 *   signed in (passcode or passkey, a cookie) the whole app: setting up tables, decks, playing. The game's socket is /ws.
 *   not signed in                            the first page (/), joining with a room code (/r/CODE and its socket), and the
 *                                            static files those pages need. Nothing under /api/.
 *
 * A request that changes something, and every socket, must come from a page of this same address (Origin = Host).
 * What only makes sense at the computer itself (quit, open a folder, forward a router port) is refused for everybody.
 */
final class WebFront {
    private static final int MAX_BODY = (int) TesterServer.MAX_REQUEST_BODY, MAX_CONNS = 1024;
    private static final long SESSION_MS = 30L * 24 * 3600 * 1000;
    private static final String COOKIE = "pl_session";
    /** Carries the visitor's real address to the friends' port, which only ever sees this class (OnlineHost.clientOf). */
    static final String CLIENT = "X-Proliferate-Client";

    /** True in the server version: friends come in through this class. */
    static volatile boolean on;

    private final TesterServer server;
    private final Path appDir;
    private final int wsPort, friendsPort;
    private final String passcode;   // "" = everybody may set up tables
    private final byte[] secret;
    private final Passkeys passkeys;
    private final boolean trustProxy;
    private final java.util.function.BooleanSupplier tableOpen;
    private final java.util.function.BiPredicate<String, String> knowsRoom;   // (address, code)
    private final ThreadPoolExecutor workers = TesterServer.pool("web-front", 48);
    private final java.util.concurrent.atomic.AtomicInteger conns = new java.util.concurrent.atomic.AtomicInteger();
    private final Map<String, long[]> misses = new ConcurrentHashMap<>();   // address -> {wrong tries, when the count started}
    private EventLoopGroup boss, loop;
    private Channel channel;

    WebFront(TesterServer server, Path appDir, int wsPort, int friendsPort, String passcode, byte[] secret, Passkeys passkeys, boolean trustProxy,
             java.util.function.BooleanSupplier tableOpen, java.util.function.BiPredicate<String, String> knowsRoom) {
        this.server = server;
        this.appDir = appDir;
        this.wsPort = wsPort;
        this.friendsPort = friendsPort;
        this.passcode = passcode;
        this.secret = secret;
        this.passkeys = passkeys;
        this.trustProxy = trustProxy;
        this.tableOpen = tableOpen;
        this.knowsRoom = knowsRoom;
    }

    /** Opens the door. */
    void start(String host, int port) throws IOException {
        boss = new NioEventLoopGroup(1, daemon("web-accept"));
        loop = new NioEventLoopGroup(4, daemon("web-io"));
        try {
            channel = new ServerBootstrap().group(boss, loop).channel(NioServerSocketChannel.class)
                    .option(ChannelOption.SO_BACKLOG, 512)
                    .option(ChannelOption.SO_REUSEADDR, AppServer.REUSE_ADDRESS)
                    .childOption(ChannelOption.TCP_NODELAY, true)
                    .childHandler(new ChannelInitializer<SocketChannel>() {
                        @Override
                        protected void initChannel(SocketChannel ch) {
                            if (conns.incrementAndGet() > MAX_CONNS) ch.close();
                            ch.closeFuture().addListener(f -> conns.decrementAndGet());
                            ch.pipeline().addLast("idle", new IdleStateHandler(75, 0, 0));
                            ch.pipeline().addLast("codec", new HttpServerCodec(8192, 16384, 8192));
                            ch.pipeline().addLast("gate", new Gate());
                            ch.pipeline().addLast("alive", new HttpServerKeepAliveHandler());
                            ch.pipeline().addLast("gzip", new TextCompressor());
                            ch.pipeline().addLast("whole", new HttpObjectAggregator(MAX_BODY));
                            ch.pipeline().addLast("pages", new Pages());
                        }
                    }).bind(host, port).sync().channel();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            stop();
            throw new IOException("interrupted while opening the web port");
        } catch (Exception e) {
            stop();
            throw new IOException("could not open the web port " + port + ": " + e.getMessage(), e);
        }
        on = true;
    }

    int port() { return ((InetSocketAddress) channel.localAddress()).getPort(); }

    void stop() {
        on = false;
        if (channel != null) channel.close();
        if (boss != null) boss.shutdownGracefully();
        if (loop != null) loop.shutdownGracefully();
        workers.shutdownNow();
    }

    private static java.util.concurrent.ThreadFactory daemon(String name) {
        return r -> { Thread t = new Thread(r, name); t.setDaemon(true); return t; };
    }

    // ------------------------------------------------------------------ the passcode and who is signed in

    static final String DEFAULT_PASSCODE = "1234";

    /**
     * The passcode: what was asked for ("none" = no passcode), else the one in the data folder, which starts as DEFAULT_PASSCODE.
     * One that is too short is said, never replaced: somebody chose it.
     */
    static String passcode(String asked, Path dataDir) throws IOException {
        if (asked != null && !asked.isBlank()) {
            if (asked.trim().equalsIgnoreCase("none")) return "";
            if (asked.trim().length() < 4) throw new IOException("the passcode needs at least 4 characters (or \"none\")");
            return asked.trim();
        }
        Path f = dataDir.resolve("web-passcode.txt");
        if (!Files.isRegularFile(f)) writePrivate(f, (DEFAULT_PASSCODE + "\n").getBytes(StandardCharsets.UTF_8));
        String s = Files.readString(f).trim();
        if (s.length() < 4) throw new IOException("the passcode in " + f + " needs at least 4 characters");
        return s;
    }

    /** The key the sign-in cookies are made with: kept, so that a restart signs nobody out. */
    static byte[] secret(Path dataDir) throws IOException {
        Path f = dataDir.resolve("web-secret");
        if (Files.isRegularFile(f)) {
            byte[] b = Files.readAllBytes(f);
            if (b.length == 32) return b;
        }
        byte[] b = new byte[32];
        new SecureRandom().nextBytes(b);
        writePrivate(f, b);
        return b;
    }

    /** A file only this user can read, from its first byte on. */
    static void writePrivate(Path f, byte[] data) throws IOException {
        Files.createDirectories(f.toAbsolutePath().getParent());
        Files.deleteIfExists(f);
        try {
            Files.createFile(f, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        } catch (UnsupportedOperationException windows) {
            Files.createFile(f);
        }
        Files.write(f, data, StandardOpenOption.WRITE);
    }

    private static boolean same(String a, String b) {
        return MessageDigest.isEqual(a.getBytes(StandardCharsets.UTF_8), b.getBytes(StandardCharsets.UTF_8));
    }

    /** "until.signature"; the passcode is part of what is signed, so a new passcode signs everybody out. */
    String session(long until) { return session(until, ""); }

    /** Signed in with a passkey: "until.passkey.signature" (Passkeys.mark), good for as long as that passkey is known. */
    private String session(long until, String mark) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret, "HmacSHA256"));
            String head = mark.isEmpty() ? "" + until : until + "." + mark;
            return head + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(m.doFinal((head + "\n" + passcode).getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    boolean signedIn(String cookies) {
        if (passcode.isEmpty()) return true;
        if (cookies == null) return false;
        for (String part : cookies.split(";")) {
            String p = part.trim();
            if (!p.startsWith(COOKIE + "=")) continue;
            String v = p.substring(COOKIE.length() + 1);
            try {
                long until = Long.parseLong(v.substring(0, Math.max(0, v.indexOf('.'))));
                String mark = v.indexOf('.') == v.lastIndexOf('.') ? "" : v.substring(v.indexOf('.') + 1, v.lastIndexOf('.'));
                if (until > System.currentTimeMillis() && same(session(until, mark), v) && (mark.isEmpty() ? !passkeys.passcodeOff() : passkeys.knows(mark))) return true;
            } catch (NumberFormatException e) { /* not ours */ }
        }
        return false;
    }

    /** Ten wrong passcodes from one address: it waits ten minutes. */
    private boolean mayTry(String ip) {
        long now = System.currentTimeMillis();
        misses.values().removeIf(m -> now - m[1] > 600_000);
        long[] m = misses.get(ip);
        return m == null || m[0] < 10;
    }

    private void missed(String ip) {
        misses.compute(ip, (k, m) -> m == null ? new long[] {1, System.currentTimeMillis()} : new long[] {m[0] + 1, m[1]});
    }

    // ------------------------------------------------------------------ rules

    /** Only a page of this address may change something or open a socket. No Origin = not a web page (curl, a script): fine. */
    static boolean sameOrigin(HttpHeaders h) {
        String origin = h.get("Origin"), host = h.get("Host");
        if (origin == null) return true;
        try {
            URI u = URI.create(origin.trim());
            return host != null && u.getRawAuthority() != null && plainPort(u.getScheme(), u.getRawAuthority()).equalsIgnoreCase(plainPort(u.getScheme(), host.trim()));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String plainPort(String scheme, String authority) {
        return authority.replaceFirst("https".equals(scheme) ? ":443$" : ":80$", "");
    }

    /** What belongs to the computer the app runs on, not to a page somewhere else. */
    static boolean refused(String path) {
        return path.equals("/api/app/quit") || path.equals("/api/app/window-gone") || path.equals("/api/app/out") || path.equals("/api/app/open-url")
                || path.equals("/api/app/open-store") || path.equals("/api/deck/open-folder") || path.equals("/api/online/internet")
                || path.startsWith("/api/update/") || path.startsWith("/api/phone/");
    }

    /** A path in this site to go on to after signing in; anything else = the app's first page. */
    static String next(String s) {
        return s != null && s.length() < 300 && s.matches("/(?![/\\\\])[\\x21-\\x7e&&[^\\\\\"<>]]*") ? s : "/app/";
    }

    private String clientIp(Channel ch, HttpHeaders h) {
        String ip = ch.remoteAddress() instanceof InetSocketAddress a && a.getAddress() != null ? a.getAddress().getHostAddress() : "?";
        if (!trustProxy) return ip;
        String f = h.get("X-Forwarded-For");
        if (f == null) return ip;
        String last = f.substring(f.lastIndexOf(',') + 1).trim();   // (the one our own proxy added; the others anybody can make up)
        return last.matches("[0-9a-fA-F:.]{2,45}") ? last : ip;
    }

    private static String pathOf(String uri) {
        int q = uri.indexOf('?');
        return q < 0 ? uri : uri.substring(0, q);
    }

    private static String roomOf(String path) {
        return path.matches("/r/[A-Za-z0-9]{4,12}/?") ? path.replaceAll("^/r/|/$", "") : null;
    }

    // ------------------------------------------------------------------ before a request's body is read

    /** Refuses what nobody may send before its body is read (no big uploads from strangers), and hands sockets over. */
    private final class Gate extends ChannelInboundHandlerAdapter {
        private boolean drop;

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!(msg instanceof HttpRequest req)) {
                if (drop) ReferenceCountUtil.release(msg); else ctx.fireChannelRead(msg);
                return;
            }
            if (drop) { ReferenceCountUtil.release(msg); return; }
            HttpResponseStatus no = null;
            String path = pathOf(req.uri()), m = req.method().name();
            boolean upgrade = "websocket".equalsIgnoreCase(req.headers().get("Upgrade")), read = m.equals("GET") || m.equals("HEAD");
            boolean in = req.decoderResult().isSuccess() && signedIn(req.headers().get("Cookie"));
            if (!req.decoderResult().isSuccess() || !req.uri().startsWith("/")) no = HttpResponseStatus.BAD_REQUEST;
            else if ((!read || upgrade) && !sameOrigin(req.headers())) no = HttpResponseStatus.FORBIDDEN;
            else if (upgrade) {
                String room = roomOf(path);
                if (path.equals("/ws") && in) { drop = true; splice(ctx, req, wsPort, "/"); return; }
                if (room != null && tableOpen.getAsBoolean()) { drop = true; splice(ctx, req, friendsPort, "/r/" + room); return; }
                no = path.equals("/ws") ? HttpResponseStatus.UNAUTHORIZED : HttpResponseStatus.NOT_FOUND;
            } else if (!in) {   // (a GET can carry a body too)
                if (!read && !path.equals("/login") && !path.equals("/passkeys/login")) no = HttpResponseStatus.UNAUTHORIZED;
                else if (HttpUtil.isTransferEncodingChunked(req) || HttpUtil.getContentLength(req, 0L) > 4096) no = HttpResponseStatus.REQUEST_ENTITY_TOO_LARGE;
            }
            if (no == null) { ctx.fireChannelRead(msg); return; }
            drop = true;
            FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, no, Unpooled.copiedBuffer(no.reasonPhrase(), StandardCharsets.UTF_8));
            r.headers().set("Content-Type", "text/plain; charset=utf-8").set("Content-Length", r.content().readableBytes()).set("Connection", "close");
            ReferenceCountUtil.release(msg);
            ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
        }

        @Override
        public void userEventTriggered(ChannelHandlerContext ctx, Object evt) throws Exception {
            // (nothing asked for a while; a slow answer is under way for at most as long as the browser waits)
            if (evt instanceof io.netty.handler.timeout.IdleStateEvent) { if (Pages.BUSY.get(ctx.channel()) == null) ctx.close(); } else super.userEventTriggered(ctx, evt);
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) { ctx.close(); }
    }

    /** A socket goes to the game or to the friends' port as it is, byte for byte; only the headers about where it comes from are ours. */
    private void splice(ChannelHandlerContext ctx, HttpRequest req, int port, String path) {
        Channel out = ctx.channel();
        String at = "127.0.0.1:" + port, ip = clientIp(out, req.headers());
        StringBuilder b = new StringBuilder("GET ").append(path).append(" HTTP/1.1\r\nHost: ").append(at).append("\r\n");
        for (Map.Entry<String, String> h : req.headers()) {
            String k = h.getKey().toLowerCase(java.util.Locale.ROOT);
            if (k.equals("connection") || k.equals("upgrade") || k.startsWith("sec-websocket-")) b.append(h.getKey()).append(": ").append(h.getValue()).append("\r\n");
        }
        if (req.headers().contains("Origin")) b.append("Origin: http://").append(at).append("\r\n");
        byte[] head = b.append(CLIENT).append(": ").append(ip).append("\r\n\r\n").toString().getBytes(StandardCharsets.ISO_8859_1);
        ReferenceCountUtil.release(req);
        out.config().setAutoRead(false);
        ChannelFuture c = new Bootstrap().group(out.eventLoop()).channel(NioSocketChannel.class)
                .option(ChannelOption.TCP_NODELAY, true).option(ChannelOption.AUTO_READ, false).option(ChannelOption.CONNECT_TIMEOUT_MILLIS, 5000)
                .handler(new Pipe(out)).connect("127.0.0.1", port);
        c.addListener(f -> {
            if (!f.isSuccess() || !out.isActive()) {
                if (f.isSuccess()) c.channel().close();
                if (!out.isActive()) return;
                FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.SERVICE_UNAVAILABLE, Unpooled.EMPTY_BUFFER);
                r.headers().set("Content-Length", 0).set("Connection", "close");
                ctx.writeAndFlush(r).addListener(ChannelFutureListener.CLOSE);
                return;
            }
            for (String name : new String[] {"idle", "pages", "whole", "gzip", "alive", "gate", "codec"}) out.pipeline().remove(name);
            out.pipeline().addLast(new Pipe(c.channel()));
            c.channel().writeAndFlush(Unpooled.wrappedBuffer(head));
            c.channel().config().setAutoRead(true);
            out.config().setAutoRead(true);
        });
    }

    /** One direction of a socket: what comes in goes to the other side, no faster than that side takes it. */
    private static final class Pipe extends ChannelInboundHandlerAdapter {
        private final Channel to;

        Pipe(Channel to) { this.to = to; }

        @Override
        public void channelRead(ChannelHandlerContext ctx, Object msg) {
            if (!to.isActive()) { ReferenceCountUtil.release(msg); ctx.close(); return; }
            to.writeAndFlush(msg);
            if (!to.isWritable()) ctx.channel().config().setAutoRead(false);
        }

        @Override
        public void channelWritabilityChanged(ChannelHandlerContext ctx) { to.config().setAutoRead(ctx.channel().isWritable()); }

        @Override
        public void channelInactive(ChannelHandlerContext ctx) { if (to.isActive()) to.writeAndFlush(Unpooled.EMPTY_BUFFER).addListener(ChannelFutureListener.CLOSE); }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) { ctx.close(); }
    }

    /** Text gets smaller on the way to a phone; pictures, music and films are packed already. */
    private static final class TextCompressor extends HttpContentCompressor {
        @Override
        protected Result beginEncode(HttpResponse r, String accept) throws Exception {
            String type = r.headers().get("Content-Type", "");
            return type.startsWith("text/") || type.contains("json") || type.contains("svg") || type.contains("javascript") ? super.beginEncode(r, accept) : null;
        }
    }

    // ------------------------------------------------------------------ pages

    private final class Pages extends SimpleChannelInboundHandler<FullHttpRequest> {
        /** Set while a request of this connection is being answered. */
        static final class BUSY {
            private static final io.netty.util.AttributeKey<Boolean> KEY = io.netty.util.AttributeKey.valueOf("proliferate.webBusy");
            static Boolean get(Channel c) { return c.attr(KEY).get(); }
            static void set(Channel c, boolean b) { c.attr(KEY).set(b ? Boolean.TRUE : null); }
        }

        @Override
        protected void channelRead0(ChannelHandlerContext ctx, FullHttpRequest req) {
            if (!req.decoderResult().isSuccess()) { ctx.close(); return; }
            Call call;
            try {
                call = new Call(ctx, req);
            } catch (RuntimeException e) {   // (an address that is none)
                ctx.close();
                return;
            }
            boolean in = signedIn(req.headers().get("Cookie"));
            boolean https = trustProxy && "https".equalsIgnoreCase(req.headers().get("X-Forwarded-Proto"));
            String ip = clientIp(ctx.channel(), req.headers());
            BUSY.set(ctx.channel(), true);
            try {
                workers.execute(() -> {
                    try {
                        page(call, in, https, ip);
                    } catch (Throwable t) {
                        System.err.println("Web: " + call.uri.getPath() + " failed: " + t);
                        call.close();
                    }
                });
            } catch (RejectedExecutionException e) {
                ctx.close();
            }
        }

        @Override
        public void exceptionCaught(ChannelHandlerContext ctx, Throwable cause) { ctx.close(); }
    }

    private void page(Call ex, boolean in, boolean https, String ip) throws Exception {
        String path = ex.uri.getPath(), room = roomOf(path);
        boolean post = ex.method.equals("POST");
        if (path.equals("/login") && post) {
            Map<String, String> form = form(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            String next = next(form.get("next")), back = "/setup?next=" + java.net.URLEncoder.encode(next, StandardCharsets.UTF_8);
            if (!passcode.isEmpty() && passkeys.passcodeOff()) { go(ex, back); return; }   // (right or wrong isn't said; the page offers the passkey)
            if (!mayTry(ip)) { go(ex, back + "&wrong=wait"); return; }
            if (!passcode.isEmpty() && !same(passcode, form.getOrDefault("passcode", "").trim())) { missed(ip); go(ex, back + "&wrong=1"); return; }
            misses.remove(ip);
            cookie(ex, session(System.currentTimeMillis() + SESSION_MS), SESSION_MS / 1000, https);
            go(ex, next);
        } else if (path.equals("/passkeys") || path.startsWith("/passkeys/")) {
            passkeys(ex, path, post, in, https, ip);
        } else if (path.equals("/logout") && post) {
            cookie(ex, "", 0, https);
            go(ex, "/");
        } else if (path.equals("/server.json")) {
            JsonObject o = new JsonObject();
            o.addProperty("server", true);
            o.addProperty("signedIn", in);
            o.addProperty("table", tableOpen.getAsBoolean());
            o.addProperty("passkeys", !passcode.isEmpty() && passkeys.anyAt(ex.host));
            o.addProperty("passcodeOff", !passcode.isEmpty() && passkeys.passcodeOff());
            send(ex, 200, "application/json", o.toString().getBytes(StandardCharsets.UTF_8));
        } else if (path.equals("/")) {
            if (in) go(ex, "/app/"); else file(ex, "server.html");
        } else if (path.equals("/setup")) {
            if (in) go(ex, next(form(ex.uri.getRawQuery()).get("next"))); else file(ex, "server.html");
        } else if (room != null) {
            // (wrong codes are counted together with the ones the friends' port sees: OnlineHost.knowsRoom)
            if (tableOpen.getAsBoolean() && knowsRoom.test(ip, room)) file(ex, "join.html");
            else send(ex, 404, "text/html; charset=utf-8", OnlineHost.NO_ROOM.getBytes(StandardCharsets.UTF_8));
        } else if (path.equals("/app") || path.equals("/app/") || path.equals("/app/index.html")) {
            if (!in) { go(ex, "/"); return; }
            if (path.equals("/app")) { go(ex, "/app/"); return; }
            // (the page knows from its first line that it is not on the computer the app runs on: common/platform.js)
            String html = Files.readString(appDir.resolve("index.html")).replaceFirst("<html lang=\"en\">", "<html lang=\"en\" class=\"server\">");
            send(ex, 200, "text/html; charset=utf-8", html.getBytes(StandardCharsets.UTF_8));
        } else if (path.startsWith("/app/") && OnlineHost.staticAllowed(path.substring(5))) {
            server.dispatch(ex);
        } else if (!in) {
            if (path.equals("/pic")) send(ex, 204, "image/jpeg", new byte[0]);   // friends' pictures come from Scryfall
            else send(ex, path.startsWith("/api/") ? 401 : 404, "text/plain; charset=utf-8", "Sign in first.".getBytes(StandardCharsets.UTF_8));
        } else if (path.equals("/api/app/closed")) {
            send(ex, 204, "text/plain", new byte[0]);   // (one page of several: the server goes on)
        } else if (refused(path)) {
            send(ex, 200, "application/json", "{\"ok\":false,\"error\":\"That only works on the computer Proliferate runs on.\"}".getBytes(StandardCharsets.UTF_8));
        } else {
            server.dispatch(ex);
        }
    }

    /** Passkeys.java's routes. Strangers may ask for a challenge and sign in; the rest is for who is signed in. */
    private void passkeys(Call ex, String path, boolean post, boolean in, boolean https, String ip) throws IOException {
        JsonObject o = new JsonObject();
        String purpose = "add".equals(form(ex.uri.getRawQuery()).get("for")) ? "add" : "login";
        boolean login = path.equals("/passkeys/login") && post, off = path.equals("/passkeys/passcode-off") && post, ask = path.equals("/passkeys/challenge") && !post;
        int code = 200;
        try {
            if (!in && !login && !(ask && purpose.equals("login"))) { code = 401; throw new Passkeys.Refused("Sign in first."); }
            if (passcode.isEmpty()) throw new Passkeys.Refused("This server has no passcode, so there is nothing to sign in to.");
            if (ask) {
                o.addProperty("challenge", passkeys.challenge(purpose));
            } else if (login || off) {
                if (!mayTry(ip)) throw new Passkeys.Refused("Too many wrong tries. Wait ten minutes, then try again.");
                JsonObject b = json(ex);
                String mark;
                try { mark = off ? passkeys.passcodeOff(b) : passkeys.login(b); } catch (Passkeys.Refused e) { missed(ip); throw e; }
                misses.remove(ip);
                cookie(ex, session(System.currentTimeMillis() + SESSION_MS, mark), SESSION_MS / 1000, https);
                o.addProperty("next", next(b.has("next") && b.get("next").isJsonPrimitive() ? b.get("next").getAsString() : null));
            } else if (path.equals("/passkeys") && !post) {
                o.add("passkeys", passkeys.list());
                o.addProperty("passcodeOff", passkeys.passcodeOff());
            } else if (path.equals("/passkeys/passcode-on") && post) {
                passkeys.passcodeOn();
            } else if (path.equals("/passkeys/add") && post) {
                passkeys.add(json(ex), ex.origin);
            } else if (path.equals("/passkeys/remove") && post) {
                JsonObject b = json(ex);
                passkeys.remove(b.has("id") && b.get("id").isJsonPrimitive() ? b.get("id").getAsString() : "");
            } else {
                code = 404;
                throw new Passkeys.Refused("Not found.");
            }
            o.addProperty("ok", true);
        } catch (Passkeys.Refused e) {
            o = new JsonObject();
            o.addProperty("ok", false);
            o.addProperty("error", e.getMessage());
        }
        send(ex, code, "application/json", o.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static JsonObject json(Call ex) throws IOException, Passkeys.Refused {
        try {
            return com.google.gson.JsonParser.parseString(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8)).getAsJsonObject();
        } catch (RuntimeException e) {
            throw new Passkeys.Refused("The browser sent something unexpected. Try again.");
        }
    }

    private void file(Call ex, String name) throws IOException {
        // (join.html also comes from other hosts: here it offers the setup menu, and phones are as good as computers)
        send(ex, 200, "text/html; charset=utf-8", Files.readString(appDir.resolve(name)).replaceFirst("<html lang=\"en\">", "<html lang=\"en\" class=\"served\">").getBytes(StandardCharsets.UTF_8));
    }

    private static void go(Call ex, String to) throws IOException {
        ex.getResponseHeaders().set("Location", to);
        send(ex, 303, "text/plain", new byte[0]);
    }

    private static void cookie(Call ex, String value, long seconds, boolean https) {
        ex.getResponseHeaders().set("Set-Cookie", COOKIE + "=" + value + "; Path=/; Max-Age=" + seconds + "; HttpOnly; SameSite=Lax" + (https ? "; Secure" : ""));
    }

    private static void send(Call ex, int code, String type, byte[] body) throws IOException {
        ex.getResponseHeaders().set("Content-Type", type);
        ex.getResponseHeaders().set("Cache-Control", "no-store");
        ex.sendResponseHeaders(code, body.length == 0 ? -1 : body.length);
        if (body.length > 0) ex.getResponseBody().write(body);
        ex.close();
    }

    private static Map<String, String> form(String s) {
        Map<String, String> m = new java.util.HashMap<>();
        if (s != null) for (String p : s.split("&")) {
            int i = p.indexOf('=');
            try { if (i > 0) m.put(p.substring(0, i), URLDecoder.decode(p.substring(i + 1), StandardCharsets.UTF_8)); } catch (IllegalArgumentException e) { /* a stray % */ }
        }
        return m;
    }

    /**
     * One request as the app's routes see it (as android's NettyHttpCall). They believe only this computer
     * (TesterServer.sameComputer), so they are told that it is: who may ask was decided above.
     */
    private static final class Call implements HttpCall {
        private static final Set<String> HIDDEN = Set.of("origin", "cookie", "referer");
        private final ChannelHandlerContext ctx;
        final URI uri;
        final String method, host, origin;   // (host and origin as the browser sent them; the app's routes don't see them)
        private final boolean keepAlive;
        private final HttpHeaders asked, answer = new DefaultHttpHeaders();
        private InputStream in;
        private OutputStream out;
        private final ByteArrayOutputStream body = new ByteArrayOutputStream();
        private int status = -1;
        private long length;
        private boolean closed;

        Call(ChannelHandlerContext ctx, FullHttpRequest req) {
            this.ctx = ctx;
            this.uri = URI.create(req.uri());
            if (uri.getPath() == null) throw new IllegalArgumentException("no path");
            this.method = req.method().name();
            this.keepAlive = HttpUtil.isKeepAlive(req);
            this.asked = req.headers().copy();
            this.host = asked.get("Host");
            this.origin = asked.get("Origin");
            for (String h : HIDDEN) asked.remove(h);
            asked.set("Host", "127.0.0.1");
            this.in = new ByteArrayInputStream(ByteBufUtil.getBytes(req.content()));
            this.out = new OutputStream() {
                @Override public void write(int b) { body.write(b); }
                @Override public void write(byte[] b, int off, int len) { body.write(b, off, len); }
                @Override public void close() { Call.this.close(); }
            };
        }

        private static Headers wrap(HttpHeaders h) {
            return new Headers() {
                @Override public String getFirst(String name) { return h.get(name); }
                @Override public void set(String name, String value) { h.set(name, value); }
            };
        }

        @Override public URI getRequestURI() { return uri; }
        @Override public String getRequestMethod() { return method; }
        @Override public Headers getRequestHeaders() { return wrap(asked); }
        @Override public Headers getResponseHeaders() { return wrap(answer); }
        @Override public synchronized InputStream getRequestBody() { return in; }
        @Override public synchronized OutputStream getResponseBody() { return out; }

        @Override
        public synchronized void sendResponseHeaders(int code, long len) throws IOException {
            if (status >= 0) throw new IOException("headers already sent");
            status = code;
            length = len;
        }

        @Override
        public synchronized void setStreams(InputStream i, OutputStream o) {
            if (i != null) in = i;
            if (o != null) out = o;
        }

        @Override
        public synchronized void close() {
            if (closed) return;
            closed = true;
            Pages.BUSY.set(ctx.channel(), false);
            if (status < 0) { ctx.close(); return; }   // no answer (a route that failed): as the JDK's server
            byte[] b = length == -1 || "HEAD".equals(method) ? new byte[0] : body.toByteArray();
            FullHttpResponse r = new DefaultFullHttpResponse(HttpVersion.HTTP_1_1, HttpResponseStatus.valueOf(status), Unpooled.wrappedBuffer(b));
            r.headers().set(answer);
            r.headers().set("X-Content-Type-Options", "nosniff").set("X-Frame-Options", "SAMEORIGIN").set("Referrer-Policy", "same-origin");
            if (status != 204 && status != 304) HttpUtil.setContentLength(r, b.length);
            HttpUtil.setKeepAlive(r, keepAlive);
            ctx.writeAndFlush(r);
        }
    }

    // ------------------------------------------------------------------ start

    /** TesterServer's --web-port: opens the door for this server (flags: docs/UBUNTU-SERVER.md). */
    static WebFront open(TesterServer t, AppServer app, Map<String, String> opt) throws IOException {
        Path data = Release.dataDir();
        int friends = app.friendsPort();
        byte[] secret = secret(data);
        WebFront w = new WebFront(t, app.appDir(), app.wsPort(), friends, passcode(System.getenv("PROLIFERATE_PASSCODE"), data), secret, new Passkeys(data, secret),
                Boolean.parseBoolean(opt.getOrDefault("web-trust-proxy", "false")), () -> Release.onlineEnabled() && app.online().hosting(),
                (ip, code) -> app.online().knowsRoom(ip, code));
        String host = opt.getOrDefault("web-host", "0.0.0.0");
        w.start(host, Integer.parseInt(opt.get("web-port")));
        System.out.println("Proliferate server: http://" + (host.equals("0.0.0.0") ? OnlineHost.lanAddresses().stream().findFirst().orElse("127.0.0.1") : host) + ":" + w.port() + "/"
                + (w.passcode.isEmpty() ? "   (no passcode: whoever opens this address can set up tables and change decks)" : "   (passcode: " + data.resolve("web-passcode.txt") + " or PROLIFERATE_PASSCODE)"));
        if (!w.passcode.isEmpty() && w.passkeys.passcodeOff()) System.out.println("The setup passcode is turned off: only passkeys sign in. To turn it on: ./server.sh passcode on");
        else if (w.passcode.equals(DEFAULT_PASSCODE)) System.out.println("The setup passcode is still " + DEFAULT_PASSCODE + ", which everybody can guess. Before others can reach this server: ./server.sh passcode <new one>");
        return w;
    }
}
