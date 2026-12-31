// Proliferate, server version. Copyright (C) 2026 Smiles and contributors; see NOTICE.md. GPL-3.0-or-later.
package mtgar.bridge;

import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.interfaces.ECPublicKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * Passkeys (WebAuthn) for the server version, beside the passcode: a phone or computer keeps a private key behind its fingerprint, face or
 * screen lock and signs a challenge with it. Only public keys are stored here (web-passkeys.json in the data folder).
 *
 * A passkey belongs to the host name it was made at, and browsers want https there (or localhost). Who made the device is not asked
 * (no attestation): only somebody who is signed in can add one.
 */
final class Passkeys {
    /** A request that is refused, with words for the page. */
    static final class Refused extends Exception {
        private static final long serialVersionUID = 1L;
        Refused(String words) { super(words, null, false, false); }
    }

    static final int MAX = 50;
    private static final long CHALLENGE_MS = 5 * 60_000;
    private static final int PRESENT = 0x01, VERIFIED = 0x04, HAS_KEY = 0x40;   // touched, unlocked by its owner, a new key is included
    private static final String ODD = "The browser sent something unexpected. Try again.";

    private final Path file, off;
    private final byte[] secret;
    private final SecureRandom random = new SecureRandom();
    private final Map<String, Long> used = new ConcurrentHashMap<>();   // challenges that worked, until they end: each works once
    private final List<JsonObject> keys = new ArrayList<>();   // {id, key, rp, name, count, added, used}

