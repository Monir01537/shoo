package app.shoo.engine;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.List;

/** Finds the rule for an address quickly: only rules that share a word with the address are tried. */
final class NetRules {
    private final NetRule[] rules;
    private final int[] word, next, head;
    private final int mask;
    private int loose = -1; // Rules without a usable word are tried every time.

    NetRules(List<NetRule> list) {
        rules = list.toArray(new NetRule[0]);
        int size = Integer.highestOneBit(Math.max(64, rules.length)) * 2;
        mask = size - 1;
        head = new int[size];
        java.util.Arrays.fill(head, -1);
        word = new int[rules.length];
        next = new int[rules.length];
        int[] used = new int[size];
        for (int i = 0; i < rules.length; i++) {
            int w = pickWord(rules[i], used);
            word[i] = w;
            if (w == 0) { next[i] = loose; loose = i; }
            else { int b = w & mask; used[b]++; next[i] = head[b]; head[b] = i; }
        }
    }

    int size() { return rules.length; }
    int looseCount() { int n = 0; for (int i = loose; i >= 0; i = next[i]) n++; return n; }

    private static boolean letter(char c) { return c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '%'; }

    private static int wordHash(String s, int from, int to) {
        int h = 7;
        for (int i = from; i < to; i++) h = h * 31 + s.charAt(i);
        h ^= h >>> 15;
        h *= 0x85ebca6b;
        h ^= h >>> 13;
        return h == 0 ? 1 : h;
    }

    private int pickWord(NetRule r, int[] used) {
        if (r.has(NetRule.REGEX)) return 0;
        String t = r.text.toLowerCase(java.util.Locale.ROOT);
        int best = 0, bestUse = Integer.MAX_VALUE, bestLength = 0;
        for (int i = 0; i < t.length(); ) {
            if (!letter(t.charAt(i))) { i++; continue; }
            int j = i;
            while (j < t.length() && letter(t.charAt(j))) j++;
            boolean startOk = i > 0 ? t.charAt(i - 1) != '*' : r.has(NetRule.HOST_START | NetRule.URL_START);
            boolean endOk = j < t.length() ? t.charAt(j) != '*' : r.has(NetRule.URL_END);
            if (startOk && endOk && j - i > 1) {
                String w = t.substring(i, j);
                if (!w.equals("http") && !w.equals("https") && !w.equals("www") && !w.equals("com")) {
                    int h = wordHash(t, i, j), u = used[h & mask];
                    if (u < bestUse || u == bestUse && j - i > bestLength) { best = h; bestUse = u; bestLength = j - i; }
                }
            }
            i = j;
        }
        return best;
    }

    NetRule find(Request q) { return find(q, 0); }

    /** The first rule that matches and has the given flags, or null. */
    NetRule find(Request q, int flags) {
        for (int i = loose; i >= 0; i = next[i]) if ((rules[i].flags & flags) == flags && rules[i].matches(q)) return rules[i];
        String u = q.lower;
        for (int i = 0; i < u.length(); ) {
            if (!letter(u.charAt(i))) { i++; continue; }
            int j = i;
            while (j < u.length() && letter(u.charAt(j))) j++;
            if (j - i > 1) {
                int h = wordHash(u, i, j);
                for (int k = head[h & mask]; k >= 0; k = next[k])
                    if (word[k] == h && (rules[k].flags & flags) == flags && rules[k].matches(q)) return rules[k];
            }
            i = j;
        }
        return null;
    }

    /** Switches such as "no general hiding on this page". */
    int pageFlags(Request page) {
        int flags = 0;
        for (NetRule r : rules) {
            if ((r.flags & (NetRule.GENERIC_HIDE | NetRule.ELEM_HIDE)) == 0) continue;
            if (r.on.length > 0 && !Urls.anyIn(page.pageScopes, r.on)) continue;
            if (r.matchesText(page)) flags |= r.flags & (NetRule.GENERIC_HIDE | NetRule.ELEM_HIDE);
        }
        return flags;
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(rules.length);
        for (NetRule r : rules) {
            out.writeUTF(r.text);
            out.writeShort(r.flags);
            out.writeShort(r.types);
            writeSmall(out, r.on);
            writeSmall(out, r.notOn);
            writeSmall(out, r.except);
        }
    }

    static NetRules read(DataInput in, boolean allow) throws IOException {
        int n = in.readInt();
        java.util.ArrayList<NetRule> list = new java.util.ArrayList<>(n);
        for (int i = 0; i < n; i++) {
            NetRule r = new NetRule();
            r.allow = allow;
            r.text = in.readUTF();
            r.flags = in.readUnsignedShort();
            r.types = in.readUnsignedShort();
            r.on = readSmall(in);
            r.notOn = readSmall(in);
            r.except = readSmall(in);
            if (!r.has(NetRule.REGEX) || r.compile()) list.add(r);
        }
        return new NetRules(list);
    }

    private static final long[] NONE = new long[0];

    private static void writeSmall(DataOutput out, long[] v) throws IOException {
        out.writeShort(v.length);
        for (long x : v) out.writeLong(x);
    }

    private static long[] readSmall(DataInput in) throws IOException {
        int n = in.readUnsignedShort();
        if (n == 0) return NONE;
        long[] v = new long[n];
        for (int i = 0; i < n; i++) v[i] = in.readLong();
        return v;
    }
}
