package app.shoo;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ServiceWorkerClient;
import android.webkit.ServiceWorkerController;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import androidx.webkit.ScriptHandler;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;
import app.shoo.engine.Urls;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

@SuppressLint("SetJavaScriptEnabled")
public final class BrowserActivity extends Activity {
    private static final int PICK_FILE = 1;
    private static final Set<String> VIDEO_SITES = new HashSet<>(Arrays.asList("youtube.com", "youtube-nocookie.com", "youtubekids.com"));
    /** Sign-in windows must stay connected to the page that opened them. */
    private static final Set<String> SIGN_IN = new HashSet<>(Arrays.asList("accounts.google.com", "appleid.apple.com", "login.microsoftonline.com", "login.live.com", "www.facebook.com", "m.facebook.com"));

    private FrameLayout root;
    private LinearLayout page;
    WebView web;
    PageGuard guard;
    private EditText address;
    private TextView count, notice;
    private ProgressBar progress;
    private View full;
    private WebChromeClient.CustomViewCallback fullDone;
    private WebView popup;
    private ValueCallback<Uri[]> picking;
    private final List<ScriptHandler> handlers = new ArrayList<>();
    private boolean early; // This WebView can run scripts before the page does.
    private String guardScript, videoScript, feedScript;
    private String current = "";

