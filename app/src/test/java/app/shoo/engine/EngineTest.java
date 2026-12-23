package app.shoo.engine;

import static org.junit.Assert.*;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.StringReader;
import org.junit.Test;

public class EngineTest {
    private static final String PAGE = "https://www.news.com.bd/today";

    private static Lists make(String domains, String... filters) throws Exception {
        ListMaker m = new ListMaker();
        m.addDomains(new StringReader(domains));
        m.addFilters(new StringReader(String.join("\n", filters)));
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        m.make(5).write(new DataOutputStream(b));
        return Lists.read(new DataInputStream(new ByteArrayInputStream(b.toByteArray()))); // Always test what was saved and loaded.
    }

    private static boolean blocks(Lists l, String url, int type) { return l.blocks(new Request(url, PAGE, type)); }

    @Test public void phoneListCoversSubdomainsOnly() throws Exception {
        Lists l = make("# note\n0.0.0.0 ads.example.com\ntracker.net\n");
        assertTrue(l.phone.covers("tracker.net"));
        assertTrue(l.phone.covers("a.b.tracker.net"));
        assertTrue(l.phone.covers("ads.example.com"));
        assertFalse(l.phone.covers("example.com"));
        assertFalse(l.phone.covers("mytracker.net"));
        assertFalse(l.phone.covers("net"));
        assertFalse(l.phone.covers(""));
    }

    @Test public void domainRules() throws Exception {
        Lists l = make("", "||adhost.com^", "||cdn.org^$third-party", "||pic.net^$image");
        assertTrue(blocks(l, "https://x.adhost.com/a.js", Type.SCRIPT));
        assertFalse(blocks(l, "https://badhost.com/adhost.com/", Type.SCRIPT));
        assertTrue(blocks(l, "https://cdn.org/a", Type.XHR));
        assertFalse(l.blocks(new Request("https://cdn.org/a", "https://www.cdn.org/", Type.XHR)));
        assertTrue(blocks(l, "https://pic.net/1.gif", Type.IMAGE));
        assertFalse(blocks(l, "https://pic.net/1.js", Type.SCRIPT));
    }

    @Test public void patternsAndExceptions() throws Exception {
        Lists l = make("", "/banner/*/img^", "|https://start.com/ad|", "-ad-unit.", "@@||good.com^*-ad-unit.$script", "/ads-[0-9]{3,}/$script", "||x.com/Path$match-case");
        assertTrue(blocks(l, "https://a.com/banner/foo/img?x", Type.IMAGE));
        assertTrue(blocks(l, "https://a.com/banner/foo/img", Type.IMAGE));
        assertFalse(blocks(l, "https://a.com/banner/img", Type.IMAGE));
        assertFalse(blocks(l, "https://a.com/banner/foo/imgraph", Type.IMAGE));
        assertTrue(blocks(l, "https://start.com/ad", Type.XHR));
        assertFalse(blocks(l, "https://start.com/ads", Type.XHR));
        assertTrue(blocks(l, "https://bad.com/x-ad-unit.js", Type.SCRIPT));
        assertFalse(blocks(l, "https://good.com/x-ad-unit.js", Type.SCRIPT));
        assertTrue(blocks(l, "https://bad.com/ads-1234", Type.SCRIPT));
        assertFalse(blocks(l, "https://bad.com/ads-12", Type.SCRIPT));
        assertTrue(blocks(l, "https://x.com/Path", Type.XHR));
        assertFalse(blocks(l, "https://x.com/path", Type.XHR));
    }

    @Test public void sitesAndSpecialRules() throws Exception {
        Lists l = make("", "/promo/$domain=news.com.bd|~sport.news.com.bd", "/any/$domain=stream.*", "$script,third-party,domain=bad.site,denyallow=jquery.com",
                "@@||keep.com^", "||keep.com/worst.js$important", "||odd.com^$csp=x", "$popup");
        assertTrue(blocks(l, "https://a.com/promo/1", Type.IMAGE));
        assertFalse(l.blocks(new Request("https://a.com/promo/1", "https://sport.news.com.bd/", Type.IMAGE)));
        assertFalse(l.blocks(new Request("https://a.com/promo/1", "https://other.com/", Type.IMAGE)));
        assertTrue(l.blocks(new Request("https://a.com/any/1", "https://www.stream.co.uk/", Type.IMAGE)));
        assertTrue(l.blocks(new Request("https://a.com/any/1", "https://stream.to/", Type.IMAGE)));
        assertTrue(l.blocks(new Request("https://a.com/x", "https://bad.site/", Type.SCRIPT)));
        assertFalse(l.blocks(new Request("https://code.jquery.com/x", "https://bad.site/", Type.SCRIPT)));
        assertTrue(blocks(l, "https://keep.com/worst.js", Type.SCRIPT));
        assertFalse(blocks(l, "https://odd.com/", Type.SCRIPT));
    }

    @Test public void jumpsAndPopups() throws Exception {
        Lists l = make("click.track.com\n", "||pop.com^$popup", "||shop.com^$image");
        assertTrue(l.blocksJump("https://www.pop.com/land", PAGE));
        assertTrue(l.blocksJump("https://click.track.com/?u=1", PAGE));
        assertFalse(l.blocksJump("https://shop.com/", PAGE));
        assertFalse("a site may always link to itself", l.blocksJump("https://pop.com/2", "https://pop.com/1"));
        assertFalse(blocks(l, "https://pop.com/a.png", Type.IMAGE));
    }

