package app.shoo;

import static org.junit.Assert.*;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.SystemClock;
import android.util.Log;
import android.webkit.WebView;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class ShooTest {
    private static final String TAG = "ShooTest";
    private final Instrumentation in = InstrumentationRegistry.getInstrumentation();
    private final Context app = in.getTargetContext();
    private final UiDevice device = UiDevice.getInstance(in);
    private final List<String> asked = new CopyOnWriteArrayList<>();
    private ServerSocket server;
    private BrowserActivity browser;

    @Before public void serve() throws Exception {
        for (String s : Store.paused()) Store.setPaused(s, false);
        server = new ServerSocket(0, 20, InetAddress.getByName("127.0.0.2"));
        Thread t = new Thread(() -> {
            while (!server.isClosed()) try (Socket s = server.accept()) {
                InputStream i = s.getInputStream();
                ByteArrayOutputStream head = new ByteArrayOutputStream();
                for (int c; (c = i.read()) >= 0; ) { head.write(c); if (head.toString().endsWith("\r\n\r\n")) break; }
                String path = head.toString().split(" ").length > 1 ? head.toString().split(" ")[1] : "/";
                asked.add(path);
                String body = page(path);
                byte[] b = body.getBytes(StandardCharsets.UTF_8);
                String mime = path.contains(".js") ? "text/javascript" : "text/html; charset=utf-8";
                OutputStream o = s.getOutputStream();
                o.write(("HTTP/1.1 200 OK\r\nContent-Type: " + mime + "\r\nContent-Length: " + b.length + "\r\nConnection: close\r\n\r\n").getBytes());
                o.write(b);
            } catch (Exception ignored) {}
        });
        t.setDaemon(true);
        t.start();
    }

    @After public void end() throws Exception {
        server.close();
        if (browser != null) { in.runOnMainSync(browser::finish); in.waitForIdleSync(); }
    }

    private String page(String path) {
        if (path.startsWith("/news")) return "<!doctype html><title>News</title><meta name=viewport content='width=device-width'><h1 id=h>Real news</h1><p id=p>Story</p>"
                + "<div id=box class='adsbygoogle-wrapper' style='height:90px;background:gold'>AD BOX</div><div id=late></div>"
                + "<script src='https://pagead2.googlesyndication.com/pagead/js/adsbygoogle.js'></script><script>window.adScript=!!(window.adsbygoogle&&adsbygoogle.loaded)</script>"
                + "<script src='/assets/adsbox-real.js'></script><script src='/ok.js'></script><script src='/ads/prebid.js'></script>"
                + "<script>setTimeout(function(){document.getElementById('late').innerHTML='<div id=l2 class=\"adsbygoogle2\" style=\"height:90px\">LATE AD</div>'},300)</script>"
                + "<a id=pop target=_blank href='http://127.0.0.2:" + server.getLocalPort() + "/next'>next page</a><div style='height:40px'></div><button id=bad style='width:90%;height:80px' onclick=\"window.open('https://www.popads.net/x')\">Play</button>";
        if (path.startsWith("/ok.js")) return "window.okScript=true";
        if (path.contains(".js")) return "window.badScript=(window.badScript||0)+1";
        return "<!doctype html><title>Next</title><h1 id=h>Next page</h1>";
    }

    private void open(String url) {
        Intent i = new Intent(app, BrowserActivity.class).setAction(Intent.ACTION_VIEW).setData(Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        browser = (BrowserActivity) in.startActivitySync(i);
    }

    private String local(String path) { return "http://127.0.0.2:" + server.getLocalPort() + path; }

    private String js(String code) throws Exception {
        AtomicReference<String> r = new AtomicReference<>();
        CountDownLatch done = new CountDownLatch(1);
        in.runOnMainSync(() -> browser.web.evaluateJavascript(code, v -> { r.set(v); done.countDown(); }));
        assertTrue("script answered", done.await(15, TimeUnit.SECONDS));
        return r.get();
    }

    private boolean until(String code, int seconds) throws Exception {
        long end = SystemClock.uptimeMillis() + seconds * 1000L;
        while (SystemClock.uptimeMillis() < end) { if ("true".equals(js(code))) return true; SystemClock.sleep(200); }
        return false;
    }

    private void shot(String name) {
        SystemClock.sleep(700);
        File dir = new File(app.getExternalFilesDir(null), "shots");
        dir.mkdirs();
        Bitmap b = in.getUiAutomation().takeScreenshot();
        if (b == null) return;
        Bitmap small = Bitmap.createScaledBitmap(b, 400, b.getHeight() * 400 / b.getWidth(), true);
        try (FileOutputStream o = new FileOutputStream(new File(dir, name + ".jpg"))) { small.compress(Bitmap.CompressFormat.JPEG, 72, o); } catch (Exception e) { Log.w(TAG, "no picture", e); }
    }

    @Test public void adsOnAPageAreGone() throws Exception {
        open(local("/news"));
        assertTrue("page loads", until("!!document.getElementById('h')&&window.okScript===true&&document.readyState==='complete'", 30));
        assertTrue("ad box hidden", until("document.getElementById('box').offsetHeight===0", 8));
        assertTrue("late ad hidden", until("!!document.getElementById('l2')&&document.getElementById('l2').offsetHeight===0", 8));
        assertEquals("text stays", "true", js("document.getElementById('p').offsetHeight>0"));
        assertEquals("ad script replaced by a harmless one", "true", js("window.adScript"));
        assertFalse("own-server ad script not loaded: " + asked, asked.contains("/ads/prebid.js"));
        assertTrue("blocked is counted", browser.guard.blocked.get() >= 2);
        shot("4-news");
    }

    @Test public void popupsAreStoppedAndLinksWork() throws Exception {
        open(local("/news"));
        assertTrue(until("window.okScript===true&&document.readyState==='complete'", 30));
        SystemClock.sleep(800);
        tap("bad");
        assertNotNull("tells about the pop-up", device.wait(Until.findObject(By.textStartsWith("Pop-up")), 10_000));
        assertEquals("page stays", "\"News\"", js("document.title"));
        shot("5-popup");
        tap("pop");
        assertTrue("a normal new-window link opens", until("document.title==='Next'", 15));
        in.runOnMainSync(browser::onBackPressed);
        assertTrue("back works", until("document.title==='News'", 15));
    }

    private void tap(String id) throws Exception {
        String r = js("(function(){var b=document.getElementById('" + id + "').getBoundingClientRect();return Math.round((b.left+Math.min(b.width,60)/2)*devicePixelRatio)+','+Math.round((b.top+b.height/2)*devicePixelRatio)})()");
        String[] xy = r.replace("\"", "").split(",");
        int[] at = new int[2];
        in.runOnMainSync(() -> browser.web.getLocationOnScreen(at));
        device.click(at[0] + Integer.parseInt(xy[0]), at[1] + Integer.parseInt(xy[1]));
    }

    @Test public void allowingASiteShowsItsAds() throws Exception {
        Store.setPaused("127.0.0.2", true);
        open(local("/news"));
        assertTrue(until("window.okScript===true&&document.readyState==='complete'", 30));
        SystemClock.sleep(800);
        assertEquals("true", js("document.getElementById('box').offsetHeight>0"));
        assertTrue(asked.contains("/ads/prebid.js"));
    }

    /** Pages with YouTube's and Facebook's addresses, but our own content. */
    @Test public void videoAndFeedScriptsRunOnTheirSites() throws Exception {
        open(local("/next"));
        assertTrue(until("document.title==='Next'", 30));
        in.runOnMainSync(() -> browser.web.loadDataWithBaseURL("https://m.youtube.com/watch?v=1", "<!doctype html><title>yt</title><script>setTimeout(function(){window.r=JSON.parse('{\"videoDetails\":{},\"adPlacements\":[1],\"playerAds\":[1]}')},700)</script>", "text/html", "utf-8", null));
        assertTrue("YouTube script is there", until("document.title==='yt'&&!!window.__shooVideo&&!!window.r", 15));
        assertEquals("\"videoDetails\"", js("Object.keys(window.r).join()"));
        in.runOnMainSync(() -> browser.web.loadDataWithBaseURL("https://m.facebook.com/", "<!doctype html><title>fb</title><div data-type=vscroller><div id=a data-tracking-duration-id=1><span>Sponsored</span><p>ad</p></div><div id=b data-tracking-duration-id=2><span>2h</span><p>post</p></div></div>", "text/html", "utf-8", null));
        assertTrue("Facebook script is there", until("document.title==='fb'&&!!window.__shooFeed", 15));
        assertTrue("sponsored post hidden", until("document.getElementById('a').offsetHeight===0&&document.getElementById('b').offsetHeight>0", 8));
    }

    @Test public void screens() throws Exception {
        Activity home = in.startActivitySync(new Intent(app, HomeActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        shot("1-home-off");
        device.executeShellCommand("appops set app.shoo ACTIVATE_VPN allow");
        ShieldService.start(app);
        long end = SystemClock.uptimeMillis() + 10_000;
        while (!ShieldService.isOn() && SystemClock.uptimeMillis() < end) SystemClock.sleep(100);
        assertTrue("shield starts", ShieldService.isOn());
        SystemClock.sleep(1500);
        shot("2-home-on");
        ShieldService.stop(app);
        SystemClock.sleep(800);
        assertFalse("shield stops", ShieldService.isOn());
        in.runOnMainSync(home::finish);
        Activity settings = in.startActivitySync(new Intent(app, SettingsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        SystemClock.sleep(1200);
        shot("3-settings");
        in.runOnMainSync(settings::finish);
    }

    @Test public void listsUpdate() throws Exception {
        try {
            app.shoo.engine.Lists l = UpdateJob.update(app);
            assertTrue(l.ruleCount() > 200_000);
            Log.i(TAG, "update worked: " + l.ruleCount());
        } catch (java.io.IOException e) { Log.w(TAG, "no internet for the update test", e); }
    }

    /** The real sites, as far as they answer a data centre. Only reports, because they can refuse a robot. */
    @Test public void realSites() throws Exception {
        try {
            open("https://m.youtube.com/watch?v=aqz-KE-bpKQ");
            boolean player = until("!!document.querySelector('video')", 45);
            SystemClock.sleep(12_000);
            Log.i(TAG, "LIVE youtube player=" + player + " " + js("(function(){var v=document.querySelector('video'),p=window.ytInitialPlayerResponse||{},s=window.__shooVideo||{};return JSON.stringify({agent:navigator.userAgent,title:document.title,url:location.href,status:p.playabilityStatus&&p.playabilityStatus.status,reason:p.playabilityStatus&&p.playabilityStatus.reason,adFields:Object.keys(p).filter(function(k){return /^ad|playerAds/.test(k)}),cut:s.cut,skipped:s.skipped,time:v&&v.currentTime,length:v&&v.duration,paused:v&&v.paused,showing:!!document.querySelector('.ad-showing')})})()") + " blocked=" + browser.guard.blocked.get());
            shot("6-youtube-video");
            in.runOnMainSync(() -> browser.web.loadUrl("https://m.youtube.com/results?search_query=phone+review"));
            SystemClock.sleep(12_000);
            Log.i(TAG, "LIVE youtube search " + js("JSON.stringify({cut:(window.__shooVideo||{}).cut,ads:document.querySelectorAll('ad-slot-renderer').length,videos:document.querySelectorAll('ytm-video-with-context-renderer,ytm-compact-video-renderer').length})"));
            shot("7-youtube-search");
            in.runOnMainSync(() -> browser.web.loadUrl("https://m.facebook.com/"));
            SystemClock.sleep(10_000);
            Log.i(TAG, "LIVE facebook " + js("JSON.stringify({url:location.href,title:document.title,script:!!window.__shooFeed})"));
            shot("8-facebook");
            for (String s : new String[]{"https://www.prothomalo.com/", "https://www.speedtest.net/"}) {
                in.runOnMainSync(() -> browser.web.loadUrl(s));
                SystemClock.sleep(15_000);
                Log.i(TAG, "LIVE " + s + " blocked=" + browser.guard.blocked.get() + " " + js("JSON.stringify({title:document.title,height:document.body.scrollHeight})"));
                shot("9-" + Uri.parse(s).getHost());
            }
        } catch (Throwable e) { Log.w(TAG, "LIVE check stopped", e); }
    }
}
