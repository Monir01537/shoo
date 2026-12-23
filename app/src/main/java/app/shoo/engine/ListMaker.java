package app.shoo.engine;

import java.io.BufferedOutputStream;
import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Turns the public text lists into the compact file the app loads. Runs in the build and on the phone. */
public final class ListMaker {
    private final Set<Long> phoneSeen = new HashSet<>();
    private final List<String> phone = new ArrayList<>(), web = new ArrayList<>(), webThird = new ArrayList<>(), popups = new ArrayList<>();
    private final List<NetRule> block = new ArrayList<>(), allow = new ArrayList<>();
    private final Set<String> general = new HashSet<>(), generalKeep = new HashSet<>();
    private final Map<String, Integer> selectorId = new HashMap<>();
    private final ByteArrayOutputStream pool = new ByteArrayOutputStream();
    private final List<Integer> offsets = new ArrayList<>(Arrays.asList(0));
    private final List<long[]> hide = new ArrayList<>(), keep = new ArrayList<>();
    public int skipped;

    /** One domain per line, or a hosts file. */
    public void addDomains(Reader text) throws IOException {
        BufferedReader in = new BufferedReader(text);
        for (String line; (line = in.readLine()) != null; ) {
            int hash = line.indexOf('#');
            if (hash >= 0) line = line.substring(0, hash);
            line = line.trim();
            int space = line.lastIndexOf(' ');
            String d = line.substring(space + 1);
            if (d.indexOf('.') < 0 || d.equals("0.0.0.0")) continue;
            if (phoneSeen.add(Hash.of(d))) phone.add(d);
        }
    }

    /** Adblock or uBlock style filters. */
    public void addFilters(Reader text) throws IOException {
        BufferedReader in = new BufferedReader(text);
        int depth = 0, offAt = 0;
        for (String line; (line = in.readLine()) != null; ) {
            line = line.trim();
            if (line.startsWith("!#if")) { depth++; if (offAt == 0 && !applies(line.substring(4).trim())) offAt = depth; continue; }
            if (line.startsWith("!#else")) { if (offAt == depth) offAt = 0; else if (offAt == 0) offAt = depth; continue; }
            if (line.startsWith("!#endif")) { if (offAt == depth) offAt = 0; depth = Math.max(0, depth - 1); continue; }
            if (offAt != 0 || line.isEmpty() || line.charAt(0) == '!' || line.charAt(0) == '[' && line.endsWith("]")) continue;
            add(line);
        }
    }

    /** The conditions in uBlock's lists, answered for a phone browser built on Chromium. */
    private static boolean applies(String condition) {
        for (String either : condition.split("\\|\\|")) {
            boolean all = true;
            for (String part : either.split("&&")) {
                String p = part.replaceAll("[()\\s]", "");
                boolean not = p.startsWith("!");
                if (not) p = p.substring(1);
                boolean yes = p.equals("env_chromium") || p.equals("env_mobile") || p.equals("true");
                if (yes == not) all = false;
            }
            if (all) return true;
        }
        return false;
    }

    private static final String[] NOT_CSS = {"+js(", ":style(", ":remove", ":has-text(", ":upward(", ":matches-", ":xpath(", ":min-text-length(",
            ":others(", ":watch-attr(", ":-abp-", ":contains(", ":nth-ancestor(", ":if(", ":if-not(", ":shadow(", "{", "}", "^script", "^responseheader"};

    private void add(String line) {
        int at = line.indexOf('#');
        while (at >= 0) {
            String rest = line.substring(at);
            if (rest.startsWith("##") || rest.startsWith("#@#")) {
                boolean isKeep = rest.startsWith("#@#");
                addHiding(line.substring(0, at), rest.substring(isKeep ? 3 : 2).trim(), isKeep);
                return;
            }
            if (rest.startsWith("#?#") || rest.startsWith("#$#") || rest.startsWith("#%#") || rest.startsWith("#@?#") || rest.startsWith("#@$#")) { skipped++; return; }
            at = line.indexOf('#', at + 1);
        }
        NetRule r = NetRule.parse(line);
        if (r == null) { skipped++; return; }
        if (r.allow) { allow.add(r); return; }
        String d = r.plainDomain();
        if (d != null && (r.types & Type.NORMAL) == Type.NORMAL && !r.has(NetRule.IMPORTANT)) {
            (r.has(NetRule.THIRD) ? webThird : web).add(d);
            if ((r.types & (Type.POPUP | Type.DOCUMENT)) != 0) popups.add(d);
        } else if (d != null && (r.types & Type.NORMAL) == 0) {
            popups.add(d);
        } else {
            block.add(r);
        }
    }

