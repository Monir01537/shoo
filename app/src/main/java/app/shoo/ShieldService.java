package app.shoo;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.VpnService;
import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.service.quicksettings.TileService;
import android.system.ErrnoException;
import android.system.Os;
import android.system.OsConstants;
import android.system.StructPollfd;
import android.util.Log;
import app.shoo.engine.DnsPacket;
import app.shoo.engine.DomainSet;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.FileDescriptor;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Blocks ad servers for the whole phone. Only name requests pass through here, never the traffic itself,
 * so it costs almost no battery and no speed. Nothing leaves the phone except the normal name requests.
 */
public final class ShieldService extends VpnService {
    private static final String STOP = "app.shoo.STOP", RELOAD = "app.shoo.RELOAD";
    private static final String ME = "10.187.0.1", NAMES = "10.187.0.2";
    private static final int MTU = 1500;

    private static volatile ShieldService active;
    static volatile String privateDns; // Set when Android sends name requests around the shield.
    private static final ArrayDeque<String> RECENT = new ArrayDeque<>();

    private final ThreadPoolExecutor askers = new ThreadPoolExecutor(12, 12, 15, TimeUnit.SECONDS, new LinkedBlockingQueue<>(256));
    private volatile List<InetAddress> servers = Collections.emptyList();
    private volatile Network network;
    private ConnectivityManager.NetworkCallback watcher;
    private Tunnel tunnel;
    private volatile long lastComplaint = -10_000;

    static boolean isOn() { return active != null; }
    static void start(Context c) { c.startForegroundService(new Intent(c, ShieldService.class)); }
    static void stop(Context c) { if (isOn()) c.startService(new Intent(c, ShieldService.class).setAction(STOP)); }
    static void reload(Context c) { if (isOn()) c.startService(new Intent(c, ShieldService.class).setAction(RELOAD)); }

    static List<String> recent() { synchronized (RECENT) { return new ArrayList<>(RECENT); } }

    @Override public void onCreate() {
        super.onCreate();
        askers.allowCoreThreadTimeOut(true);
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        String action = intent == null ? null : intent.getAction();
        if (STOP.equals(action)) { Store.setShieldOn(false); close(); stopSelf(); return START_NOT_STICKY; }
        startForeground(1, notice());
        if (tunnel == null || RELOAD.equals(action)) {
            if (!open()) { Store.setShieldOn(false); close(); stopSelf(); return START_NOT_STICKY; }
        }
        Store.setShieldOn(true);
        return START_STICKY;
    }

    @Override public void onRevoke() { Store.setShieldOn(false); close(); stopSelf(); }
    @Override public void onDestroy() { close(); askers.shutdownNow(); super.onDestroy(); }

    private Notification notice() {
        PendingIntent home = PendingIntent.getActivity(this, 0, new Intent(this, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent off = PendingIntent.getService(this, 1, new Intent(this, ShieldService.class).setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, App.CHANNEL).setSmallIcon(R.drawable.ic_shield).setContentTitle("Phone shield is on")
                .setContentIntent(home).setOngoing(true).setShowWhen(false)
                .addAction(new Notification.Action.Builder(null, "Turn off", off).build()).build();
    }

    private boolean open() {
        Builder b = new Builder().setSession("Shoo").setMtu(MTU).setBlocking(false)
                .addAddress(ME, 30).addDnsServer(NAMES).addRoute(NAMES, 32)
                .allowFamily(OsConstants.AF_INET).allowFamily(OsConstants.AF_INET6)
                .setConfigureIntent(PendingIntent.getActivity(this, 2, new Intent(this, HomeActivity.class), PendingIntent.FLAG_IMMUTABLE));
        if (Build.VERSION.SDK_INT >= 29) b.setMetered(false);
        List<String> skip = new ArrayList<>(Store.skipApps());
        skip.add(getPackageName()); // Shoo's browser does its own, finer blocking.
        for (String app : skip) try { b.addDisallowedApplication(app); } catch (PackageManager.NameNotFoundException ignored) {}
        ParcelFileDescriptor fd;
        try { fd = b.establish(); } catch (RuntimeException e) { Log.w(App.TAG, "Shield could not start", e); return false; }
        if (fd == null) return false;
        Tunnel old = tunnel;
        try { tunnel = new Tunnel(fd); } catch (ErrnoException e) { return false; }
        tunnel.start();
        if (old != null) old.end();
        active = this;
        if (watcher == null) {
            watcher = new Watcher();
            // Android reports the shield itself as this app's normal network, so ask for the real ones by name.
            getSystemService(ConnectivityManager.class).registerNetworkCallback(new NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET).addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN).build(), watcher);
        }
        tellTile();
        Log.i(App.TAG, "shield on");
        return true;
    }

