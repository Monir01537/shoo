package app.shoo.engine;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

public final class Urls {
    private Urls() {}

    private static final Set<String> SECOND_LEVEL = new HashSet<>(Arrays.asList(
            "co", "com", "net", "org", "gov", "edu", "ac", "or", "ne", "go", "gob", "mil", "info", "biz", "in", "web", "nom"));

    /** Lower-case host without a port, or an empty text. */
    public static String host(String url) {
        if (url == null) return "";
        int s = url.indexOf("://");
        if (s < 0) return "";
        int from = s + 3, to = from;
        while (to < url.length() && "/?#\\".indexOf(url.charAt(to)) < 0) to++;
        int at = url.lastIndexOf('@', to - 1);
        if (at >= from) from = at + 1;
        int colon = url.indexOf(':', from);
        if (colon >= 0 && colon < to && url.charAt(from) != '[') to = colon;
        String h = url.substring(from, to).toLowerCase(Locale.ROOT);
        return h.endsWith(".") ? h.substring(0, h.length() - 1) : h;
    }

    /** Length of the public ending: 1 label for example.com, 2 labels for example.co.uk. */
    private static int endingLabels(String[] labels) {
        int n = labels.length;
        return n >= 3 && labels[n - 1].length() == 2 && SECOND_LEVEL.contains(labels[n - 2]) ? 2 : 1;
    }

    /** The domain that one owner registers: example.com, example.com.bd. */
    public static String site(String host) {
        if (host.isEmpty() || Character.isDigit(host.charAt(host.length() - 1)) || host.charAt(0) == '[') return host;
        String[] l = host.split("\\.");
        int keep = endingLabels(l) + 1;
        if (l.length <= keep) return host;
        return String.join(".", Arrays.copyOfRange(l, l.length - keep, l.length));
    }

    public static boolean sameSite(String hostA, String hostB) { return site(hostA).equals(site(hostB)); }

    /** Hashes of the host, its parents, and the same with any ending ("example.*"). */
    public static long[] scopes(String host) {
        String[] l = host.split("\\.");
        int ending = endingLabels(l);
        long[] out = new long[l.length * 2 + 2];
        int n = 0;
        int at = 0;
        int nameEnd = host.length();
        for (int i = 0; i < ending && nameEnd > 0; i++) nameEnd = Math.max(0, host.lastIndexOf('.', nameEnd - 1));
        for (int i = 0; i < l.length; i++) {
            out[n++] = Hash.of(host, at, host.length());
            if (at < nameEnd) out[n++] = Hash.of(host.substring(at, nameEnd) + ".*");
            at += l[i].length() + 1;
        }
        return Arrays.copyOf(out, n);
    }

    static boolean anyIn(long[] scopes, long[] sorted) {
        for (long s : scopes) if (Arrays.binarySearch(sorted, s) >= 0) return true;
        return false;
    }
}
