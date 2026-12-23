package app.shoo;

import android.content.Context;
import android.util.Log;
import app.shoo.engine.Lists;
import java.io.BufferedInputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;

/** The current filter lists: the ones that came with the app, or a newer download. */
final class Rules {
    private Rules() {}
    private static volatile Lists current;

    static File file(Context c) { return new File(c.getFilesDir(), "shoo.bin"); }

    /** Waits for the first load, so call it away from the main thread. */
    static Lists get(Context c) {
        Lists l = current;
        if (l != null) return l;
        synchronized (Rules.class) {
            if (current == null) current = load(c.getApplicationContext());
            return current;
        }
    }

    static Lists ifReady() { return current; }
    static void use(Lists l) { current = l; }

    private static Lists load(Context c) {
        long start = System.currentTimeMillis();
        File own = file(c);
        try {
            long bundled;
            try (DataInputStream in = new DataInputStream(c.getAssets().open("shoo.bin"))) { in.readInt(); bundled = in.readLong(); }
            if (own.exists()) {
                try (DataInputStream in = open(new FileInputStream(own))) {
                    Lists l = Lists.read(in);
                    if (l.made > bundled) return l;
                } catch (IOException | RuntimeException e) { Log.w(App.TAG, "Downloaded list is unreadable, using the built-in one", e); }
                own.delete();
            }
            try (DataInputStream in = open(c.getAssets().open("shoo.bin"))) {
                Lists l = Lists.read(in);
                Log.i(App.TAG, "lists ready: " + l.ruleCount() + " rules in " + (System.currentTimeMillis() - start) + " ms");
                return l;
            }
        } catch (IOException e) { throw new IllegalStateException("built-in list is missing", e); }
    }

    private static DataInputStream open(InputStream in) { return new DataInputStream(new BufferedInputStream(in, 1 << 16)); }
}
