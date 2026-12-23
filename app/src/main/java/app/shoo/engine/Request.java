package app.shoo.engine;

import java.util.Locale;

public final class Request {
    final String url, lower;
    final int types, hostStart, hostEnd;
    final boolean thirdParty;
    final long[] pageScopes;
    public final String host;

    public Request(String url, String pageUrl, int types) {
        this.url = url.length() > 4096 ? url.substring(0, 4096) : url;
        this.lower = this.url.toLowerCase(Locale.ROOT);
        this.types = types;
        this.host = Urls.host(this.url);
        int s = lower.indexOf("://");
        int start = s < 0 ? 0 : s + 3;
        int found = host.isEmpty() ? -1 : lower.indexOf(host, start);
        this.hostStart = found < 0 ? start : found;
        this.hostEnd = hostStart + host.length();
        String pageHost = Urls.host(pageUrl);
        this.thirdParty = !pageHost.isEmpty() && !Urls.sameSite(host, pageHost);
        this.pageScopes = Urls.scopes(pageHost);
    }
}
