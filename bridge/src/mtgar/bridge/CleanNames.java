// Proliferate bridge. Copyright (C) 2026 Smiles; see NOTICE.md. GPL-3.0-or-later (see bridge/LICENSE).
package mtgar.bridge;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;

/** Names strangers read at an open table. The same rules and lists as the relay's (tools/relay-cloudflare/src/names.js; friendslist.check.mjs compares them). */
final class CleanNames {
    private CleanNames() {}

    private static final List<String> ANYWHERE = List.of("nigger nigga faggot kike wetback fuck cunt whore rapist hitler nazi pussy penis vagina porn shithead bitch asshole dickhead kkk".split(" "));
    private static final List<String> ALONE = List.of("fag fags gook chink spic coon tranny retard shit slut rape cock dick cum tits anal nazis heil jizz twat wank".split(" "));

    static boolean rude(String name) {
        StringBuilder b = new StringBuilder();
        for (char c : Normalizer.normalize(name, Normalizer.Form.NFKD).toLowerCase(Locale.ROOT).toCharArray()) {
            int at = "013457@$!".indexOf(c);
            char l = at < 0 ? c : "oieastasi".charAt(at);
            if (l == ' ' || l >= 'a' && l <= 'z') b.append(l);
        }
        String plain = b.toString(), glued = plain.replace(" ", "");
        for (String w : ANYWHERE) if (glued.contains(w)) return true;
        for (String w : plain.split(" ")) if (ALONE.contains(w)) return true;
        return ALONE.contains(glued);
    }

    /** At most 24 characters; a rude name, a link, an e-mail address or a phone number becomes "Player". */
    static String clean(String raw) {
        String n = raw == null ? "" : raw.replaceAll("[\\p{C}\\p{Z}\\s]+", " ").replaceAll("[<>\"`\\\\]", "").trim();
        if (n.codePointCount(0, n.length()) > 24) n = n.substring(0, n.offsetByCodePoints(0, 24)).trim();
        if (n.isEmpty() || n.equalsIgnoreCase("You") || rude(n)) return "Player";
        return java.util.regex.Pattern.compile("://|www\\.|[a-z0-9-]\\.[a-z]{2,}|\\S@\\S|(?:\\d[ .-]?){7,}", java.util.regex.Pattern.CASE_INSENSITIVE).matcher(n).find() ? "Player" : n;
    }
}
