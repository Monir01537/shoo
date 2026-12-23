package app.shoo.engine;

import static org.junit.Assert.*;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.Random;
import org.junit.Test;

public class DnsPacketTest {
    private static byte[] question(String name, int type) {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        b.writeBytes(new byte[]{0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0});
        for (String l : name.split("\\.")) { b.write(l.length()); b.writeBytes(l.getBytes()); }
        b.writeBytes(new byte[]{0, 0, (byte) type, 0, 1});
        return b.toByteArray();
    }

    private static byte[] ip(int protocol, byte[] body) {
        byte[] p = new byte[20 + body.length];
        p[0] = 0x45;
        p[2] = (byte) (p.length >> 8); p[3] = (byte) p.length;
        p[8] = 64; p[9] = (byte) protocol;
        System.arraycopy(new byte[]{10, (byte) 187, 0, 1, 10, (byte) 187, 0, 2}, 0, p, 12, 8);
        System.arraycopy(body, 0, p, 20, body.length);
        return p;
    }

    private static byte[] udp(byte[] dns, int port) {
        byte[] u = new byte[8 + dns.length];
        u[0] = (byte) 0xC0; u[1] = 1; u[3] = (byte) port;
        u[4] = (byte) (u.length >> 8); u[5] = (byte) u.length;
        System.arraycopy(dns, 0, u, 8, dns.length);
        return ip(17, u);
    }

    private static DnsPacket read(byte[] p) { return DnsPacket.read(Arrays.copyOf(p, 1600), p.length); }

    private static void sound(byte[] p) {
        assertEquals("IP checksum", 0, DnsPacket.checksum(p, 0, 20, 0));
        int size = p.length - 20;
        int pseudo = DnsPacket.u16(p, 12) + DnsPacket.u16(p, 14) + DnsPacket.u16(p, 16) + DnsPacket.u16(p, 18) + p[9] + size;
        assertEquals("checksum", 0, DnsPacket.checksum(p, 20, p.length, pseudo));
        assertEquals(p.length, DnsPacket.u16(p, 2));
        assertArrayEquals("goes back to the phone", new byte[]{10, (byte) 187, 0, 2, 10, (byte) 187, 0, 1}, Arrays.copyOfRange(p, 12, 20));
    }

    @Test public void readsAndBlocks() {
        DnsPacket q = read(udp(question("Ads.Example.COM", DnsPacket.A), 53));
        assertEquals("ads.example.com", q.name);
        assertEquals(DnsPacket.A, q.type);
        byte[] a = q.blocked();
        sound(a);
        assertEquals(53, DnsPacket.u16(a, 20));
        assertEquals(0xC001, DnsPacket.u16(a, 22));
        assertEquals(0x1234, DnsPacket.u16(a, 28));
        assertEquals("one answer", 1, DnsPacket.u16(a, 34));
        assertArrayEquals(new byte[]{0, 4, 0, 0, 0, 0}, Arrays.copyOfRange(a, a.length - 6, a.length));
        byte[] six = read(udp(question("a.com", DnsPacket.AAAA), 53)).blocked();
        sound(six);
        assertEquals(a.length + 12 - 10, six.length);
        byte[] other = read(udp(question("a.com", 65), 53)).blocked();
        sound(other);
        assertEquals("no answer for other kinds", 0, DnsPacket.u16(other, 34));
    }

    @Test public void passesAnswersOn() {
        byte[] ask = question("example.com", DnsPacket.A);
        DnsPacket q = read(udp(ask, 53));
        assertArrayEquals(ask, q.question());
        byte[] reply = Arrays.copyOf(ask, ask.length + 16);
        reply[2] = (byte) 0x81;
        assertTrue(q.isReply(reply, reply.length));
        sound(q.answer(reply, reply.length, 1472));
        reply[0]++;
        assertFalse("another request's reply", q.isReply(reply, reply.length));
        reply[0]--;
        reply[14] ^= 1;
        assertFalse("another name", q.isReply(reply, reply.length));
        byte[] cut = q.answer(new byte[3000], 3000, 1472);
        sound(cut);
        assertTrue(DnsPacket.isCut(Arrays.copyOfRange(cut, 28, cut.length)));
        byte[] failed = q.failed();
        sound(failed);
        assertEquals(2, failed[31] & 15);
    }

    @Test public void refusesTcp() {
        byte[] syn = new byte[20];
        syn[0] = (byte) 0xC0; syn[1] = 7; syn[2] = 3; syn[3] = 85; // Port 853, encrypted DNS.
        syn[7] = 9; syn[12] = 0x50; syn[13] = 2;
        DnsPacket q = read(ip(6, syn));
        assertTrue(q.isTcp());
        byte[] r = q.refuseTcp();
        sound(r);
        assertEquals(853, DnsPacket.u16(r, 20));
        assertEquals("reset and acknowledge", 20, r[33]);
        assertEquals(10, DnsPacket.u32(r, 28));
        syn[13] = 4;
        assertNull(read(ip(6, syn)).refuseTcp());
    }

    @Test public void survivesRubbish() {
        assertNull(read(udp(question("a.com", 1), 54)));
        assertNull(DnsPacket.read(new byte[1600], 0));
        Random r = new Random(1);
        byte[] good = udp(question("some.long.name.example.com", 1), 53);
        for (int i = 0; i < 200_000; i++) {
            byte[] p = good.clone();
            for (int k = r.nextInt(6); k >= 0; k--) p[r.nextInt(p.length)] = (byte) r.nextInt();
            int n = r.nextInt(p.length + 1);
            DnsPacket q = DnsPacket.read(Arrays.copyOf(p, 1600), n);
            if (q == null) continue;
            if (q.isTcp()) { q.refuseTcp(); continue; }
            q.blocked(); q.failed(); q.question(); q.isReply(p, n);
        }
    }
}
