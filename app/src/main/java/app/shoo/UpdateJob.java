package app.shoo;

import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;
import android.content.Context;
import android.util.Log;
import app.shoo.engine.ListMaker;
import app.shoo.engine.Lists;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.TimeUnit;

/** Fetches new filter lists every two days, on Wi-Fi only. */
public final class UpdateJob extends JobService {
    private static final String RAW = "https://raw.githubusercontent.com/";
    private static final String DOMAINS = RAW + "hagezi/dns-blocklists/main/wildcard/multi-onlydomains.txt";
    private static final String[] FILTERS = {
            RAW + "uBlockOrigin/uAssetsCDN/main/thirdparties/easylist.txt",
            RAW + "uBlockOrigin/uAssetsCDN/main/filters/filters.min.txt",
            RAW + "uBlockOrigin/uAssetsCDN/main/filters/quick-fixes.min.txt",
            RAW + "uBlockOrigin/uAssetsCDN/main/filters/unbreak.min.txt"};

    static void plan(Context c) {
        JobScheduler s = c.getSystemService(JobScheduler.class);
        if (s.getPendingJob(1) != null) return;
        s.schedule(new JobInfo.Builder(1, new ComponentName(c, UpdateJob.class))
                .setPeriodic(TimeUnit.DAYS.toMillis(2))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_UNMETERED)
                .setRequiresBatteryNotLow(true)
                .setPersisted(true).build());
    }

    @Override public boolean onStartJob(JobParameters job) {
        Work.run(() -> {
            boolean again = false;
            // Android runs a new job right away. Lists that came with a fresh install need no update yet.
            boolean fresh = System.currentTimeMillis() - Rules.get(this).made < TimeUnit.HOURS.toMillis(36);
            try { if (!fresh) update(this); } catch (IOException | RuntimeException e) { again = true; Log.w(App.TAG, "List update failed", e); }
            jobFinished(job, again);
        });
        return true;
    }

    @Override public boolean onStopJob(JobParameters job) { return true; }

    /** Downloads, checks and switches to the new lists. The old ones stay in use when anything goes wrong. */
    static synchronized Lists update(Context c) throws IOException {
        ListMaker maker = new ListMaker();
        try (Reader r = fetch(DOMAINS)) { maker.addDomains(r); }
        for (String f : FILTERS) try (Reader r = fetch(f)) { maker.addFilters(r); }
        Lists l = maker.make(System.currentTimeMillis());
        if (!l.looksComplete()) throw new IOException("the downloaded lists are too short");
        ListMaker.save(l, Rules.file(c));
        Rules.use(l);
        Log.i(App.TAG, "lists updated: " + l.ruleCount() + " rules");
        return l;
    }

    private static Reader fetch(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout(15_000);
        h.setReadTimeout(30_000);
        if (h.getResponseCode() != 200) throw new IOException(h.getResponseCode() + " for " + url);
        return new InputStreamReader(h.getInputStream(), StandardCharsets.UTF_8);
    }
}
