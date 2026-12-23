package app.shoo.engine;

/** 64-bit text hash. Lists are kept as hashes, so 200,000 domains need only 1.6 MB of memory. */
public final class Hash {
    private Hash() {}

    public static long of(CharSequence s) { return of(s, 0, s.length()); }

    public static long of(CharSequence s, int from, int to) {
        long h = 0xcbf29ce484222325L;
        for (int i = from; i < to; i++) h = (h ^ s.charAt(i)) * 0x100000001b3L;
        h ^= h >>> 32;
        h *= 0x9E3779B97F4A7C15L;
        return h ^ (h >>> 29);
    }
}
