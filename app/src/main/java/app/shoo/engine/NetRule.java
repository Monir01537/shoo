package app.shoo.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/** One line of a filter list that is about web addresses, such as ||example.com/ads/$script. */
final class NetRule {
    static final int HOST_START = 1, URL_START = 2, URL_END = 4, THIRD = 8, FIRST = 16, REGEX = 32, CASE = 64,
            GENERIC_HIDE = 128, ELEM_HIDE = 256, IMPORTANT = 512;
    private static final long[] NONE = new long[0];

    String text = "";
    int flags;
    int types;
    long[] on = NONE;
    long[] notOn = NONE;
    long[] except = NONE; // Servers this rule leaves alone.
    boolean allow;
    private Pattern regex;

    boolean has(int flag) { return (flags & flag) != 0; }

    /** Returns null when the line needs something this engine does not do. A wrong guess would break sites. */
    static NetRule parse(String line) {
        NetRule r = new NetRule();
        String s = line;
        if (s.startsWith("@@")) { r.allow = true; s = s.substring(2); }
        String options = null;
        boolean slashed = s.startsWith("/") && s.length() > 2;
        int regexEnd = slashed ? s.lastIndexOf("/$") : -1;
        if (slashed && s.endsWith("/") && looksLikeRegex(s.substring(1, s.length() - 1))) {
            r.flags |= REGEX;
            s = s.substring(1, s.length() - 1);
        } else if (regexEnd > 0 && looksLikeRegex(s.substring(1, regexEnd))) {
            options = s.substring(regexEnd + 2);
            r.flags |= REGEX;
            s = s.substring(1, regexEnd);
        } else {
            int d = s.lastIndexOf('$');
            if (d >= 0 && d < s.length() - 1 && (Character.isLetter(s.charAt(d + 1)) || s.charAt(d + 1) == '~' || Character.isDigit(s.charAt(d + 1)))) {
                options = s.substring(d + 1);
                s = s.substring(0, d);
            }
        }
        if (!r.readOptions(options)) return null;
        if (r.has(REGEX)) {
            r.text = s;
            return r.compile() ? r : null;
        }
        if (s.startsWith("||")) { r.flags |= HOST_START; s = s.substring(2); }
        else if (s.startsWith("|")) { r.flags |= URL_START; s = s.substring(1); }
        if (s.endsWith("|")) { r.flags |= URL_END; s = s.substring(0, s.length() - 1); }
        while (s.startsWith("*")) { s = s.substring(1); r.flags &= ~(HOST_START | URL_START); }
        while (s.endsWith("*")) { s = s.substring(0, s.length() - 1); r.flags &= ~URL_END; }
        r.text = r.has(CASE) ? s : s.toLowerCase(Locale.ROOT);
        // A rule that would match every address is only safe together with a site.
        if (s.length() < 2 && r.on.length == 0) return null;
        for (int i = 0; i < s.length(); i++) if (s.charAt(i) > 126 || s.charAt(i) <= 32) return null;
        return r;
    }

    private static boolean looksLikeRegex(String s) {
        for (int i = 0; i < s.length(); i++) if ("\\[](){}^$+|".indexOf(s.charAt(i)) >= 0) return true;
        return false;
    }

    private boolean readOptions(String options) {
        int include = 0, exclude = 0;
        if (options != null) {
            for (String raw : options.split(",(?=[~a-z0-9_-]+(=|,|$))")) {
                String o = raw.trim();
                boolean not = o.startsWith("~");
                if (not) o = o.substring(1);
                String value = null;
                int eq = o.indexOf('=');
                if (eq >= 0) { value = o.substring(eq + 1); o = o.substring(0, eq); }
                int type = 0;
                switch (o) {
                    case "script": type = Type.SCRIPT; break;
                    case "image": type = Type.IMAGE; break;
                    case "stylesheet": case "css": type = Type.STYLE; break;
                    case "xmlhttprequest": case "xhr": type = Type.XHR; break;
                    case "subdocument": case "frame": type = Type.FRAME; break;
                    case "media": type = Type.MEDIA; break;
                    case "font": type = Type.FONT; break;
                    case "other": case "ping": case "beacon": case "websocket": case "object": type = Type.OTHER; break;
                    case "popup": type = Type.POPUP; break;
                    case "document": case "doc": type = Type.DOCUMENT; break;
                    case "all": type = Type.NORMAL | Type.POPUP | Type.DOCUMENT; break;
                    case "third-party": case "3p": flags |= not ? FIRST : THIRD; continue;
                    case "first-party": case "1p": flags |= not ? THIRD : FIRST; continue;
                    case "match-case": flags |= CASE; continue;
                    case "important": flags |= IMPORTANT; continue;
                    case "generichide": case "ghide": flags |= GENERIC_HIDE; continue;
                    case "elemhide": case "ehide": flags |= ELEM_HIDE; continue;
                    case "redirect": if (allow) return false; continue; // Blocked requests already get a harmless empty answer.
                    case "_": continue;
                    case "denyallow":
                        if (value == null) return false;
                        except = hashes(java.util.Arrays.asList(value.toLowerCase(Locale.ROOT).split("\\|")));
                        continue;
                    case "domain": case "from":
                        if (value == null || not) return false;
                        List<String> yes = new ArrayList<>(), no = new ArrayList<>();
                        for (String d : value.toLowerCase(Locale.ROOT).split("\\|")) {
                            if (d.startsWith("/")) return false;
                            if (d.startsWith("~")) no.add(d.substring(1)); else yes.add(d);
                        }
                        on = hashes(yes);
                        notOn = hashes(no);
                        continue;
                    default: return false;
                }
                if (not) exclude |= type; else include |= type;
            }
        }
        if (has(GENERIC_HIDE | ELEM_HIDE)) { types = include; return allow; }
        types = include != 0 ? include : Type.NORMAL & ~exclude;
        return true;
    }

