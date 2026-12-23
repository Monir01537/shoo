package app.shoo.engine;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** Which parts of a page to hide. Text stays packed as bytes until a page needs it. */
final class HideRules {
    /** Site hash to a list of selectors. */
    static final class Table {
        final long[] site;
        final int[] selector;
        Table(long[] site, int[] selector) { this.site = site; this.selector = selector; }

        void collect(long[] scopes, Set<Integer> into) {
            for (long s : scopes) {
                int i = Arrays.binarySearch(site, s);
                if (i < 0) continue;
                while (i > 0 && site[i - 1] == s) i--;
                for (; i < site.length && site[i] == s; i++) into.add(selector[i]);
            }
        }

        void write(DataOutput out) throws IOException {
            out.writeInt(site.length);
            for (long s : site) out.writeLong(s);
            for (int s : selector) out.writeInt(s);
        }

        static Table read(DataInput in) throws IOException {
            long[] site = DomainSet.readLongs(in);
            int[] sel = new int[site.length];
            for (int i = 0; i < sel.length; i++) sel[i] = in.readInt();
            return new Table(site, sel);
        }
    }

    final long[] simpleNames;  // Hashes of ".ad-box" and "#ad_top" that are hidden on every site.
    final String everywhere;   // The more complex selectors for every site, as ready CSS.
    final byte[] pool;         // All selectors that belong to certain sites.
    final int[] offset;
    final Table hide, keep;

    HideRules(long[] simpleNames, String everywhere, byte[] pool, int[] offset, Table hide, Table keep) {
        this.simpleNames = simpleNames;
        this.everywhere = everywhere;
        this.pool = pool;
        this.offset = offset;
        this.hide = hide;
        this.keep = keep;
    }

    static final String OFF = "{display:none!important}\n";

    private String selector(int i) {
        return new String(pool, offset[i], offset[i + 1] - offset[i], StandardCharsets.UTF_8);
    }

    Set<String> kept(long[] scopes) {
        Set<Integer> ids = new HashSet<>();
        keep.collect(scopes, ids);
        Set<String> out = new HashSet<>();
        for (int i : ids) out.add(selector(i));
        return out;
    }

    String siteCss(long[] scopes) {
        Set<Integer> ids = new HashSet<>();
        hide.collect(scopes, ids);
        if (ids.isEmpty()) return "";
        Set<String> kept = kept(scopes);
        StringBuilder css = new StringBuilder();
        for (int i : ids) {
            String s = selector(i);
            // One rule each, so that a selector an old WebView does not know cannot spoil the others.
            if (!kept.contains(s)) css.append(s).append(OFF);
        }
        return css.toString();
    }

    boolean hidesName(String name) { return Arrays.binarySearch(simpleNames, Hash.of(name)) >= 0; }

    void write(DataOutput out) throws IOException {
        out.writeInt(simpleNames.length);
        for (long s : simpleNames) out.writeLong(s);
        byte[] e = everywhere.getBytes(StandardCharsets.UTF_8);
        out.writeInt(e.length);
        out.write(e);
        out.writeInt(pool.length);
        out.write(pool);
        out.writeInt(offset.length);
        for (int o : offset) out.writeInt(o);
        hide.write(out);
        keep.write(out);
    }

    static HideRules read(DataInput in) throws IOException {
        long[] names = DomainSet.readLongs(in);
        byte[] e = new byte[in.readInt()];
        in.readFully(e);
        byte[] pool = new byte[in.readInt()];
        in.readFully(pool);
        int[] offset = new int[in.readInt()];
        for (int i = 0; i < offset.length; i++) offset[i] = in.readInt();
        return new HideRules(names, new String(e, StandardCharsets.UTF_8), pool, offset, Table.read(in), Table.read(in));
    }
}