    /** Follows the Wi-Fi and mobile networks below the shield and keeps the best one. */
    private final class Watcher extends ConnectivityManager.NetworkCallback {
        private final Map<Network, LinkProperties> links = new HashMap<>();
        private final Map<Network, NetworkCapabilities> powers = new HashMap<>();

        @Override public synchronized void onLinkPropertiesChanged(Network n, LinkProperties p) { links.put(n, p); choose(); }
        @Override public synchronized void onCapabilitiesChanged(Network n, NetworkCapabilities c) { powers.put(n, c); choose(); }
        @Override public synchronized void onLost(Network n) { links.remove(n); powers.remove(n); choose(); }

        private int rank(NetworkCapabilities c) {
            if (c == null) return 0;
            int r = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) ? 10 : 1;
            if (c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) return r + 3;
            return c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? r + 2 : r;
        }

        private void choose() {
            Network best = null;
            for (Network n : links.keySet()) if (best == null || rank(powers.get(n)) > rank(powers.get(best))) best = n;
            LinkProperties p = best == null ? null : links.get(best);
            List<InetAddress> names = p == null ? Collections.emptyList() : new ArrayList<>(p.getDnsServers());
            if (Build.VERSION.SDK_INT >= 28) privateDns = p == null ? null : p.getPrivateDnsServerName();
            if (best != null && best.equals(network) && names.equals(servers)) return;
            network = best;
            servers = names;
            Log.i(App.TAG, "network " + best + ", name servers " + names);
        }
    }

    private void close() {
        if (watcher != null) { getSystemService(ConnectivityManager.class).unregisterNetworkCallback(watcher); watcher = null; }
        if (tunnel != null) { tunnel.end(); tunnel = null; Log.i(App.TAG, "shield off"); }
        if (active == this) active = null;
        Store.save();
        stopForeground(true);
        tellTile();
    }

    private void tellTile() { TileService.requestListeningState(this, new android.content.ComponentName(this, ShieldTile.class)); }

    /** Reads requests from the phone's apps until it is told to end. */
    private final class Tunnel extends Thread {
        private final ParcelFileDescriptor fd;
        private final FileOutputStream out;
        private final FileDescriptor[] bell = Os.pipe();
        private volatile boolean open = true;

        Tunnel(ParcelFileDescriptor fd) throws ErrnoException {
            super("shield");
            this.fd = fd;
            this.out = new FileOutputStream(fd.getFileDescriptor());
        }

        void end() {
            open = false;
            try { Os.write(bell[1], new byte[]{1}, 0, 1); } catch (ErrnoException | IOException ignored) {}
        }

        @Override public void run() {
            DomainSet none = DomainSet.EMPTY;
            byte[] buffer = new byte[MTU + 100];
            int sinceSave = 0;
            FileInputStream in = new FileInputStream(fd.getFileDescriptor());
            StructPollfd tun = new StructPollfd(), ring = new StructPollfd();
            tun.fd = fd.getFileDescriptor();
            ring.fd = bell[0];
            tun.events = ring.events = (short) OsConstants.POLLIN;
            StructPollfd[] both = {tun, ring};
            try {
                while (open) {
                    try { Os.poll(both, -1); } catch (ErrnoException e) { if (e.errno == OsConstants.EINTR) continue; throw e; }
                    if (!open || ring.revents != 0) break;
                    if ((tun.revents & (OsConstants.POLLERR | OsConstants.POLLHUP | OsConstants.POLLNVAL)) != 0) break;
                    int n;
                    try { n = in.read(buffer); } catch (IOException e) { if (open) { Thread.yield(); continue; } break; }
                    if (n <= 0) continue;
                    DnsPacket q = DnsPacket.read(buffer, n);
                    if (q == null) continue;
                    if (q.isTcp()) { write(q.refuseTcp()); continue; }
                    app.shoo.engine.Lists lists = Rules.get(ShieldService.this);
                    if ((lists == null ? none : lists.phone).covers(q.name) && !Store.isAllowed(q.name)) {
                        write(q.blocked());
                        Store.countBlocked();
                        synchronized (RECENT) {
                            RECENT.remove(q.name);
                            RECENT.addFirst(q.name);
                            if (RECENT.size() > 200) RECENT.removeLast();
                        }
                        if (++sinceSave >= 50) { sinceSave = 0; Store.save(); }
                    } else {
                        try { askers.execute(() -> ask(q)); } catch (RejectedExecutionException e) { write(q.failed()); }
                    }
                }
            } catch (ErrnoException e) {
                Log.w(App.TAG, "Shield stopped reading", e);
            } finally {
                synchronized (this) {
                    open = false;
                    try { fd.close(); } catch (IOException ignored) {}
                }
                for (FileDescriptor f : bell) try { Os.close(f); } catch (ErrnoException ignored) {}
            }
        }

        synchronized void write(byte[] packet) {
            if (packet == null || !open) return;
            try { out.write(packet); } catch (IOException e) { if (open) Log.w(App.TAG, "An answer was lost: " + e.getMessage()); }
        }

        /** Asks the network's own name servers, each once, then a public one. */
        private void ask(DnsPacket q) {
            byte[] question = q.question();
            List<InetAddress> all = new ArrayList<>(servers);
            try { all.add(InetAddress.getByAddress(new byte[]{9, 9, 9, 9})); } catch (IOException ignored) {}
            StringBuilder why = new StringBuilder();
            for (InetAddress server : all) {
                if (!open) return;
                Network n = network;
                try (DatagramSocket s = new DatagramSocket()) {
                    if (n != null) n.bindSocket(s);
                    s.setSoTimeout(2000);
                    s.connect(new InetSocketAddress(server, 53));
                    s.send(new DatagramPacket(question, question.length));
                    byte[] reply = new byte[4096];
                    DatagramPacket r = new DatagramPacket(reply, reply.length);
                    do { r.setLength(reply.length); s.receive(r); } while (!q.isReply(reply, r.getLength()));
                    if (DnsPacket.isCut(reply)) {
                        byte[] whole = askTcp(server, n, question);
                        if (whole != null && q.isReply(whole, whole.length)) { write(q.answer(whole, whole.length, MTU - 28)); return; }
                    }
                    write(q.answer(reply, r.getLength(), MTU - 28));
                    return;
                } catch (IOException | RuntimeException e) { why.append(' ').append(server.getHostAddress()).append(": ").append(e); }
            }
            long now = android.os.SystemClock.elapsedRealtime();
            if (now - lastComplaint > 10_000) { lastComplaint = now; Log.w(App.TAG, "no name server answered:" + why); }
            write(q.failed());
        }

        private byte[] askTcp(InetAddress server, Network n, byte[] question) {
            try (Socket s = new Socket()) {
                if (n != null) n.bindSocket(s);
                s.connect(new InetSocketAddress(server, 53), 2000);
                s.setSoTimeout(2000);
                DataOutputStream o = new DataOutputStream(s.getOutputStream());
                byte[] framed = new byte[question.length + 2];
                framed[0] = (byte) (question.length >> 8);
                framed[1] = (byte) question.length;
                System.arraycopy(question, 0, framed, 2, question.length);
                o.write(framed);
                DataInputStream i = new DataInputStream(s.getInputStream());
                byte[] reply = new byte[i.readUnsignedShort()];
                i.readFully(reply);
                return reply;
            } catch (IOException e) { return null; }
        }
    }
}
