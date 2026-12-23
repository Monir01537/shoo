package app.shoo.engine;

import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.Arrays;
import java.util.Set;

/** Everything Shoo knows about ads, ready to use. Safe to share between threads: nothing changes after loading. */
public final class Lists {
    static final int MAGIC = 0x53484F31; // "SHO1"

    public final long made;
    public final DomainSet phone;
    final DomainSet web, webThird, popups;
    final NetRules block, allow;
    final HideRules hiding;

    Lists(long made, DomainSet phone, DomainSet web, DomainSet webThird, DomainSet popups, NetRules block, NetRules allow, HideRules hiding) {
        this.made = made;
        this.phone = phone;
        this.web = web;
        this.webThird = webThird;
        this.popups = popups;
        this.block = block;
        this.allow = allow;
        this.hiding = hiding;
    }

    public int ruleCount() {
        return phone.size() + web.size() + webThird.size() + block.size() + hiding.simpleNames.length + hiding.offset.length - 1;
    }

    /** Guards against using a download that was cut short. */
    public boolean looksComplete() { return phone.size() > 50_000 && web.size() > 20_000 && block.size() > 2_000 && hiding.simpleNames.length > 5_000; }

    /** Should a page be stopped from loading this? */
    public boolean blocks(Request q) {
        if (q.host.isEmpty()) return false;
        NetRule rule = null;
        boolean hit = false;
        if ((q.types & Type.NORMAL) != 0) {
            // The phone list is broader, so inside a page it only counts for other companies' servers.
            hit = web.covers(q.host) || q.thirdParty && (webThird.covers(q.host) || phone.covers(q.host));
        }
        if (!hit) { rule = block.find(q); hit = rule != null; }
        if (!hit) return false;
        if (rule != null && rule.has(NetRule.IMPORTANT)) return true;
        return allow.find(q) == null || block.find(q, NetRule.IMPORTANT) != null;
    }

    /** Should a new window or a jump to another site be stopped? */
    public boolean blocksJump(String url, String fromUrl) {
        Request q = new Request(url, fromUrl, Type.POPUP | Type.DOCUMENT);
        if (q.host.isEmpty() || !q.thirdParty) return false;
        if (!(popups.covers(q.host) || web.covers(q.host) || webThird.covers(q.host) || phone.covers(q.host) || block.find(q) != null)) return false;
        return allow.find(q) == null;
    }

    /** CSS that hides the ads of one page. */
    public PageHiding hidingFor(String pageUrl) {
        Request page = new Request(pageUrl, pageUrl, Type.DOCUMENT);
        int flags = allow.pageFlags(page);
        if ((flags & NetRule.ELEM_HIDE) != 0 || allow.find(page) != null) return new PageHiding("", false, null);
        String site = hiding.siteCss(page.pageScopes);
        boolean general = (flags & NetRule.GENERIC_HIDE) == 0;
        if (!general) return new PageHiding(site, false, null);
        Set<String> kept = hiding.kept(page.pageScopes);
        String every = hiding.everywhere;
        if (!kept.isEmpty()) {
            StringBuilder b = new StringBuilder(every.length());
            for (String line : every.split("\n")) {
                int cut = line.length() - (HideRules.OFF.length() - 1);
                if (cut > 0 && !kept.contains(line.substring(0, cut))) b.append(line).append('\n');
            }
            every = b.toString();
        }
        return new PageHiding(site + every, true, kept);
    }

    public static final class PageHiding {
        public final String css;
        public final boolean general;
        final Set<String> kept;
        PageHiding(String css, boolean general, Set<String> kept) { this.css = css; this.general = general; this.kept = kept; }
    }

    /** From class names (.x) and ids (#x) seen on a page, the CSS for those that are ads. */
    public String cssForNames(PageHiding page, String[] names) {
        if (!page.general) return "";
        StringBuilder css = new StringBuilder();
        for (String n : names)
            if (n.length() > 1 && hiding.hidesName(n) && !page.kept.contains(n)) css.append(escape(n)).append(HideRules.OFF);
        return css.toString();
    }

    /** Names come from the page itself, so nothing except a plain name may reach the CSS. */
    private static String escape(String name) {
        StringBuilder b = new StringBuilder().append(name.charAt(0));
        for (int i = 1; i < name.length(); i++) {
            char c = name.charAt(i);
            boolean plain = c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c == '_' || c == '-' || c >= 0x80 || i > 1 && c >= '0' && c <= '9';
            if (plain) b.append(c); else b.append('\\').append(Integer.toHexString(c)).append(' ');
        }
        return b.toString();
    }

    void write(DataOutputStream out) throws IOException {
        out.writeInt(MAGIC);
        out.writeLong(made);
        for (DomainSet d : Arrays.asList(phone, web, webThird, popups)) d.write(out);
        block.write(out);
        allow.write(out);
        hiding.write(out);
        out.writeInt(MAGIC);
    }

    public static Lists read(DataInputStream in) throws IOException {
        if (in.readInt() != MAGIC) throw new IOException("not a Shoo list");
        long made = in.readLong();
        Lists l = new Lists(made, DomainSet.read(in), DomainSet.read(in), DomainSet.read(in), DomainSet.read(in),
                NetRules.read(in, false), NetRules.read(in, true), HideRules.read(in));
        if (in.readInt() != MAGIC) throw new IOException("list is cut off");
        return l;
    }
}
