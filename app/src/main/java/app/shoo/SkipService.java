package app.shoo;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import app.shoo.engine.AdSigns;
import java.util.ArrayDeque;
import java.util.List;

/**
 * Taps "Skip" and mutes the sound while an ad plays in the official YouTube app.
 * Android only sends it news from that app, and it looks at no other app's window. Nothing is stored or sent.
 */
public final class SkipService extends AccessibilityService {
    static final String YOUTUBE = "com.google.android.youtube";
    private static final String TEST = BuildConfig.APPLICATION_ID + ".test"; // The stand-in player of the automatic tests.
    private static final int IDLE_GAP = 500, AD_GAP = 200, SETTLE = 350, MOST_NODES = 500;
    private static final long LONGEST_MUTE = 240_000;

    private static volatile SkipService active;
    private AudioManager audio;
    private boolean planned, inAd, tooLong;
    private long lastLook, adStart, lastSeen, lastTap;
    private int taps;
    private final Runnable look = this::look;

    static boolean isOn() { return active != null; }

    static void turnOff() {
        SkipService s = active;
        if (s != null) s.disableSelf();
    }

    @Override protected void onServiceConnected() {
        audio = getSystemService(AudioManager.class);
        if (BuildConfig.DEBUG) {
            AccessibilityServiceInfo i = getServiceInfo();
            i.packageNames = new String[]{YOUTUBE, TEST};
            setServiceInfo(i);
        }
        if (Store.muted()) sound(true); // Shoo was stopped in the middle of an ad.
        active = this;
        Log.i(App.TAG, "skipper on");
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) { plan(inAd ? AD_GAP : IDLE_GAP); }
    @Override public void onInterrupt() {}

    @Override public boolean onUnbind(android.content.Intent i) { end(); return super.onUnbind(i); }
    @Override public void onDestroy() { end(); super.onDestroy(); }

    private void end() {
        Work.MAIN.removeCallbacks(look);
        if (inAd) { inAd = false; sound(true); }
        if (active == this) { active = null; Log.i(App.TAG, "skipper off"); }
    }

    private void plan(long gap) {
        if (planned) return;
        planned = true;
        Work.MAIN.postDelayed(look, Math.max(0, lastLook + gap - SystemClock.uptimeMillis()));
    }

    private void look() {
        planned = false;
        long now = lastLook = SystemClock.uptimeMillis();
        Seen seen = new Seen();
        try { scan(seen); } catch (RuntimeException e) { Log.w(App.TAG, "The screen changed while looking: " + e); }
        if (seen.ad) {
            lastSeen = now;
            if (!inAd) {
                inAd = true;
                tooLong = false;
                adStart = now;
                taps = 0;
                sound(false);
                Log.i(App.TAG, "ad started");
            } else if (!tooLong && now - adStart > LONGEST_MUTE) {
                tooLong = true; // No ad lasts this long. Rather a loud ad than a silent phone.
                sound(true);
            }
        }
        if (seen.skip != null && now - lastTap > 450) { lastTap = now; tap(seen.skip); }
        else if (seen.panel != null && now - lastTap > 3000) { lastTap = now; seen.panel.performAction(AccessibilityNodeInfo.ACTION_CLICK); }
        if (!seen.ad && inAd && now - lastSeen >= SETTLE) {
            inAd = false;
            sound(true);
            if (taps > 0) Store.countSkipped();
            Log.i(App.TAG, "ad over after " + (now - adStart) + " ms, taps " + taps);
        }
        if (inAd) plan(AD_GAP);
    }

    private static final class Seen { boolean ad; AccessibilityNodeInfo skip, bareSkip, panel; int nodes; }

    private static boolean isPlayerApp(AccessibilityNodeInfo root) {
        CharSequence p = root == null ? null : root.getPackageName();
        return p != null && (YOUTUBE.contentEquals(p) || BuildConfig.DEBUG && TEST.contentEquals(p));
    }

