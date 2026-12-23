package app.shoo.engine;

import java.io.DataInput;
import java.io.DataOutput;
import java.io.IOException;
import java.util.Arrays;

/** A set of domains. A listed domain also covers everything below it. */
public final class DomainSet {
    public static final DomainSet EMPTY = new DomainSet(new long[0]);
    private final long[] sorted;

    private DomainSet(long[] sorted) { this.sorted = sorted; }

    public static DomainSet of(Iterable<String> domains, int expected) {
        long[] all = new long[Math.max(16, expected)];
        int n = 0;
        for (String d : domains) {
            if (n == all.length) all = Arrays.copyOf(all, n * 2);
            all[n++] = Hash.of(d);
        }
        Arrays.sort(all, 0, n);
        int kept = 0;
        for (int i = 0; i < n; i++) if (i == 0 || all[i] != all[i - 1]) all[kept++] = all[i];
        return new DomainSet(Arrays.copyOf(all, kept));
    }

    public int size() { return sorted.length; }

    public boolean covers(String host) {
        if (sorted.length == 0) return false;
        int end = host.length();
        for (int at = 0; at >= 0 && at < end; ) {
            if (Arrays.binarySearch(sorted, Hash.of(host, at, end)) >= 0) return true;
            int dot = host.indexOf('.', at);
            at = dot < 0 ? -1 : dot + 1;
        }
        return false;
    }

    void write(DataOutput out) throws IOException {
        out.writeInt(sorted.length);
        for (long v : sorted) out.writeLong(v);
    }

    static DomainSet read(DataInput in) throws IOException { return new DomainSet(readLongs(in)); }

    static long[] readLongs(DataInput in) throws IOException {
        int n = in.readInt();
        long[] v = new long[n];
        byte[] chunk = new byte[8 * 4096];
        for (int i = 0; i < n; ) {
            int count = Math.min(4096, n - i);
            in.readFully(chunk, 0, count * 8);
            for (int k = 0; k < count; k++, i++) {
                int p = k * 8;
                v[i] = ((long) (chunk[p] & 255) << 56) | ((long) (chunk[p + 1] & 255) << 48)
                        | ((long) (chunk[p + 2] & 255) << 40) | ((long) (chunk[p + 3] & 255) << 32)
                        | ((long) (chunk[p + 4] & 255) << 24) | ((chunk[p + 5] & 255) << 16)
                        | ((chunk[p + 6] & 255) << 8) | (chunk[p + 7] & 255);
            }
        }
        return v;
    }
}
