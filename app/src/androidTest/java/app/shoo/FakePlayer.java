package app.shoo;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;
import android.widget.TextView;

/** A stand-in for the YouTube app's player. It runs as its own app, like the real one. */
public final class FakePlayer extends Activity {
    private final Handler later = new Handler(Looper.getMainLooper());
    private FrameLayout root;
    private TextView state;

    @Override protected void onCreate(Bundle b) { super.onCreate(b); play(getIntent()); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); play(i); }

    private TextView add(String text, int gravity, int bottom) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(18);
        t.setPadding(40, 30, 40, 30);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-2, -2, gravity);
        p.bottomMargin = bottom;
        root.addView(t, p);
        return t;
    }

    private void play(Intent i) {
        later.removeCallbacksAndMessages(null);
        root = new FrameLayout(this);
        setContentView(root);
        state = add("", Gravity.CENTER, 0);
        String mode = i.getStringExtra("mode");
        if ("names".equals(mode)) ad(true, 1);
        else if ("words".equals(mode)) ad(false, 1);
        else if ("timer".equals(mode)) {
            // An ad without a Skip button, which ends by itself.
            state.setText("AD PLAYING");
            TextView t = add("Ad \u00b7 0:04", Gravity.BOTTOM | Gravity.START, 200);
            t.setId(app.shoo.test.R.id.ad_progress_text);
            later.postDelayed(() -> { root.removeView(t); state.setText("VIDEO PLAYING"); }, 4000);
        } else {
            // A normal page with words that look a little like an ad.
            state.setText("NORMAL PAGE");
            add("Sponsored", Gravity.TOP | Gravity.START, 0);
            TextView skip = add("Skip", Gravity.BOTTOM | Gravity.END, 200);
            skip.setOnClickListener(v -> state.setText("WRONG TAP"));
            tick(0);
        }
    }

    private void tick(int n) {
        setTitle("t" + n);
        state.setContentDescription("NORMAL PAGE " + n);
        if (n < 40) later.postDelayed(() -> tick(n + 1), 150);
    }

    private void ad(boolean names, int number) {
        state.setText("AD PLAYING");
        TextView timer = add(names ? "0:15" : "Sponsored " + number + " of 2 \u00b7 0:15", Gravity.BOTTOM | Gravity.START, 200);
        if (names) timer.setId(app.shoo.test.R.id.ad_progress_text);
        later.postDelayed(() -> {
            TextView skip = add(names ? "" : "Skip", Gravity.BOTTOM | Gravity.END, 200);
            if (names) { skip.setId(app.shoo.test.R.id.skip_ad_button); skip.setMinWidth(200); }
            Runnable over = () -> {
                root.removeView(timer);
                root.removeView(skip);
                if (!names && number == 1) ad(false, 2); else state.setText("VIDEO PLAYING");
            };
            if (names) skip.setOnClickListener(v -> over.run());
            // The second kind only answers a finger, not a request from another app.
            else skip.setOnTouchListener((v, e) -> { if (e.getAction() == MotionEvent.ACTION_UP) over.run(); return true; });
        }, 1500);
    }
}
