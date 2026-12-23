package app.shoo;

import android.content.Context;
import android.content.SharedPreferences;
import java.util.HashSet;
import java.util.Set;
import java.util.TreeSet;

/** The person's choices and the counters. */
final class Store {
    private Store() {}
    private static SharedPreferences p;
    private static volatile Set<String> allowed = new HashSet<>(), paused = new HashSet<>();
    private static long day;
    private static int today, skipped;
    private static boolean unsaved;

    static void open(Context c) {
        p = c.getSharedPreferences("shoo", Context.MODE_PRIVATE);
        allowed = new HashSet<>(p.getStringSet("allowed", new HashSet<>()));
        paused = new HashSet<>(p.getStringSet("paused", new HashSet<>()));
        day = p.getLong("day", 0);
        today = p.getInt("today", 0);
        skipped = p.getInt("skipped", 0);
    }

    static boolean shieldOn() { return p.getBoolean("shield", false); }
    static void setShieldOn(boolean on) { p.edit().putBoolean("shield", on).apply(); }

    /** True while Shoo itself has the sound off, so that it always comes back. */
    static boolean muted() { return p.getBoolean("muted", false); }
    static void setMuted(boolean yes) { p.edit().putBoolean("muted", yes).commit(); }

    /** Apps that go around the shield. */
    static Set<String> skipApps() { return new TreeSet<>(p.getStringSet("skip", new HashSet<>())); }
    static void setSkipApps(Set<String> apps) { p.edit().putStringSet("skip", new HashSet<>(apps)).apply(); }

    /** Names the person allowed, with everything below them. */
    static boolean isAllowed(String host) { return under(allowed, host); }
    static Set<String> allowed() { return new TreeSet<>(allowed); }
    static void setAllowed(String host, boolean yes) { allowed = change("allowed", allowed, host, yes); }

    /** Sites in the browser where ads may show. */
    static boolean isPaused(String host) { return under(paused, host); }
    static Set<String> paused() { return new TreeSet<>(paused); }
    static void setPaused(String site, boolean yes) { paused = change("paused", paused, site, yes); }

    private static Set<String> change(String key, Set<String> old, String item, boolean add) {
        Set<String> next = new HashSet<>(old);
        if (add) next.add(item); else next.remove(item);
        p.edit().putStringSet(key, next).apply();
        return next;
    }

    private static boolean under(Set<String> set, String host) {
        if (set.isEmpty()) return false;
        for (int at = 0; at >= 0; ) {
            if (set.contains(host.substring(at))) return true;
            int dot = host.indexOf('.', at);
            at = dot < 0 ? -1 : dot + 1;
        }
        return false;
    }

    private static long dayNow() {
        long now = System.currentTimeMillis();
        return (now + java.util.TimeZone.getDefault().getOffset(now)) / 86_400_000L;
    }

    private static void newDay() {
        long d = dayNow();
        if (d == day) return;
        day = d;
        today = skipped = 0;
    }

    static synchronized void countBlocked() { newDay(); today++; unsaved = true; }
    static synchronized int blockedToday() { newDay(); return today; }

    /** Ads skipped in the YouTube app. */
    static synchronized void countSkipped() { newDay(); skipped++; unsaved = true; save(); }
    static synchronized int skippedToday() { newDay(); return skipped; }

    static synchronized void save() {
        if (!unsaved) return;
        unsaved = false;
        p.edit().putLong("day", day).putInt("today", today).putInt("skipped", skipped).apply();
    }
}