    static void open(Context c, String url) {
        c.startActivity(new Intent(c, BrowserActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)));
    }

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        guard = new PageGuard(this);
        String bridge = "s" + Long.toString(new Random().nextLong() & Long.MAX_VALUE, 36);
        guardScript = guard.script("guard.js").replace("BRIDGE", bridge);
        videoScript = guard.script("youtube.js");
        feedScript = guard.script("facebook.js");
        early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);

        root = new FrameLayout(this);
        page = Ui.column(this);
        web = newWeb(bridge);
        page.addView(web, Ui.at(Ui.FILL, 0, 1));
        page.addView(noticeBar(), Ui.at(Ui.FILL, Ui.WRAP));
        page.addView(bar(), Ui.at(Ui.FILL, Ui.WRAP));
        root.addView(page, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
        setContentView(root);
        ServiceWorkerController.getInstance().setServiceWorkerClient(new ServiceWorkerClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebResourceRequest r) { return guard.answer(r); }
        });
        if (state != null && web.restoreState(state) != null) return;
        take(getIntent());
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); take(i); }

    private void take(Intent i) {
        String url = null;
        if (Intent.ACTION_SEND.equals(i.getAction())) url = Address.linkIn(i.getStringExtra(Intent.EXTRA_TEXT));
        else if (i.getData() != null) url = Address.tidy(i.getData().toString());
        if (url != null && url.startsWith("http")) { load(url); return; }
        if (Intent.ACTION_SEND.equals(i.getAction())) Toast.makeText(this, "There is no link in what you shared.", Toast.LENGTH_LONG).show();
        if (web.getUrl() == null) { startActivity(new Intent(this, HomeActivity.class)); finish(); }
    }

    private void load(String url) { leaveFull(); closePopup(); web.loadUrl(url); web.requestFocus(); }

    @SuppressLint({"JavascriptInterface", "AddJavascriptInterface"})
    private WebView newWeb(String bridge) {
        WebView w = new WebView(this);
        WebSettings s = w.getSettings();
        basics(s);
        s.setSupportMultipleWindows(true);
        s.setJavaScriptCanOpenWindowsAutomatically(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        w.setBackgroundColor(getColor(R.color.surface));
        w.addJavascriptInterface(guard, bridge);
        w.setWebViewClient(new Client());
        w.setWebChromeClient(new Chrome());
        w.setDownloadListener((url, agent, disposition, mime, length) -> openElsewhere(url));
        CookieManager.getInstance().setAcceptThirdPartyCookies(w, false);
        if (early) WebViewCompat.addDocumentStartJavaScript(w, guardScript, Collections.singleton("*"));
        return w;
    }

    private void basics(WebSettings s) {
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        // Shoo is a browser, so it uses a browser's name instead of an embedded view's.
        s.setUserAgentString(s.getUserAgentString().replace("; wv)", ")").replaceFirst(" Version/\\d+\\.\\d+", ""));
    }

    /** The YouTube and Facebook scripts are only added on their own sites, and not where the person allows ads. */
    private void placeSiteScripts() {
        if (!early) return;
        for (ScriptHandler h : handlers) h.remove();
        handlers.clear();
        if (!Store.isPaused("youtube.com")) handlers.add(WebViewCompat.addDocumentStartJavaScript(web, videoScript, new HashSet<>(Arrays.asList(
                "https://youtube.com", "https://*.youtube.com", "https://www.youtube-nocookie.com", "https://*.youtubekids.com"))));
        if (!Store.isPaused("facebook.com")) handlers.add(WebViewCompat.addDocumentStartJavaScript(web, feedScript, new HashSet<>(Arrays.asList(
                "https://facebook.com", "https://*.facebook.com"))));
    }

    /** For an old WebView: run the scripts as soon as the page starts. */
    private void injectLate(WebView w, String url) {
        if (early || guard.isPaused()) return;
        String site = Urls.site(Urls.host(url));
        if (VIDEO_SITES.contains(site)) w.evaluateJavascript(videoScript, null);
        if (site.equals("facebook.com")) w.evaluateJavascript(feedScript, null);
        w.evaluateJavascript(guardScript, null);
    }

    // --- Screen

    private View bar() {
        LinearLayout box = Ui.column(this);
        box.setBackgroundColor(getColor(R.color.paper));
        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        box.addView(progress, Ui.at(Ui.FILL, Ui.dp(this, 3)));
        LinearLayout row = Ui.row(this);
        row.setPadding(Ui.dp(this, 4), Ui.dp(this, 3), Ui.dp(this, 4), Ui.dp(this, 5));
        int size = Ui.dp(this, 48);
        row.addView(Ui.button(this, R.drawable.ic_back, "Back", v -> goBack()), Ui.at(size, size));
        row.addView(addressBox(), Ui.at(0, Ui.dp(this, 44), 1));

        FrameLayout shield = new FrameLayout(this);
        shield.addView(Ui.icon(this, R.drawable.ic_shield, R.color.cobalt_text, null), new FrameLayout.LayoutParams(size, size));
        count = Ui.text(this, "", 11, R.color.tag_ink, Ui.HEAVY);
        count.setBackground(Ui.shape(this, R.color.tag, 8));
        count.setPadding(Ui.dp(this, 5), 0, Ui.dp(this, 5), Ui.dp(this, 1));
        count.setVisibility(View.GONE);
        FrameLayout.LayoutParams c = new FrameLayout.LayoutParams(Ui.WRAP, Ui.WRAP, Gravity.TOP | Gravity.END);
        c.setMargins(0, Ui.dp(this, 6), 0, 0);
        shield.addView(count, c);
        shield.setBackground(Ui.touch(this, null, 24));
        shield.setContentDescription("Ad blocking on this site");
        shield.setOnClickListener(v -> askPause());
        row.addView(shield, Ui.at(size, size));
        View more = Ui.button(this, R.drawable.ic_more, "More", this::menu);
        row.addView(more, Ui.at(Ui.dp(this, 40), size));
        box.addView(row);
        return box;
    }

    private View addressBox() {
        address = new EditText(this);
        address.setSingleLine(true);
        address.setTextSize(15);
        address.setTextColor(getColor(R.color.ink));
        address.setHintTextColor(getColor(R.color.ink_soft));
        address.setHint("Search or type a site");
        address.setGravity(Gravity.CENTER_VERTICAL);
        address.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        address.setImeOptions(EditorInfo.IME_ACTION_GO | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        address.setSelectAllOnFocus(true);
        GradientDrawable back = Ui.shape(this, R.color.surface, 12);
        back.setStroke(Ui.dp(this, 1), getColor(R.color.line));
        address.setBackground(back);
        address.setPadding(Ui.dp(this, 14), 0, Ui.dp(this, 14), 0);
        address.setOnFocusChangeListener((v, has) -> address.setText(has ? current : Urls.host(current).replaceFirst("^www\\.", "")));
        address.setOnEditorActionListener((v, action, key) -> {
            String s = v.getText().toString().trim();
            hideKeyboard();
            if (!s.isEmpty()) load(Address.from(s));
            return true;
        });
        return address;
    }

    private void hideKeyboard() {
        getSystemService(InputMethodManager.class).hideSoftInputFromWindow(address.getWindowToken(), 0);
        address.clearFocus();
        web.requestFocus();
    }

    private View noticeBar() {
        notice = Ui.text(this, "", 14, 0xffffffff, Ui.MEDIUM);
        notice.setBackgroundColor(getColor(R.color.cobalt));
        notice.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 14));
        notice.setVisibility(View.GONE);
        return notice;
    }

    private final Runnable hideNotice = () -> notice.setVisibility(View.GONE);

    private void tell(String text, Runnable tap) {
        notice.setText(text);
        notice.setOnClickListener(v -> { hideNotice.run(); if (tap != null) tap.run(); });
        notice.setVisibility(View.VISIBLE);
        Work.MAIN.removeCallbacks(hideNotice);
        Work.MAIN.postDelayed(hideNotice, 6000);
    }

    private void showPage(String url) {
        current = url == null ? "" : url;
        if (!address.hasFocus()) address.setText(Urls.host(current).replaceFirst("^www\\.", ""));
    }

    private void showCount() {
        int n = guard.blocked.get();
        count.setText(n > 99 ? "99+" : String.valueOf(n));
        count.setVisibility(n > 0 && !guard.isPaused() ? View.VISIBLE : View.GONE);
    }

    private void menu(View at) {
        PopupMenu m = new PopupMenu(this, at);
        String site = Urls.site(Urls.host(current));
        String[] items = {"Reload", "Forward", "Home", "Share link", "Open in another app", guard.isPaused() ? "Block ads on " + site : "Allow ads on " + site};
        for (int i = 0; i < items.length; i++) m.getMenu().add(0, i, i, items[i]);
        m.getMenu().getItem(1).setEnabled(web.canGoForward());
        m.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 0: web.reload(); break;
                case 1: web.goForward(); break;
                case 2: startActivity(new Intent(this, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)); break;
                case 3: startActivity(Intent.createChooser(new Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current), null)); break;
                case 4: openElsewhere(current); break;
                default: pause(!guard.isPaused());
            }
            return true;
        });
        m.show();
    }

    private void askPause() {
        String site = Urls.site(Urls.host(current));
        if (guard.isPaused()) tell("Ads are allowed on " + site + ". Tap to block them again.", () -> pause(false));
        else tell(guard.blocked.get() + " blocked on this page. If the site looks broken, tap here to allow its ads.", () -> pause(true));
    }

    private void pause(boolean yes) {
        String site = Urls.site(Urls.host(current));
        if (site.isEmpty()) return;
        Store.setPaused(site, yes);
        placeSiteScripts();
        guard.enter(current);
        web.reload();
    }

    private void openElsewhere(String url) {
        Intent view = new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE);
        Intent chooser = Intent.createChooser(view, "Open with");
        chooser.putExtra(Intent.EXTRA_EXCLUDE_COMPONENTS, new android.content.ComponentName[]{getComponentName()});
        try { startActivity(chooser); } catch (ActivityNotFoundException e) { Toast.makeText(this, "No other app can open this.", Toast.LENGTH_SHORT).show(); }
    }

    // --- Deciding where links may lead

    /** True when the page stays where it is. */
    private boolean stops(WebView w, WebResourceRequest r) {
        String url = r.getUrl().toString();
        String scheme = r.getUrl().getScheme() == null ? "" : r.getUrl().getScheme().toLowerCase(java.util.Locale.ROOT);
        if (scheme.equals("http") || scheme.equals("https")) {
            if (!r.isForMainFrame()) return false;
            String from = current;
            if (guard.blocksJump(url, from)) {
                tell("Stopped a jump to " + Urls.host(url) + ". Tap to go there anyway.", () -> load(url));
                return true;
            }
            String better = Address.tidy(url);
            if (!better.equals(url) && !Urls.sameSite(Urls.host(from), Urls.host(url))) { w.loadUrl(better); return true; }
            return false;
        }
        if (scheme.equals("about") || scheme.equals("blob") || scheme.equals("data") || scheme.equals("javascript")) return false;
        otherApp(url, r.hasGesture());
        return true;
    }

    private void otherApp(String url, boolean tapped) {
        Intent i;
        try { i = Intent.parseUri(url, url.startsWith("intent:") ? Intent.URI_INTENT_SCHEME : 0); } catch (URISyntaxException e) { return; }
        String site = Urls.site(Urls.host(current));
        // "Open in the app" on YouTube and Facebook would lead back to the ads.
        if (VIDEO_SITES.contains(site) || site.equals("facebook.com")) return;
        String fallback = i.getStringExtra("browser_fallback_url");
        if (fallback != null && fallback.startsWith("http") && !guard.blocksJump(fallback, current)) { web.loadUrl(fallback); return; }
        if (!tapped) return;
        i.addCategory(Intent.CATEGORY_BROWSABLE);
        i.setComponent(null);
        i.setSelector(null);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        tell("This page wants to open another app. Tap to allow it.", () -> {
            try { startActivity(i); } catch (ActivityNotFoundException | SecurityException e) { Toast.makeText(this, "No app can open this.", Toast.LENGTH_SHORT).show(); }
        });
    }

    private final class Client extends WebViewClient {
        @Override public WebResourceResponse shouldInterceptRequest(WebView w, WebResourceRequest r) { return guard.answer(r); }
        @Override public boolean shouldOverrideUrlLoading(WebView w, WebResourceRequest r) { return stops(w, r); }

        @Override public void onPageStarted(WebView w, String url, Bitmap icon) {
            showPage(url);
            injectLate(w, url);
            showCount();
        }
        @Override public void onPageCommitVisible(WebView w, String url) { injectLate(w, url); }
        @Override public void doUpdateVisitedHistory(WebView w, String url, boolean reload) { showPage(url); }
        @Override public void onPageFinished(WebView w, String url) { showPage(url); showCount(); CookieManager.getInstance().flush(); }

        @Override public boolean onRenderProcessGone(WebView w, RenderProcessGoneDetail d) {
            // The page used too much memory. Start again instead of closing the app.
            Log.w(App.TAG, "page process ended, crash=" + d.didCrash());
            page.removeView(w);
            w.destroy();
            recreate();
            return true;
        }
    }

    private final class Chrome extends WebChromeClient {
        @Override public void onProgressChanged(WebView w, int p) {
            progress.setProgress(p);
            progress.setVisibility(p < 100 ? View.VISIBLE : View.INVISIBLE);
            showCount();
        }

        @Override public boolean onCreateWindow(WebView w, boolean dialog, boolean tapped, Message result) {
            WebView.HitTestResult hit = w.getHitTestResult();
            int kind = hit == null ? 0 : hit.getType();
            String link = kind == WebView.HitTestResult.SRC_ANCHOR_TYPE ? hit.getExtra() : null;
            if (!tapped) return false;
            // The new window first loads out of sight. Only its address decides what happens to it.
            WebView t = new WebView(BrowserActivity.this);
            basics(t.getSettings());
            t.setWebViewClient(new WebViewClient() {
                private boolean decided;
                @Override public boolean shouldOverrideUrlLoading(WebView x, WebResourceRequest r) { return !decided && decide(x, r.getUrl().toString()); }
                @Override public void onPageStarted(WebView x, String url, Bitmap icon) { if (!decided && decide(x, url)) x.stopLoading(); }
                @Override public WebResourceResponse shouldInterceptRequest(WebView x, WebResourceRequest r) { return r.isForMainFrame() ? null : guard.answer(r); }

                private boolean decide(WebView x, String url) {
                    if (!url.startsWith("http")) return false;
                    decided = true;
                    if (SIGN_IN.contains(Urls.host(url)) && !guard.blocksJump(url, current)) { showPopup(x); return false; }
                    if (guard.blocksJump(url, current)) tell("Pop-up blocked: " + Urls.host(url), null);
                    else if (url.equals(link) || Urls.sameSite(Urls.host(url), Urls.host(current))) web.loadUrl(Address.tidy(url));
                    else tell("Pop-up stopped: " + Urls.host(url) + ". Tap to open it.", () -> load(url));
                    Work.onMain(x::destroy);
                    return true;
                }
            });
            t.setWebChromeClient(new WebChromeClient() { @Override public void onCloseWindow(WebView x) { closePopup(); } });
            ((WebView.WebViewTransport) result.obj).setWebView(t);
            result.sendToTarget();
            Work.MAIN.postDelayed(() -> { if (t != popup && t.getParent() == null) t.destroy(); }, 15_000);
            return true;
        }

        @Override public void onShowCustomView(View v, CustomViewCallback done) {
            if (full != null) { done.onCustomViewHidden(); return; }
            full = v;
            fullDone = done;
            page.setVisibility(View.GONE);
            v.setBackgroundColor(0xff000000);
            root.addView(v, new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL));
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
            root.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_FULLSCREEN);
            web.evaluateJavascript("(function(){var v=document.fullscreenElement;v=v&&(v.tagName==='VIDEO'?v:v.querySelector('video'))||document.querySelector('video');return !v||v.videoWidth>=v.videoHeight})()",
                    wide -> { if (full != null && !"false".equals(wide)) setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE); });
        }
        @Override public void onHideCustomView() { leaveFull(); }

        @Override public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> give, FileChooserParams what) {
            if (picking != null) picking.onReceiveValue(null);
            picking = give;
            try { startActivityForResult(what.createIntent(), PICK_FILE); return true; }
            catch (ActivityNotFoundException e) { picking = null; return false; }
        }

        @Override public void onPermissionRequest(PermissionRequest r) {
            // Protected video may play. Camera and microphone stay off.
            List<String> ok = new ArrayList<>();
            for (String s : r.getResources()) if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(s)) ok.add(s);
            if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
        }
    }

    private void showPopup(WebView w) {
        closePopup();
        popup = w;
        w.setBackgroundColor(getColor(R.color.surface));
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(Ui.FILL, Ui.FILL);
        p.setMargins(0, Ui.dp(this, 48), 0, 0);
        root.addView(w, p);
        tell("Sign-in window. Press Back to close it.", null);
    }

    private void closePopup() {
        if (popup == null) return;
        WebView w = popup;
        popup = null;
        root.removeView(w);
        Work.onMain(w::destroy);
    }

    private void leaveFull() {
        if (full == null) return;
        root.removeView(full);
        full = null;
        page.setVisibility(View.VISIBLE);
        getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        root.setSystemUiVisibility(0);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        if (fullDone != null) fullDone.onCustomViewHidden();
        fullDone = null;
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK_FILE || picking == null) return;
        picking.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
        picking = null;
    }

    private void goBack() {
        if (full != null) leaveFull();
        else if (popup != null) closePopup();
        else if (web.canGoBack()) web.goBack();
        else { if (isTaskRoot()) startActivity(new Intent(this, HomeActivity.class)); finish(); }
    }

    @SuppressWarnings("deprecation")
    @Override public void onBackPressed() { goBack(); }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override protected void onStart() { super.onStart(); placeSiteScripts(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); }
    @Override protected void onPause() { web.onPause(); Store.save(); super.onPause(); }

    @Override protected void onDestroy() {
        closePopup();
        Work.MAIN.removeCallbacks(hideNotice);
        if (web.getParent() != null) { page.removeView(web); web.destroy(); }
        super.onDestroy();
    }
}
