package app.shoo;

import android.os.Handler;
import android.os.Looper;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/** Background work, on threads that go away when idle. */
final class Work {
    private Work() {}
    private static final ThreadPoolExecutor POOL = new ThreadPoolExecutor(2, 2, 10, TimeUnit.SECONDS, new LinkedBlockingQueue<>());
    static { POOL.allowCoreThreadTimeOut(true); }
    static final Handler MAIN = new Handler(Looper.getMainLooper());

    static void run(Runnable r) { POOL.execute(r); }
    static void onMain(Runnable r) { MAIN.post(r); }
}
