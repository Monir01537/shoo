package app.shoo.engine;

import java.util.Locale;

/** Reads the name requests that apps send, and writes the answers. IPv4 only, because the shield's own address is IPv4. */
public final class DnsPacket {
    public static final int A = 1, AAAA = 28;
    private static final int UDP = 17, TCP = 6;

    final byte[] raw;
    final int ipHeader, length;
    final int dns; // Where the DNS message starts, or -1.
    public final String name;
    public final int type;
    private final int questionEnd;
    private final boolean tcp;

    private DnsPacket(byte[] raw, int length, int ipHeader, boolean tcp, int dns, String name, int type, int questionEnd) {
        this.raw = raw;
        this.length = length;
        this.ipHeader = ipHeader;
        this.tcp = tcp;
        this.dns = dns;
        this.name = name;
        this.type = type;
        this.questionEnd = questionEnd;
    }

    public boolean isTcp() { return tcp; }

    /** Returns null for anything that is not a name request. */
    public static DnsPacket read(byte[] buffer, int length) {
        if (length < 28 || (buffer[0] >> 4 & 15) != 4) return null;
        int ihl = (buffer[0] & 15) * 4, total = u16(buffer, 2);
        if (ihl < 20 || total > length || total < ihl + 8) return null;
        if ((u16(buffer, 6) & 0x3fff) != 0) return null; // Part of a split packet.
        byte[] p = java.util.Arrays.copyOf(buffer, total);
        int protocol = p[9] & 255;
        if (protocol == TCP) return total >= ihl + 20 ? new DnsPacket(p, total, ihl, true, -1, "", 0, 0) : null;
        if (protocol != UDP || u16(p, ihl + 2) != 53) return null;
        int dns = ihl + 8;
        if (total < dns + 17 || (p[dns + 2] & 0x80) != 0 || u16(p, dns + 4) != 1) return null;
        StringBuilder name = new StringBuilder();
        int at = dns + 12;
        while (true) {
            if (at >= total) return null;
            int n = p[at++] & 255;
            if (n == 0) break;
            if (n > 63 || at + n > total || name.length() > 250) return null;
            if (name.length() > 0) name.append('.');
            for (int i = 0; i < n; i++) name.append((char) (p[at + i] & 255));
            at += n;
        }
        if (at + 4 > total) return null;
        return new DnsPacket(p, total, ihl, false, dns, name.toString().toLowerCase(Locale.ROOT), u16(p, at), at + 4);
    }

    /** The bare request, to pass on to the network's own name server. */
    public byte[] question() { return java.util.Arrays.copyOfRange(raw, dns, length); }

    /** "This server is at address zero": apps give up at once and show no ad. */
    public byte[] blocked() {
        int q = questionEnd - dns;
        int address = type == A ? 4 : type == AAAA ? 16 : 0;
        byte[] m = new byte[q + (address > 0 ? 12 + address : 0)];
        System.arraycopy(raw, dns, m, 0, q);
        header(m, 0, address > 0 ? 1 : 0);
        if (address > 0) {
            m[q] = (byte) 0xC0;
            m[q + 1] = 12;
            m[q + 3] = (byte) type;
            m[q + 5] = 1;
            m[q + 9] = 60; // Ask again after a minute, so that allowing a site works soon.
            m[q + 11] = (byte) address;
        }
        return wrap(m, m.length);
    }

    public byte[] failed() {
        byte[] m = java.util.Arrays.copyOfRange(raw, dns, questionEnd);
        header(m, 2, 0);
        return wrap(m, m.length);
    }

    /** Hands on the real answer. An answer that is too long is cut and marked, as the standard asks. */
    public byte[] answer(byte[] message, int size, int most) {
        if (size <= most) return wrap(message, size);
        byte[] m = java.util.Arrays.copyOfRange(raw, dns, questionEnd);
        header(m, 0, 0);
        m[2] |= 2;
        return wrap(m, m.length);
    }

