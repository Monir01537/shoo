package app.shoo;

import android.net.Uri;
import app.shoo.engine.Urls;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Turns typed or shared text into a web address. */
final class Address {
    private Address() {}
    private static final Pattern LINK = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);
    private static final Pattern SITE = Pattern.compile("[a-z0-9-]+(\\.[a-z0-9-]+)*\\.[a-z]{2,}(:\\d+)?([/?#].*)?", Pattern.CASE_INSENSITIVE);

    static String from(String typed) {
        String s = typed.trim();
        if (s.regionMatches(true, 0, "http://", 0, 7) || s.regionMatches(true, 0, "https://", 0, 8)) return tidy(s);
        if (s.indexOf(' ') < 0 && SITE.matcher(s).matches()) return tidy("https://" + s);
        return "https://www.google.com/search?q=" + Uri.encode(s);
    }

    /** The first link in a shared text, or null. */
    static String linkIn(String text) {
        if (text == null) return null;
        Matcher m = LINK.matcher(text);
        return m.find() ? tidy(m.group()) : null;
    }

    /** YouTube's mobile site is the one that can be cleaned best. */
    static String tidy(String url) {
        String host = Urls.host(url);
        Uri u = Uri.parse(url);
        if (host.equals("youtu.be") && u.getLastPathSegment() != null) {
            Uri.Builder b = Uri.parse("https://m.youtube.com/watch").buildUpon().appendQueryParameter("v", u.getLastPathSegment());
            for (String k : new String[]{"t", "list"}) if (u.getQueryParameter(k) != null) b.appendQueryParameter(k, u.getQueryParameter(k));
            return b.build().toString();
        }
        if (host.equals("www.youtube.com") || host.equals("youtube.com")) return u.buildUpon().scheme("https").authority("m.youtube.com").build().toString();
        if (host.equals("www.facebook.com") || host.equals("facebook.com") || host.equals("web.facebook.com")) return u.buildUpon().scheme("https").authority("m.facebook.com").build().toString();
        return url;
    }
}
