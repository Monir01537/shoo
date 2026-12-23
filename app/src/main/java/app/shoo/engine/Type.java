package app.shoo.engine;

import java.util.Locale;

/** What kind of thing a page is asking for. */
public final class Type {
    private Type() {}
    public static final int SCRIPT = 1, IMAGE = 2, STYLE = 4, XHR = 8, FRAME = 16, MEDIA = 32, FONT = 64,
            OTHER = 128, POPUP = 256, DOCUMENT = 512;
    static final int NORMAL = SCRIPT | IMAGE | STYLE | XHR | FRAME | MEDIA | FONT | OTHER;

    /** WebView does not tell the type, so it is worked out from the request. Unclear requests get several. */
    public static int guess(String url, String accept, String dest) {
        if (dest != null && !dest.isEmpty()) {
            switch (dest) {
                case "script": return SCRIPT;
                case "image": return IMAGE;
                case "style": return STYLE;
                case "iframe": case "frame": return FRAME;
                case "video": case "audio": case "track": return MEDIA;
                case "font": return FONT;
                case "empty": return XHR | OTHER;
                default: break;
            }
        }
        String a = accept == null ? "" : accept;
        if (a.startsWith("text/html")) return FRAME;
        if (a.startsWith("text/css")) return STYLE;
        if (a.startsWith("image/")) return IMAGE;
        int end = url.length();
        int q = url.indexOf('?');
        if (q >= 0) end = q;
        int h = url.indexOf('#');
        if (h >= 0 && h < end) end = h;
        int slash = url.lastIndexOf('/', end - 1);
        int dot = url.lastIndexOf('.', end - 1);
        String ext = dot > slash ? url.substring(dot + 1, end).toLowerCase(Locale.ROOT) : "";
        switch (ext) {
            case "js": case "mjs": return SCRIPT;
            case "css": return STYLE;
            case "png": case "jpg": case "jpeg": case "gif": case "webp": case "svg": case "avif": case "ico": return IMAGE;
            case "mp4": case "webm": case "m3u8": case "mp3": case "m4a": case "ts": case "m4s": case "ogg": return MEDIA | XHR;
            case "woff": case "woff2": case "ttf": case "otf": return FONT;
            case "json": case "xml": return XHR;
            default: return SCRIPT | XHR | OTHER;
        }
    }
}