    /** Does this reply belong to the request? */
    public boolean isReply(byte[] m, int size) {
        if (size < 12 || m[0] != raw[dns] || m[1] != raw[dns + 1] || (m[2] & 0x80) == 0) return false;
        int q = questionEnd - dns;
        if (u16(m, 4) == 0) return true;
        if (size < q) return false;
        for (int i = 12; i < q; i++) if (lower(m[i]) != lower(raw[dns + i])) return false;
        return true;
    }

    private static int lower(byte b) { return b >= 'A' && b <= 'Z' ? b + 32 : b; }

    public static boolean isCut(byte[] m) { return (m[2] & 2) != 0; }

    private void header(byte[] m, int code, int answers) {
        m[2] = (byte) (0x80 | (raw[dns + 2] & 1)); // Reply, and keep "please look further".
        m[3] = (byte) (0x80 | code);
        m[4] = 0; m[5] = 1;
        m[6] = 0; m[7] = (byte) answers;
        m[8] = m[9] = m[10] = m[11] = 0;
    }

    private byte[] wrap(byte[] message, int size) {
        byte[] p = new byte[28 + size];
        ip(p, UDP);
        put16(p, 20, 53);
        put16(p, 22, u16(raw, ipHeader));
        put16(p, 24, 8 + size);
        System.arraycopy(message, 0, p, 28, size);
        int sum = checksum(p, 20, p.length, pseudo(p, UDP, 8 + size));
        put16(p, 26, sum == 0 ? 0xffff : sum);
        return p;
    }

    /** The shield speaks UDP only. Refusing TCP at once makes apps go on without waiting. */
    public byte[] refuseTcp() {
        int t = ipHeader, flags = raw[t + 13] & 255;
        if ((flags & 4) != 0) return null; // Never answer a refusal.
        int head = (raw[t + 12] >> 4 & 15) * 4;
        long seq = u32(raw, t + 4), ack = u32(raw, t + 8);
        int data = Math.max(0, length - t - head) + ((flags & 2) != 0 ? 1 : 0) + ((flags & 1) != 0 ? 1 : 0);
        byte[] p = new byte[40];
        ip(p, TCP);
        put16(p, 20, u16(raw, t + 2));
        put16(p, 22, u16(raw, t));
        if ((flags & 16) != 0) { put32(p, 24, ack); p[33] = 4; }
        else { put32(p, 28, seq + data); p[33] = 20; }
        p[32] = 5 << 4;
        put16(p, 36, checksum(p, 20, 40, pseudo(p, TCP, 20)));
        return p;
    }

    private void ip(byte[] p, int protocol) {
        p[0] = 0x45;
        put16(p, 2, p.length);
        p[6] = 0x40;
        p[8] = 64;
        p[9] = (byte) protocol;
        System.arraycopy(raw, 16, p, 12, 4);
        System.arraycopy(raw, 12, p, 16, 4);
        put16(p, 10, checksum(p, 0, 20, 0));
    }

    private static int pseudo(byte[] p, int protocol, int size) {
        return u16(p, 12) + u16(p, 14) + u16(p, 16) + u16(p, 18) + protocol + size;
    }

    static int checksum(byte[] p, int from, int to, int start) {
        long sum = start;
        for (int i = from; i < to; i += 2) sum += (p[i] & 255) << 8 | (i + 1 < to ? p[i + 1] & 255 : 0);
        while (sum >> 16 != 0) sum = (sum & 0xffff) + (sum >> 16);
        return (int) ~sum & 0xffff;
    }

    static int u16(byte[] p, int i) { return (p[i] & 255) << 8 | p[i + 1] & 255; }
    static long u32(byte[] p, int i) { return (long) u16(p, i) << 16 | u16(p, i + 2); }
    private static void put16(byte[] p, int i, int v) { p[i] = (byte) (v >> 8); p[i + 1] = (byte) v; }
    private static void put32(byte[] p, int i, long v) { put16(p, i, (int) (v >> 16)); put16(p, i + 2, (int) v); }
}
