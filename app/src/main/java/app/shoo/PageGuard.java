package app.shoo;

import android.content.Context;
import android.util.LruCache;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import app.shoo.engine.Lists;
import app.shoo.engine.Request;
import app.shoo.engine.Type;
import app.shoo.engine.Urls;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/** Decides about everything a page in the browser wants to load or show. Called from WebView's background threads. */
final class PageGuard {
    private static final byte[] DOT = {71, 73, 70, 56, 57, 97, 1, 0, 1, 0, (byte) 128, 0, 0, 0, 0, 0, 0, 0, 0, 33, (byte) 249, 4, 1, 0, 0, 0, 0, 44, 0, 0, 0, 0, 1, 0, 1, 0, 0, 2, 2, 68, 1, 0, 59};
    private final Context context;
    private final LruCache<String, Lists.PageHiding> pages = new LruCache<>(24);
    private final Map<String, byte[]> standIns = new HashMap<>();
    final AtomicInteger blocked = new AtomicInteger();
    private volatile String page = "";
    private volatile boolean paused;

    PageGuard(Context c) { context = c.getApplicationContext(); }

    void enter(String url) {
        page = url;
        paused = Store.isPaused(Urls.host(url));
        blocked.set(0);
    }

    boolean isPaused() { return paused; }

    String script(String name) {
        try (InputStream in = context.getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) { throw new IllegalStateException(name, e); }
    }

    /** Null means: load it as usual. */
    WebResourceResponse answer(WebResourceRequest r) {
        String url = r.getUrl().toString();
        if (!url.startsWith("http")) return null;
        if (r.isForMainFrame()) { enter(url); return null; }
        if (paused) return null;
        Map<String, String> h = r.getRequestHeaders();
        int type = Type.guess(url, h.get("Accept"), h.get("Sec-Fetch-Dest"));
        String from = h.get("Referer");
        if (from == null || !from.startsWith("http")) from = page;
        if (!Rules.get(context).blocks(new Request(url, from, type))) return null;
        blocked.incrementAndGet();
        Store.countBlocked();
        return standIn(url, type);
    }

    /** A harmless answer instead of the ad, so that the page does not wait or break. */
    private WebResourceResponse standIn(String url, int type) {
        int q = url.indexOf('?');
        String path = q < 0 ? url : url.substring(0, q);
        if (path.endsWith("/ima3.js")) return script200("stand/ima.js");
        if (path.endsWith("/gpt.js") || path.endsWith("/tag/js/gpt_mobile.js")) return script200("stand/gpt.js");
        if (path.endsWith("/adsbygoogle.js")) return script200("stand/ads.js");
        if (type == Type.IMAGE) return give("image/gif", DOT);
        if (type == Type.FRAME) return give("text/html", new byte[0]);
        if (type == Type.STYLE) return give("text/css", new byte[0]);
        return give((type & Type.SCRIPT) != 0 ? "text/javascript" : "text/plain", new byte[0]);
    }

    private WebResourceResponse script200(String asset) {
        byte[] b;
        synchronized (standIns) {
            b = standIns.get(asset);
            if (b == null) { b = script(asset).getBytes(StandardCharsets.UTF_8); standIns.put(asset, b); }
        }
        return give("text/javascript", b);
    }

    private static WebResourceResponse give(String mime, byte[] body) {
        Map<String, String> h = new HashMap<>();
        h.put("Access-Control-Allow-Origin", "*");
        h.put("Cache-Control", "no-store");
        return new WebResourceResponse(mime, "utf-8", 200, "OK", h, new ByteArrayInputStream(body));
    }

    boolean blocksJump(String url, String from) { return !paused && Rules.get(context).blocksJump(url, from); }

    private Lists.PageHiding hiding(String url) {
        int cut = url.indexOf('#');
        String key = cut < 0 ? url : url.substring(0, cut);
        Lists.PageHiding h = pages.get(key);
        if (h == null) { h = Rules.get(context).hidingFor(key); pages.put(key, h); }
        return h;
    }

    // The three questions guard.js may ask. They only ever return CSS, so a hostile page gains nothing by calling them.

    @JavascriptInterface public String css(String url) { return paused || url == null ? "" : hiding(url).css; }
    @JavascriptInterface public boolean general(String url) { return !paused && url != null && hiding(url).general; }
    @JavascriptInterface public String names(String url, String lines) {
        if (paused || url == null || lines == null || lines.length() > 500_000) return "";
        return Rules.get(context).cssForNames(hiding(url), lines.split("\n"));
    }
}
