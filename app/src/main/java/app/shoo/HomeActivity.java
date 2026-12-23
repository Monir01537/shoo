package app.shoo;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.net.VpnService;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;
import java.text.NumberFormat;

public final class HomeActivity extends Activity {
    private static final int ASK_SHIELD = 1;
    private Switch toggle, skipper;
    private TextView skipText;
    private TextView shieldTitle, shieldText, warning, old;
    private TagsView tags;
    private FrameLayout panel;
    private boolean setting;
    private Boolean shown;
    private final Runnable tick = new Runnable() {
        @Override public void run() { refresh(true); Work.MAIN.postDelayed(this, 1000); }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout page = Ui.column(this);
        int side = Ui.dp(this, 20);
        page.setPadding(side, Ui.dp(this, 12), side, Ui.dp(this, 28));

        LinearLayout top = Ui.row(this);
        top.addView(Ui.text(this, "Shoo", 32, R.color.ink, Ui.HEAVY), Ui.at(0, Ui.WRAP, 1));
        View gear = Ui.button(this, R.drawable.ic_gear, "Settings", v -> startActivity(new Intent(this, SettingsActivity.class)));
        LinearLayout.LayoutParams g = Ui.at(Ui.dp(this, 48), Ui.dp(this, 48));
        g.setMarginEnd(-Ui.dp(this, 12));
        top.addView(gear, g);
        page.addView(top);

        page.addView(searchBox(), Ui.at(this, Ui.FILL, Ui.dp(this, 54), 0, 12, 0, 0));
        page.addView(place(R.drawable.ic_play, "YouTube", "Videos and Shorts without ads", "https://m.youtube.com/"), Ui.at(this, Ui.FILL, Ui.WRAP, 0, 20, 0, 0));
        page.addView(place(R.drawable.ic_feed, "Facebook", "Sponsored posts and videos hidden", "https://m.facebook.com/"), Ui.at(this, Ui.FILL, Ui.WRAP, 0, 10, 0, 0));
        TextView tip = Ui.text(this, "In the YouTube or Facebook app, tap Share and pick Shoo to watch that video here.", 14, R.color.ink_soft, null);
        tip.setLineSpacing(0, 1.15f);
        page.addView(tip, Ui.at(this, Ui.FILL, Ui.WRAP, 4, 12, 4, 0));
        page.addView(skipRow(), Ui.at(this, Ui.FILL, Ui.WRAP, 0, 18, 0, 0));
        old = notice(v -> openWebViewPage());
        old.setText("Android\u2019s web component on this phone is old, and YouTube may stay blank. Tap here to update it in the Play Store.");
        page.addView(old, Ui.at(this, Ui.FILL, Ui.WRAP, 0, 12, 0, 0));
        page.addView(shieldPanel(), Ui.at(this, Ui.FILL, Ui.WRAP, 0, 28, 0, 0));

        warning = notice(v -> openNetworkSettings());
        page.addView(warning, Ui.at(this, Ui.FILL, Ui.WRAP, 0, 12, 0, 0));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.addView(page);
        setContentView(scroll);
    }

    private TextView notice(View.OnClickListener tap) {
        TextView t = Ui.text(this, "", 14, R.color.ink, null);
        t.setLineSpacing(0, 1.15f);
        GradientDrawable w = Ui.shape(this, R.color.surface, 14);
        w.setStroke(Ui.dp(this, 2), getColor(R.color.tag));
        t.setBackground(Ui.touch(this, w, 14));
        int pad = Ui.dp(this, 14);
        t.setPadding(pad, pad, pad, pad);
        t.setVisibility(View.GONE);
        t.setOnClickListener(tap);
        return t;
    }

    /** The version of the web component, or 0 when unknown. YouTube no longer supports very old ones. */
    private static int webVersion() {
        PackageInfo p = WebView.getCurrentWebViewPackage();
        if (p == null || p.versionName == null) return 0;
        try { return Integer.parseInt(p.versionName.split("\\.")[0]); } catch (NumberFormatException e) { return 0; }
    }

