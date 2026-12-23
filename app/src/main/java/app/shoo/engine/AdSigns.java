package app.shoo.engine;

import java.text.Normalizer;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/** How a video ad shows itself on the YouTube app's screen: by the names of its parts, or by the words on it. */
public final class AdSigns {
    private AdSigns() {}

    public static final String[] SKIP_IDS = {"modern_skip_ad_button", "skip_ad_button", "modern_skip_ad_text"};
    public static final String[] TIMER_IDS = {"ad_progress_text", "ad_countdown", "modern_ad_progress_text"};
    // Not the button's container: it can be there before Skip is allowed, and a touch would then open the ad.
    private static final Pattern SKIP_ID = Pattern.compile("modern_skip_ad_(button|text)|skip_ad_button(_text)?"), TIMER_ID = Pattern.compile("(modern_)?ad_(progress|countdown)(_\\w+)?");
    private static final Pattern TIME = Pattern.compile(".*(^|\\D)\\d{1,2}:\\d{2}$"), PART = Pattern.compile(".*\\d+ (of|/|এর মধ্যে) ?\\d+.*");

    private static final Set<String> SKIP_AD = words("skip ad", "skip ads", "skip this ad", "বিজ্ঞাপন এড়িয়ে যান", "বিজ্ঞাপনগুলি এড়িয়ে যান", "বিজ্ঞাপন বাদ দিন",
            "विज्ञापन छोड़ें", "विज्ञापन को छोड़ें", "تخطي الإعلان", "تخطي الإعلانات", "omitir anuncio", "saltar anuncio", "pular anúncio", "ignorer l'annonce", "lewati iklan", "langkau iklan");
    private static final Set<String> SKIP = words("skip", "এড়িয়ে যান", "বাদ দিন", "छोड़ें", "تخطي", "omitir", "pular", "ignorer", "lewati");
    private static final Set<String> AD = words("ad", "ads", "sponsored", "বিজ্ঞাপন", "স্পনসর্ড", "স্পনসর করা", "विज्ञापन", "प्रायोजित", "إعلان", "إعلان مموَّل", "anuncio", "anúncio", "patrocinado", "annonce", "iklan", "bersponsor");

    private static Set<String> words(String... w) {
        Set<String> s = new HashSet<>();
        for (String x : w) s.add(plain(x));
        return s;
    }

    private static String plain(CharSequence s) {
        return Normalizer.normalize(s, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).replaceAll("[\\u200b-\\u200f\\u202a-\\u202e\\u2066-\\u2069]", "").replaceAll("\\s+", " ").trim();
    }

    private static String name(String id) { return id == null ? "" : id.substring(id.indexOf('/') + 1); }

    public static boolean isSkipId(String id) { return SKIP_ID.matcher(name(id)).matches(); }
    public static boolean isTimerId(String id) { return TIMER_ID.matcher(name(id)).matches(); }

    /** Words that can only be about an ad. */
    public static boolean saysSkipAd(CharSequence text) { return text != null && text.length() < 40 && SKIP_AD.contains(plain(text)); }

    /** The box with the advertiser's offer that stays below the video after an ad. */
    public static boolean saysClosePanel(CharSequence text) { return text != null && text.length() < 40 && plain(text).equals("close ad panel"); }

    /** A bare "Skip" also stands on other buttons, so it counts only while an ad is playing. */
    public static boolean saysSkip(CharSequence text) { return text != null && text.length() < 20 && SKIP.contains(plain(text)); }

    /** "Sponsored · 0:15" or "Ad 1 of 2". The label without a time also stands on posts in the feed, so that is not enough. */
    public static boolean saysAdIsPlaying(CharSequence text) {
        if (text == null || text.length() > 40) return false;
        String t = plain(text);
        for (String w : AD) {
            if (!t.startsWith(w) || t.length() == w.length()) continue;
            int next = t.codePointAt(w.length());
            if (Character.isLetter(next) || Character.getType(next) == Character.NON_SPACING_MARK || Character.getType(next) == Character.COMBINING_SPACING_MARK) continue;
            String rest = t.substring(w.length());
            if (TIME.matcher(rest).matches() || PART.matcher(rest).matches()) return true;
        }
        return false;
    }
}
