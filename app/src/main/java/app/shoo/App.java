package app.shoo;

import android.app.Application;
import android.app.NotificationChannel;
import android.app.NotificationManager;

public final class App extends Application {
    static final String TAG = "Shoo";
    static final String CHANNEL = "shield";

    @Override public void onCreate() {
        super.onCreate();
        Store.open(this);
        NotificationChannel c = new NotificationChannel(CHANNEL, getString(R.string.shield), NotificationManager.IMPORTANCE_MIN);
        c.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(c);
        Work.run(() -> Rules.get(this));
        UpdateJob.plan(this);
    }
}