    static long[] hashes(List<String> names) {
        if (names.isEmpty()) return NONE;
        long[] h = new long[names.size()];
        for (int i = 0; i < h.length; i++) h[i] = Hash.of(names.get(i));
        Arrays.sort(h);
        return h;
    }

    boolean compile() {
        try {
            regex = Pattern.compile(text, has(CASE) ? 0 : Pattern.CASE_INSENSITIVE);
            return true;
        } catch (PatternSyntaxException e) { return false; }
    }

    /** Just ||name.tld^ with nothing else? Then it can live in the compact domain set. */
    String plainDomain() {
        if (has(REGEX | URL_START | URL_END | CASE | FIRST) || !has(HOST_START) || on.length > 0 || notOn.length > 0 || except.length > 0 || allow) return null;
        if (!text.endsWith("^")) return null;
        String d = text.substring(0, text.length() - 1);
        if (d.indexOf('.') < 0) return null;
        for (int i = 0; i < d.length(); i++) {
            char c = d.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '.' || c == '-' || c == '_')) return null;
        }
        return d;
    }

    boolean matches(Request q) {
        if ((types & q.types) == 0) return false;
        if (has(THIRD) && !q.thirdParty || has(FIRST) && q.thirdParty) return false;
        if (on.length > 0 && !Urls.anyIn(q.pageScopes, on)) return false;
        if (notOn.length > 0 && Urls.anyIn(q.pageScopes, notOn)) return false;
        if (except.length > 0 && Urls.anyIn(Urls.scopes(q.host), except)) return false;
        return matchesText(q);
    }

    boolean matchesText(Request q) {
        String url = has(CASE) ? q.url : q.lower;
        if (has(REGEX)) return regex.matcher(q.url).find();
        if (text.isEmpty()) return true;
        if (has(URL_START)) return glob(url, 0, 0);
        if (has(HOST_START)) {
            for (int at = q.hostStart; at >= 0 && at < q.hostEnd; ) {
                if (glob(url, at, 0)) return true;
                int dot = url.indexOf('.', at);
                at = dot < 0 || dot >= q.hostEnd ? -1 : dot + 1;
            }
            return false;
        }
        char first = text.charAt(0);
        if (first == '^') {
            for (int i = 0; i < url.length(); i++) if (separator(url.charAt(i)) && glob(url, i, 0)) return true;
            return false;
        }
        for (int i = url.indexOf(first); i >= 0; i = url.indexOf(first, i + 1)) if (glob(url, i, 0)) return true;
        return false;
    }

    private static boolean separator(char c) {
        return !(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-' || c == '.' || c == '%');
    }

    private boolean glob(String url, int u, int p) {
        int starP = -1, starU = -1;
        final int pl = text.length(), ul = url.length();
        while (true) {
            if (p == pl) {
                if (!has(URL_END) || u == ul) return true;
            } else {
                char c = text.charAt(p);
                if (c == '*') { starP = ++p; starU = u; continue; }
                if (u < ul) {
                    char x = url.charAt(u);
                    if (c == '^' ? separator(x) : c == x) { p++; u++; continue; }
                } else if (c == '^' && p == pl - 1) {
                    return true; // The end of the address counts as a separator.
                }
            }
            if (starP < 0 || starU >= ul) return false;
            p = starP;
            u = ++starU;
        }
    }
}