    private void scan(Seen s) {
        List<AccessibilityWindowInfo> all = getWindows();
        boolean any = false;
        for (AccessibilityWindowInfo w : all) {
            if (w.getType() != AccessibilityWindowInfo.TYPE_APPLICATION) continue;
            AccessibilityNodeInfo root = w.getRoot();
            if (isPlayerApp(root)) { any = true; scan(root, s); }
        }
        if (!any) {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (isPlayerApp(root)) scan(root, s);
        }
        if (s.skip == null && s.ad) s.skip = s.bareSkip;
        if (s.skip != null) s.ad = true;
    }

    private void scan(AccessibilityNodeInfo root, Seen s) {
        // The names first: that is quick, and exact.
        String app = root.getPackageName() + ":id/";
        for (String id : AdSigns.TIMER_IDS) if (firstVisible(root, app + id) != null) s.ad = true;
        for (String id : AdSigns.SKIP_IDS) if (s.skip == null) s.skip = firstVisible(root, app + id);
        if (s.skip != null) return;
        // Then the words, because names change between versions. Lists are left out: they hold the feed, not the player.
        ArrayDeque<AccessibilityNodeInfo> open = new ArrayDeque<>();
        open.add(root);
        while (!open.isEmpty() && s.nodes++ < MOST_NODES) {
            AccessibilityNodeInfo n = open.poll();
            if (!n.isVisibleToUser()) continue;
            String id = n.getViewIdResourceName();
            CharSequence text = n.getText(), label = n.getContentDescription();
            if (AdSigns.isTimerId(id) || AdSigns.saysAdIsPlaying(text) || AdSigns.saysAdIsPlaying(label)) s.ad = true;
            if (AdSigns.isSkipId(id) || AdSigns.saysSkipAd(text) || AdSigns.saysSkipAd(label)) { s.skip = n; return; }
            if (s.panel == null && AdSigns.saysClosePanel(label)) s.panel = n;
            if (s.bareSkip == null && (AdSigns.saysSkip(text) || AdSigns.saysSkip(label))) s.bareSkip = n;
            CharSequence kind = n.getClassName();
            if (kind != null && kind.toString().endsWith("RecyclerView")) continue;
            for (int i = 0; i < n.getChildCount(); i++) {
                AccessibilityNodeInfo c = n.getChild(i);
                if (c != null) open.add(c);
            }
        }
    }

    private static AccessibilityNodeInfo firstVisible(AccessibilityNodeInfo root, String id) {
        for (AccessibilityNodeInfo n : root.findAccessibilityNodeInfosByViewId(id)) if (n.isVisibleToUser()) return n;
        return null;
    }

    /** First asks the button to act. If it does not, touches it, like a finger would. */
    private void tap(AccessibilityNodeInfo button) {
        boolean ask = taps++ % 2 == 0;
        if (ask) {
            AccessibilityNodeInfo n = button;
            for (int up = 0; n != null && up < 5; up++, n = n.getParent())
                if (n.isClickable() && n.isEnabled()) { if (n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return; break; }
        }
        if (!button.refresh() || !button.isVisibleToUser()) return;
        Rect r = new Rect();
        button.getBoundsInScreen(r);
        if (r.width() < 4 || r.height() < 4 || r.left < 0 || r.top < 0) return;
        Path p = new Path();
        p.moveTo(r.exactCenterX(), r.exactCenterY());
        dispatchGesture(new GestureDescription.Builder().addStroke(new GestureDescription.StrokeDescription(p, 0, 60)).build(), null, null);
    }

    /** Leaves the sound alone when the person had muted it before the ad. */
    private void sound(boolean on) {
        if (on) {
            if (!Store.muted()) return;
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_UNMUTE, 0);
            Store.setMuted(false);
        } else if (!audio.isStreamMute(AudioManager.STREAM_MUSIC)) {
            Store.setMuted(true);
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_MUTE, 0);
        }
    }
}