    Passkeys(Path dataDir, byte[] secret) throws IOException {
        this.file = dataDir.resolve("web-passkeys.json");
        this.off = dataDir.resolve("web-passcode-off");
        this.secret = secret;
        if (!Files.isRegularFile(file)) return;
        try {
            for (var e : JsonParser.parseString(Files.readString(file)).getAsJsonArray()) {
                JsonObject k = e.getAsJsonObject();
                for (String need : new String[] {"id", "key", "rp", "name", "count", "added"}) if (!k.has(need)) throw new IllegalStateException("no " + need);
                keys.add(k);
            }
        } catch (RuntimeException e) {   // (the file is kept to look at; a passcode that was turned off stays off: ./server.sh passcode on)
            keys.clear();
            Files.move(file, file.resolveSibling("web-passkeys.bad.json"), StandardCopyOption.REPLACE_EXISTING);
            System.err.println("Web: web-passkeys.json could not be read and is now web-passkeys.bad.json: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ challenges

    /** Made with our own key instead of remembered, so that strangers who ask for many fill nothing. For "login" or "add". */
    String challenge(String purpose) { return challenge(purpose, System.currentTimeMillis() + CHALLENGE_MS); }

    String challenge(String purpose, long until) {
        byte[] nonce = new byte[16];
        random.nextBytes(nonce);
        String head = until + "." + b64(nonce);
        return b64((head + "." + b64(sign(purpose, head))).getBytes(StandardCharsets.US_ASCII));
    }

    private byte[] sign(String purpose, String head) {
        try {
            Mac m = Mac.getInstance("HmacSHA256");
            m.init(new SecretKeySpec(secret, "HmacSHA256"));
            return m.doFinal(("passkey\n" + purpose + "\n" + head).getBytes(StandardCharsets.UTF_8));
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException(e);
        }
    }

    /** When this challenge ends; refused when it is not ours, not for this, over, or was used. */
    private long ends(String purpose, String challenge) throws Refused {
        String s = new String(bytes(challenge), StandardCharsets.US_ASCII);
        int cut = s.lastIndexOf('.');
        if (cut < 0 || !MessageDigest.isEqual(sign(purpose, s.substring(0, cut)), bytes(s.substring(cut + 1)))) throw new Refused(ODD);
        long until = Long.parseLong(s.substring(0, s.indexOf('.')));
        if (until < System.currentTimeMillis() || used.containsKey(challenge)) throw new Refused("That took too long. Try again.");
        return until;
    }

    private void spend(String challenge, long until) throws Refused {
        used.values().removeIf(t -> t < System.currentTimeMillis());
        if (used.putIfAbsent(challenge, until) != null) throw new Refused("That took too long. Try again.");
    }

    // ------------------------------------------------------------------ the checks

    /** What the browser signed: the challenge and the page's address. */
    private record Said(byte[] client, byte[] data, String challenge, long until) {}

    private Said said(JsonObject body, String type, String purpose, String rp) throws Refused {
        byte[] client = bytes(str(body, "clientData")), data = bytes(str(body, "authData"));
        String challenge;
        try {
            JsonObject c = JsonParser.parseString(new String(client, StandardCharsets.UTF_8)).getAsJsonObject();
            challenge = str(c, "challenge");
            if (!type.equals(str(c, "type")) || c.has("crossOrigin") && c.get("crossOrigin").getAsBoolean()) throw new Refused(ODD);
            if (!rp.equals(hostOf(str(c, "origin")))) throw new Refused("That passkey is for another address.");
        } catch (RuntimeException e) {
            throw new Refused(ODD);
        }
        long until = ends(purpose, challenge);
        if (data.length < 37 || !MessageDigest.isEqual(Arrays.copyOf(data, 32), sha256(rp.getBytes(StandardCharsets.UTF_8)))) throw new Refused("That passkey is for another address.");
        if ((data[32] & PRESENT) == 0 || (data[32] & VERIFIED) == 0) throw new Refused("Confirm the passkey with your fingerprint, face or screen lock.");
        return new Said(client, data, challenge, until);
    }

    /** The host name passkeys are kept for at this address, or null where browsers have none (plain http, an address of numbers). */
    static String hostOf(String origin) {
        try {
            URI u = URI.create(origin == null ? "" : origin.trim());
            String h = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.ROOT);
            if (h.isEmpty() || h.startsWith("[") || h.matches("[0-9.]+")) return null;
            return "https".equals(u.getScheme()) || "http".equals(u.getScheme()) && h.equals("localhost") ? h : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** ES256 (nearly every device) and RS256 (some Windows computers). */
    private static PublicKey key(byte[] der) throws Refused {
        for (String kind : new String[] {"EC", "RSA"}) {
            try {
                PublicKey k = KeyFactory.getInstance(kind).generatePublic(new X509EncodedKeySpec(der));
                if (k instanceof ECPublicKey e && e.getParams().getCurve().getField().getFieldSize() == 256) return k;
                if (k instanceof RSAPublicKey r && r.getModulus().bitLength() >= 2048) return k;
            } catch (GeneralSecurityException e) { /* not of this kind */ }
        }
        throw new Refused("This kind of passkey doesn't work here.");
    }

    // ------------------------------------------------------------------ adding, using, removing

    /** Keeps a passkey the browser has just made at this address (the request's Origin). The caller is signed in. */
    synchronized void add(JsonObject body, String origin) throws Refused, IOException {
        String rp = hostOf(origin);
        if (rp == null) throw new Refused("Passkeys need an https address with a name.");
        Said s = said(body, "webauthn.create", "add", rp);
        byte[] id = bytes(str(body, "id")), d = s.data, der = bytes(str(body, "publicKey"));
        int size = d.length < 55 ? 0 : (d[53] & 255) << 8 | d[54] & 255;
        if ((d[32] & HAS_KEY) == 0 || id.length == 0 || size != id.length || d.length < 55 + size || !Arrays.equals(Arrays.copyOfRange(d, 55, 55 + size), id)) throw new Refused(ODD);
        key(der);
        if (keys.size() >= MAX) throw new Refused("There are " + MAX + " passkeys already. Remove one first.");
        if (find(b64(id)) != null) throw new Refused("That passkey is here already.");
        spend(s.challenge, s.until);
        String name = str(body, "name").replaceAll("[\\p{Cntrl}<>]", "").replaceAll("\\s+", " ").trim();
        JsonObject k = new JsonObject();
        k.addProperty("id", b64(id));
        k.addProperty("key", b64(der));
        k.addProperty("rp", rp);
        k.addProperty("name", name.isEmpty() ? "Passkey" : name.substring(0, Math.min(40, name.length())));
        k.addProperty("count", count(d));
        k.addProperty("added", System.currentTimeMillis());
        keys.add(k);
        try { save(); } catch (IOException e) { keys.remove(k); throw e; }
    }

    /** Checks a signature made with one of the passkeys; the answer is its mark(). */
    synchronized String login(JsonObject body) throws Refused, IOException {
        JsonObject k = find(str(body, "id"));
        if (k == null) throw new Refused("That passkey isn't known here, or was removed. " + otherWay());
        Said s = said(body, "webauthn.get", "login", k.get("rp").getAsString());
        PublicKey key = key(bytes(k.get("key").getAsString()));
        boolean ok = false;
        try {
            Signature v = Signature.getInstance(key instanceof ECPublicKey ? "SHA256withECDSA" : "SHA256withRSA");
            v.initVerify(key);
            v.update(s.data);
            v.update(sha256(s.client));
            ok = v.verify(bytes(str(body, "signature")));
        } catch (GeneralSecurityException e) { /* not a signature */ }
        if (!ok) throw new Refused("That passkey could not be checked. Try again.");
        long count = count(s.data), was = k.get("count").getAsLong();
        if ((count > 0 || was > 0) && count <= was) throw new Refused("That passkey may have been copied, so it was refused. " + otherWay());   // (synced ones always say 0)
        spend(s.challenge, s.until);
        k.addProperty("count", count);
        k.addProperty("used", System.currentTimeMillis());
        save();
        return mark(k);
    }

    synchronized void remove(String id) throws Refused, IOException {
        JsonObject k = find(id);
        if (k == null) throw new Refused("That passkey is gone already.");
        String rp = k.get("rp").getAsString();
        if (passcodeOff() && keys.stream().noneMatch(o -> o != k && o.get("rp").getAsString().equals(rp))) throw new Refused("This is the last passkey here and the passcode is turned off. Turn the passcode on first.");
        int at = keys.indexOf(k);
        keys.remove(at);
        try { save(); } catch (IOException e) { keys.add(at, k); throw e; }
    }

    // ------------------------------------------------------------------ passkeys only

    /** The passcode signs nobody in. Asked of the disk each time, so that "./server.sh passcode on" helps at once somebody who lost their passkeys. */
    boolean passcodeOff() { return Files.exists(off); }

    /** Turns the passcode off with an answer of one of the passkeys, which shows that it works before it is the only way in; returns its mark(). */
    synchronized String passcodeOff(JsonObject body) throws Refused, IOException {
        String mark = login(body);
        if (!passcodeOff()) WebFront.writePrivate(off, "The setup passcode is turned off: only passkeys sign in. Delete this file to turn it on again.\n".getBytes(StandardCharsets.UTF_8));
        return mark;
    }

    synchronized void passcodeOn() throws IOException { Files.deleteIfExists(off); }

    private String otherWay() { return passcodeOff() ? "Use another one." : "Use the passcode."; }

    /** Short name of a passkey, for the sign-in cookie: a removed one signs its browsers out. */
    private static String mark(JsonObject k) { return b64(sha256(bytesOf(k.get("id").getAsString()))).substring(0, 16); }

    synchronized boolean knows(String mark) {
        for (JsonObject k : keys) if (mark(k).equals(mark)) return true;
        return false;
    }

    /** Is there one for the page's host? (the first page offers it only then) */
    synchronized boolean anyAt(String host) {
        String h = host == null ? "" : host.trim().replaceFirst(":\\d+$", "").toLowerCase(java.util.Locale.ROOT);
        for (JsonObject k : keys) if (k.get("rp").getAsString().equals(h)) return true;
        return false;
    }

    /** For the settings: everything but the keys themselves. */
    synchronized JsonArray list() {
        JsonArray a = new JsonArray();
        for (JsonObject k : keys) {
            JsonObject o = k.deepCopy();
            o.remove("key");
            o.remove("count");
            a.add(o);
        }
        return a;
    }

    private JsonObject find(String id) {
        for (JsonObject k : keys) if (k.get("id").getAsString().equals(id)) return k;
        return null;
    }

    private void save() throws IOException {
        JsonArray a = new JsonArray();
        keys.forEach(a::add);
        Path next = file.resolveSibling("web-passkeys.json.new");
        WebFront.writePrivate(next, a.toString().getBytes(StandardCharsets.UTF_8));
        Files.move(next, file, StandardCopyOption.REPLACE_EXISTING);
    }

    // ------------------------------------------------------------------ small things

    private static long count(byte[] d) { return (d[33] & 255L) << 24 | (d[34] & 255L) << 16 | (d[35] & 255L) << 8 | d[36] & 255L; }

    private static String str(JsonObject o, String k) { return o.has(k) && o.get(k).isJsonPrimitive() ? o.get(k).getAsString() : ""; }

    static String b64(byte[] b) { return Base64.getUrlEncoder().withoutPadding().encodeToString(b); }

    private static byte[] bytesOf(String s) { return Base64.getUrlDecoder().decode(s); }

    private static byte[] bytes(String s) throws Refused {
        try { return bytesOf(s); } catch (IllegalArgumentException e) { throw new Refused(ODD); }
    }

    static byte[] sha256(byte[] b) {
        try { return MessageDigest.getInstance("SHA-256").digest(b); } catch (GeneralSecurityException e) { throw new IllegalStateException(e); }
    }
}