    private void addHiding(String sites, String selector, boolean isKeep) {
        for (String bad : NOT_CSS) if (selector.contains(bad)) { skipped++; return; }
        if (selector.isEmpty() || selector.indexOf('\n') >= 0) return;
        List<String> yes = new ArrayList<>(), no = new ArrayList<>();
        for (String d : sites.toLowerCase(java.util.Locale.ROOT).split(",")) {
            d = d.trim();
            if (d.isEmpty()) continue;
            if (d.startsWith("/")) { skipped++; return; }
            if (d.startsWith("~")) no.add(d.substring(1)); else yes.add(d);
        }
        if (yes.isEmpty()) (isKeep ? generalKeep : general).add(selector);
        int id = -1;
        if (!yes.isEmpty() || !no.isEmpty()) id = idOf(selector);
        for (String d : yes) (isKeep ? keep : hide).add(new long[]{Hash.of(d), id});
        for (String d : no) keep.add(new long[]{Hash.of(d), id});
    }

    private int idOf(String selector) {
        Integer known = selectorId.get(selector);
        if (known != null) return known;
        int id = selectorId.size();
        selectorId.put(selector, id);
        byte[] b = selector.getBytes(StandardCharsets.UTF_8);
        pool.write(b, 0, b.length);
        offsets.add(pool.size());
        return id;
    }

    private static HideRules.Table table(List<long[]> pairs) {
        pairs.sort((a, b) -> a[0] != b[0] ? Long.compare(a[0], b[0]) : Long.compare(a[1], b[1]));
        long[] site = new long[pairs.size()];
        int[] sel = new int[site.length];
        for (int i = 0; i < site.length; i++) { site[i] = pairs.get(i)[0]; sel[i] = (int) pairs.get(i)[1]; }
        return new HideRules.Table(site, sel);
    }

    static boolean simpleName(String s) {
        if (s.length() < 2 || s.charAt(0) != '.' && s.charAt(0) != '#') return false;
        for (int i = 1; i < s.length(); i++) {
            char c = s.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '-')) return false;
        }
        return true;
    }

    public Lists make(long now) {
        general.removeAll(generalKeep);
        List<String> names = new ArrayList<>(), complex = new ArrayList<>();
        for (String s : general) (simpleName(s) ? names : complex).add(s);
        java.util.Collections.sort(complex);
        StringBuilder css = new StringBuilder();
        for (String s : complex) css.append(s).append(HideRules.OFF);
        int[] off = new int[offsets.size()];
        for (int i = 0; i < off.length; i++) off[i] = offsets.get(i);
        HideRules hiding = new HideRules(NetRule.hashes(names), css.toString(), pool.toByteArray(), off, table(hide), table(keep));
        return new Lists(now, DomainSet.of(phone, phone.size()), DomainSet.of(web, web.size()), DomainSet.of(webThird, webThird.size()),
                DomainSet.of(popups, popups.size()), new NetRules(block), new NetRules(allow), hiding);
    }

    public static void save(Lists lists, File to) throws IOException {
        File part = new File(to.getPath() + ".part");
        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(new FileOutputStream(part), 1 << 16))) { lists.write(out); }
        if (!part.renameTo(to)) throw new IOException("could not replace " + to);
    }

    /** Build use: ListMaker out.bin made-time [-d domains.txt]... [filters.txt]... */
    public static void main(String[] args) throws IOException {
        ListMaker m = new ListMaker();
        boolean domains = false;
        for (int i = 2; i < args.length; i++) {
            if (args[i].equals("-d")) { domains = true; continue; }
            try (Reader r = new InputStreamReader(new FileInputStream(args[i]), StandardCharsets.UTF_8)) {
                if (domains) m.addDomains(r); else m.addFilters(r);
            }
            domains = false;
        }
        Lists l = m.make(Long.parseLong(args[1]));
        save(l, new File(args[0]));
        System.out.println("phone domains " + l.phone.size() + ", web domains " + l.web.size() + "+" + l.webThird.size() + ", popup domains " + l.popups.size()
                + ", block rules " + l.block.size() + " (always tried " + l.block.looseCount() + "), allow rules " + l.allow.size() + " (always tried " + l.allow.looseCount() + ")"
                + ", hide names " + l.hiding.simpleNames.length + ", hide everywhere " + l.hiding.everywhere.split("\n").length
                + ", site selectors " + (l.hiding.offset.length - 1) + ", skipped " + m.skipped);
    }
}
