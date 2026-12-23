package app.shoo;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.role.RoleManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import app.shoo.engine.Lists;
import java.io.IOException;
import java.text.DateFormat;
import java.text.NumberFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

public final class SettingsActivity extends Activity {
    private LinearLayout page;
    private TextView lists;
    private boolean updating;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        page = Ui.column(this);
        page.setPadding(Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 8), Ui.dp(this, 28));
        LinearLayout top = Ui.row(this);
        top.addView(Ui.button(this, R.drawable.ic_back, "Back", v -> finish()), Ui.at(Ui.dp(this, 48), Ui.dp(this, 48)));
        top.addView(Ui.text(this, "Settings", 24, R.color.ink, Ui.HEAVY), Ui.at(this, Ui.WRAP, Ui.WRAP, 8, 0, 0, 0));
        page.addView(top);

        title("Phone shield");
        item("Apps that skip the shield", "If an app stops working, let it through here.", this::pickApps);
        item("Recently blocked", "See what was blocked, and allow a name again.", this::recent);
        item("Always allowed names", "Names you allowed.", () -> remove("Always allowed names", Store.allowed(), name -> Store.setAllowed(name, false)));
        title("Browser");
        item("Use Shoo for all links", "Links you tap in other apps open here, without ads.", this::becomeBrowser);
        item("Sites where ads are allowed", "Sites you allowed with the shield button.", () -> remove("Sites where ads are allowed", Store.paused(), site -> Store.setPaused(site, false)));
        item("Clear browsing data", "Removes cookies and saved pages, and signs you out everywhere in Shoo.", this::clear);
        title("Filter lists");
        lists = item("Update now", "", this::update);
        showLists();
        title("About");
        TextView about = Ui.text(this, "Shoo " + BuildConfig.VERSION_NAME + "\n\nShoo collects nothing. Name requests go to your own network's server, or to Quad9 (9.9.9.9) when that one does not answer.\n\n"
                + "The filter lists are made by volunteers: EasyList (GPL 3 or CC BY-SA 3), uBlock Origin's uAssets (GPL 3) and HaGeZi's DNS Blocklists (GPL 3).", 14, R.color.ink_soft, null);
        about.setLineSpacing(0, 1.15f);
        about.setTextIsSelectable(true);
        page.addView(about, Ui.at(this, Ui.FILL, Ui.WRAP, 16, 4, 16, 0));

        ScrollView s = new ScrollView(this);
        s.addView(page);
        setContentView(s);
    }

    private void title(String t) { page.addView(Ui.text(this, t, 15, R.color.cobalt_text, Ui.MEDIUM), Ui.at(this, Ui.FILL, Ui.WRAP, 16, 24, 16, 4)); }

    private TextView item(String name, String what, Runnable tap) {
        LinearLayout l = Ui.column(this);
        int p = Ui.dp(this, 16);
        l.setPadding(p, Ui.dp(this, 11), p, Ui.dp(this, 11));
        l.setBackground(Ui.touch(this, null, 14));
        l.addView(Ui.text(this, name, 17, R.color.ink, null));
        TextView sub = Ui.text(this, what, 14, R.color.ink_soft, null);
        l.addView(sub);
        l.setOnClickListener(v -> tap.run());
        page.addView(l);
        return sub;
    }

    private void showLists() {
        Work.run(() -> {
            Lists l = Rules.get(this);
            String text = NumberFormat.getInstance().format(l.ruleCount()) + " rules from " + DateFormat.getDateInstance().format(new Date(l.made)) + ". They also update by themselves every two days on Wi-Fi.";
            Work.onMain(() -> lists.setText(text));
        });
    }

    private void update() {
        if (updating) return;
        updating = true;
        lists.setText("Downloading about 8 MB\u2026");
        Work.run(() -> {
            String problem = null;
            try { UpdateJob.update(this); } catch (IOException | RuntimeException e) { problem = "Update failed. Check the internet connection and try again."; Log.w(App.TAG, "update", e); }
            String message = problem;
            Work.onMain(() -> { updating = false; if (message == null) showLists(); else lists.setText(message); });
        });
    }

    private void pickApps() {
        Work.run(() -> {
            PackageManager pm = getPackageManager();
            Map<String, String> found = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
            for (ResolveInfo r : pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)) {
                String app = r.activityInfo.packageName;
                if (!app.equals(getPackageName())) found.put(r.loadLabel(pm) + "\u200b" + app, app);
            }
            Set<String> skip = Store.skipApps();
            List<String> apps = new ArrayList<>(found.values());
            CharSequence[] names = new CharSequence[apps.size()];
            boolean[] on = new boolean[apps.size()];
            int i = 0;
            for (Map.Entry<String, String> e : found.entrySet()) { names[i] = e.getKey().substring(0, e.getKey().lastIndexOf('\u200b')); on[i++] = skip.contains(e.getValue()); }
            Work.onMain(() -> {
                if (isFinishing()) return;
                new AlertDialog.Builder(this).setTitle("Apps that skip the shield")
                        .setMultiChoiceItems(names, on, (d, at, yes) -> { if (yes) skip.add(apps.get(at)); else skip.remove(apps.get(at)); })
                        .setPositiveButton("Save", (d, w) -> { Store.setSkipApps(skip); ShieldService.reload(this); })
                        .setNegativeButton("Cancel", null).show();
            });
        });
    }

    private void recent() {
        List<String> names = ShieldService.recent();
        if (names.isEmpty()) {
            message("Recently blocked", ShieldService.isOn() ? "Nothing yet. Open an app or game with ads and look again." : "Turn on the phone shield on the first screen. What it blocks shows up here.");
            return;
        }
        String[] all = names.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Tap a name to allow it").setItems(all, (d, at) -> {
            Store.setAllowed(all[at], true);
            Toast.makeText(this, all[at] + " is allowed now.", Toast.LENGTH_SHORT).show();
        }).setNegativeButton("Close", null).show();
    }

    private interface Remove { void item(String name); }

    private void remove(String title, Set<String> from, Remove how) {
        if (from.isEmpty()) { message(title, "This list is empty."); return; }
        String[] all = from.toArray(new String[0]);
        new AlertDialog.Builder(this).setTitle("Tap to remove").setItems(all, (d, at) -> {
            how.item(all[at]);
            Toast.makeText(this, all[at] + " is removed.", Toast.LENGTH_SHORT).show();
        }).setNegativeButton("Close", null).show();
    }

    private void message(String title, String text) { new AlertDialog.Builder(this).setTitle(title).setMessage(text).setPositiveButton("OK", null).show(); }

    private void becomeBrowser() {
        if (Build.VERSION.SDK_INT >= 29) {
            RoleManager r = getSystemService(RoleManager.class);
            if (r.isRoleHeld(RoleManager.ROLE_BROWSER)) { message("Use Shoo for all links", "Shoo already opens your links."); return; }
            if (r.isRoleAvailable(RoleManager.ROLE_BROWSER)) { startActivityForResult(r.createRequestRoleIntent(RoleManager.ROLE_BROWSER), 1); return; }
        }
        try { startActivity(new Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS)); }
        catch (ActivityNotFoundException e) { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
    }

    private void clear() {
        new AlertDialog.Builder(this).setTitle("Clear browsing data?").setMessage("You will be signed out of Facebook and other sites in Shoo.")
                .setPositiveButton("Clear", (d, w) -> {
                    CookieManager.getInstance().removeAllCookies(null);
                    WebStorage.getInstance().deleteAllData();
                    WebView v = new WebView(this);
                    v.clearCache(true);
                    v.destroy();
                    Toast.makeText(this, "Browsing data cleared.", Toast.LENGTH_SHORT).show();
                }).setNegativeButton("Cancel", null).show();
    }
}