    private void openWebViewPage() {
        PackageInfo p = WebView.getCurrentWebViewPackage();
        String name = p == null ? "com.google.android.webview" : p.packageName;
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + name))); }
        catch (ActivityNotFoundException e) { BrowserActivity.open(this, "https://play.google.com/store/apps/details?id=" + name); }
    }

    private View searchBox() {
        EditText box = new EditText(this);
        box.setHint("Search or type a site");
        box.setHintTextColor(getColor(R.color.ink_soft));
        box.setTextColor(getColor(R.color.ink));
        box.setTextSize(17);
        box.setSingleLine(true);
        box.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        box.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        GradientDrawable back = Ui.shape(this, R.color.surface, 14);
        back.setStroke(Ui.dp(this, 1.5f), getColor(R.color.line));
        box.setBackground(back);
        box.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), 0);
        box.setOnEditorActionListener((v, action, key) -> {
            String s = v.getText().toString().trim();
            if (!s.isEmpty()) { BrowserActivity.open(this, Address.from(s)); v.setText(""); v.clearFocus(); }
            return true;
        });
        return box;
    }

    private View place(int icon, String name, String what, String url) {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.touch(this, Ui.shape(this, R.color.surface, 18), 18));
        int p = Ui.dp(this, 14);
        row.setPadding(p, p, p, p);
        View i = Ui.icon(this, icon, R.color.tag_ink, null);
        i.setBackground(Ui.shape(this, R.color.tag, 12));
        row.addView(i, Ui.at(Ui.dp(this, 52), Ui.dp(this, 52)));
        LinearLayout words = Ui.column(this);
        words.addView(Ui.text(this, name, 19, R.color.ink, Ui.MEDIUM));
        words.addView(Ui.text(this, what, 14, R.color.ink_soft, null));
        row.addView(words, Ui.at(this, Ui.FILL, Ui.WRAP, 14, 0, 0, 0));
        row.setOnClickListener(v -> BrowserActivity.open(this, url));
        return row;
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private View skipRow() {
        LinearLayout row = Ui.row(this);
        row.setBackground(Ui.touch(this, Ui.shape(this, R.color.surface, 18), 18));
        row.setPadding(Ui.dp(this, 16), Ui.dp(this, 12), Ui.dp(this, 12), Ui.dp(this, 12));
        LinearLayout words = Ui.column(this);
        words.addView(Ui.text(this, "Skip ads in the YouTube app", 17, R.color.ink, Ui.MEDIUM));
        skipText = Ui.text(this, "", 14, R.color.ink_soft, null);
        words.addView(skipText);
        row.addView(words, Ui.at(0, Ui.WRAP, 1));
        skipper = new Switch(this);
        int[][] states = {{android.R.attr.state_checked}, {}};
        skipper.setThumbTintList(new ColorStateList(states, new int[]{getColor(R.color.tag), getColor(R.color.off)}));
        skipper.setTrackTintList(new ColorStateList(states, new int[]{getColor(R.color.cobalt), getColor(R.color.off)}));
        skipper.setContentDescription("Skip ads in the YouTube app");
        skipper.setMinHeight(Ui.dp(this, 48));
        skipper.setMinWidth(Ui.dp(this, 56));
        skipper.setOnCheckedChangeListener((v, on) -> { if (!setting) skip(on); });
        row.addView(skipper);
        row.setOnClickListener(v -> skipper.toggle());
        return row;
    }

    private void skip(boolean on) {
        if (!on) { SkipService.turnOff(); Work.MAIN.postDelayed(() -> refresh(true), 300); return; }
        refresh(true); // It is only on once Android says so.
        new AlertDialog.Builder(this).setTitle("Let Shoo tap Skip for you")
                .setMessage("On the next screen, open \u201c" + getString(R.string.skipper) + "\u201d and turn it on. It may be under Installed or Downloaded services.\n\nAndroid will warn that Shoo can see and control your screen. It needs that to find the Skip button. Shoo only looks at the YouTube app, and nothing leaves your phone.")
                .setPositiveButton("Open settings", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)); }
                    catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
                })
                .setNegativeButton("Not now", null).show();
    }

    @SuppressLint("UseSwitchCompatOrMaterialCode")
    private View shieldPanel() {
        panel = new FrameLayout(this);
        panel.setClipToOutline(true);
        panel.setMinimumHeight(Ui.dp(this, 212));
        tags = new TagsView(this);
        panel.addView(tags, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        LinearLayout words = Ui.column(this);
        int p = Ui.dp(this, 20);
        words.setPadding(p, Ui.dp(this, 14), p, p);
        LinearLayout head = Ui.row(this);
        shieldTitle = Ui.text(this, "", 21, 0xffffffff, Ui.HEAVY);
        head.addView(shieldTitle, Ui.at(0, Ui.WRAP, 1));
        toggle = new Switch(this);
        int[][] states = {{android.R.attr.state_checked}, {}};
        toggle.setThumbTintList(new ColorStateList(states, new int[]{getColor(R.color.tag), 0xffffffff}));
        toggle.setTrackTintList(new ColorStateList(states, new int[]{0xffffffff, 0xccffffff}));
        toggle.setContentDescription("Phone shield");
        toggle.setMinHeight(Ui.dp(this, 48));
        toggle.setMinWidth(Ui.dp(this, 56));
        toggle.setOnCheckedChangeListener((v, on) -> { if (!setting) turn(on); });
        head.addView(toggle);
        words.addView(head);
        shieldText = Ui.text(this, "", 15, 0xffffffff, null);
        shieldText.setLineSpacing(0, 1.15f);
        words.addView(shieldText, Ui.at(this, Ui.FILL, Ui.WRAP, 0, 4, 40, 0));
        panel.addView(words, new FrameLayout.LayoutParams(Ui.FILL, Ui.WRAP, Gravity.TOP));
        panel.setOnClickListener(v -> toggle.toggle());
        return panel;
    }

    private void turn(boolean on) {
        if (!on) { ShieldService.stop(this); Work.MAIN.postDelayed(() -> refresh(true), 150); return; }
        try {
            Intent ask = VpnService.prepare(this);
            if (ask != null) startActivityForResult(ask, ASK_SHIELD); else begin();
        } catch (ActivityNotFoundException | IllegalStateException e) {
            Toast.makeText(this, "This phone does not allow a shield.", Toast.LENGTH_LONG).show();
            refresh(false);
        }
    }

    private void begin() {
        ShieldService.start(this);
        Work.MAIN.postDelayed(() -> refresh(true), 250);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != ASK_SHIELD) return;
        if (result == RESULT_OK) begin();
        else {
            Toast.makeText(this, "Android needs your OK for the shield. If another VPN is always on, turn that off first.", Toast.LENGTH_LONG).show();
            refresh(false);
        }
    }

    private void refresh(boolean animate) {
        boolean on = ShieldService.isOn();
        if (shown == null || shown != on) {
            tags.set(on, animate && shown != null);
            panel.setBackground(Ui.touch(this, Ui.shape(this, on ? R.color.cobalt : R.color.off, 22), 22));
            shieldTitle.setText(on ? "Phone shield is on" : "Phone shield is off");
            shown = on;
        }
        setting = true;
        toggle.setChecked(on);
        boolean skips = SkipService.isOn();
        skipper.setChecked(skips);
        setting = false;
        int n = Store.skippedToday();
        put(skipText, !skips ? "Taps Skip for you and mutes the ad" : n == 0 ? "On. Ads are muted and skipped." : NumberFormat.getInstance().format(n) + (n == 1 ? " ad" : " ads") + " skipped today");
        put(shieldText, on
                ? NumberFormat.getInstance().format(Store.blockedToday()) + " ads and trackers blocked today.\n\nIt works in most apps and games. YouTube\u2019s own app sends its ads another way, so use the switch above for that."
                : "Turn it on to block ads in other apps and games.");
        String dns = ShieldService.privateDns;
        boolean around = on && dns != null;
        if (around != (warning.getVisibility() == View.VISIBLE)) warning.setVisibility(around ? View.VISIBLE : View.GONE);
        if (around) put(warning, "Android sends requests to " + dns + " instead of the shield. Tap here, open Private DNS and choose Off or Automatic.");
    }

    /** Only touches the screen when the words really change, so that the phone can rest. */
    private static void put(TextView t, String words) { if (!words.contentEquals(t.getText())) t.setText(words); }

    private void openNetworkSettings() {
        try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    @Override protected void onResume() {
        super.onResume();
        refresh(false);
        int web = webVersion();
        old.setVisibility(web > 0 && web < 100 ? View.VISIBLE : View.GONE);
        Work.MAIN.postDelayed(tick, 1000);
        // The person wants it on, but the system ended it.
        if (Store.shieldOn() && !ShieldService.isOn() && VpnService.prepare(this) == null) begin();
    }

    @Override protected void onPause() { super.onPause(); Work.MAIN.removeCallbacks(tick); Store.save(); }
}