    @Test public void hiding() throws Exception {
        Lists l = make("", "##.ad-box", "##.nice", "#@#.nice", "###top_ad", "##a[href^=\"https://ads.\"]", "news.com.bd##.sponsor > div", "~quiet.com##.maybe",
                "quiet.com#@#.ad-box", "@@||calm.com^$generichide", "calm.com##.own", "news.com.bd##.x:has-text(Ad)", "news.com.bd##+js(foo)", "evil.com##.a{color:red}");
        Lists.PageHiding p = l.hidingFor(PAGE);
        assertTrue(p.css.contains(".sponsor > div{display:none!important}"));
        assertTrue(p.css.contains("a[href^=\"https://ads.\"]{display:none!important}"));
        assertFalse(p.css.contains("has-text") || p.css.contains("js(") || p.css.contains("color:red"));
        String css = l.cssForNames(p, new String[]{".ad-box", ".nice", "#top_ad", ".text", "", ".", ".ad-box{}*"});
        assertEquals(".ad-box{display:none!important}\n#top_ad{display:none!important}\n", css);
        assertEquals("", l.cssForNames(l.hidingFor("https://quiet.com/"), new String[]{".ad-box", ".maybe"}));
        Lists.PageHiding calm = l.hidingFor("https://calm.com/a");
        assertFalse(calm.general);
        assertEquals(".own{display:none!important}\n", calm.css);
    }

    @Test public void conditions() throws Exception {
        Lists l = make("", "!#if env_firefox", "||one.com^", "!#else", "||two.com^", "!#endif", "!#if (env_chromium && !cap_html_filtering)", "||three.com^", "!#endif", "||four.com^");
        assertFalse(blocks(l, "https://one.com/", Type.SCRIPT));
        assertTrue(blocks(l, "https://two.com/", Type.SCRIPT));
        assertTrue(blocks(l, "https://three.com/", Type.SCRIPT));
        assertTrue(blocks(l, "https://four.com/", Type.SCRIPT));
    }

    @Test public void addresses() {
        assertEquals("m.youtube.com", Urls.host("https://user:pw@M.YouTube.com:443/watch?v=1"));
        assertEquals("", Urls.host("about:blank"));
        assertEquals("", Urls.host(null));
        assertEquals("prothomalo.com", Urls.site("www.prothomalo.com"));
        assertEquals("daraz.com.bd", Urls.site("www.daraz.com.bd"));
        assertEquals("10.0.0.1", Urls.site("10.0.0.1"));
        assertEquals(Type.STYLE, Type.guess("https://a.com/x", "text/css,*/*;q=0.1", null));
        assertEquals(Type.SCRIPT, Type.guess("https://a.com/x.js?v=1.css", "*/*", null));
        assertEquals(Type.FRAME, Type.guess("https://a.com/", "text/html,application/xhtml+xml", null));
    }

    @Test public void youTubeAdSigns() {
        String yt = "com.google.android.youtube:id/";
        assertTrue(AdSigns.isSkipId(yt + "skip_ad_button") && AdSigns.isSkipId(yt + "modern_skip_ad_text") && AdSigns.isSkipId(yt + "modern_skip_ad_button"));
        assertFalse(AdSigns.isSkipId(yt + "skip_forward_button") || AdSigns.isSkipId(yt + "skip_ad_button_container") || AdSigns.isSkipId(yt + "modern_skip_ad_button_container") || AdSigns.isSkipId(yt + "ad_skipper") || AdSigns.isSkipId(null) || AdSigns.isSkipId(""));
        assertTrue(AdSigns.isTimerId(yt + "ad_progress_text") && AdSigns.isTimerId(yt + "ad_countdown"));
        assertFalse(AdSigns.isTimerId(yt + "load_progress") || AdSigns.isTimerId(yt + "download_progress_text") || AdSigns.isTimerId(yt + "time_bar_ad"));
        for (String s : new String[]{"Skip ad", "SKIP ADS", " Skip Ad\u200e", "\u09ac\u09bf\u099c\u09cd\u099e\u09be\u09aa\u09a8 \u098f\u09a1\u09bc\u09bf\u09af\u09bc\u09c7 \u09af\u09be\u09a8", "\u09ac\u09bf\u099c\u09cd\u099e\u09be\u09aa\u09a8 \u098f\u09dc\u09bf\u09df\u09c7 \u09af\u09be\u09a8"}) assertTrue(s, AdSigns.saysSkipAd(s));
        for (String s : new String[]{"Skip", "Skip adventure", "How to skip ads on YouTube", "", "Skip trial"}) assertFalse(s, AdSigns.saysSkipAd(s));
        assertTrue(AdSigns.saysSkip("Skip"));
        assertFalse(AdSigns.saysSkip("Skip trial") || AdSigns.saysSkip("Skip back 10 seconds") || AdSigns.saysSkip(null));
        for (String s : new String[]{"Ad \u00b7 0:15", "Sponsored \u00b7 0:05", "Sponsored 1 of 2 \u00b7 0:14", "Ad 1 of 2", "\u09ac\u09bf\u099c\u09cd\u099e\u09be\u09aa\u09a8 \u00b7 0:15"}) assertTrue(s, AdSigns.saysAdIsPlaying(s));
        for (String s : new String[]{"Sponsored", "Ad", "Adele 3:45", "Admin 1 of 2", "0:15", "Sponsored \u00b7 Samsung Bangladesh", "Add 0:15", "\u09ac\u09bf\u099c\u09cd\u099e\u09be\u09aa\u09a8\u09c7\u09b0 \u0997\u09be\u09a8 3:45"}) assertFalse(s, AdSigns.saysAdIsPlaying(s));
    }
}
