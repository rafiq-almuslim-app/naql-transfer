package com.rafiq.naql;

import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;

/**
 * Same-network fallback: the receiving phone shouts "I'm here" on the local network,
 * the sending phone hears it and connects straight to its IP. No router admin, no internet.
 */
public final class Lan {

    public static final int BEACON_PORT = 8990;
    public static final int BOOT_PORT = 8989;

    public interface PeerSeen {
        void onPeer(String ip, String name, int port);
    }

    public static Thread beacon(final String name, final int port, final Runnable onErr) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                DatagramSocket s = null;
                try {
                    s = new DatagramSocket();
                    s.setBroadcast(true);
                    byte[] body = ("NAQL1|" + name + "|" + port).getBytes("UTF-8");
                    while (!Thread.currentThread().isInterrupted()) {
                        for (InetAddress target : broadcastTargets()) {
                            try {
                                DatagramPacket p = new DatagramPacket(body, body.length, target, BEACON_PORT);
                                s.send(p);
                            } catch (Exception ignored) {
                            }
                        }
                        Thread.sleep(1200);
                    }
                } catch (Exception e) {
                    if (onErr != null) onErr.run();
                } finally {
                    if (s != null) s.close();
                }
            }
        }, "naql-beacon");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** 255.255.255.255 plus each interface's own subnet broadcast: some phones drop the global one. */
    private static java.util.List<InetAddress> broadcastTargets() {
        java.util.List<InetAddress> out = new java.util.ArrayList<InetAddress>();
        try {
            out.add(InetAddress.getByName("255.255.255.255"));
        } catch (Exception ignored) {
        }
        try {
            java.util.Enumeration<java.net.NetworkInterface> ifs = java.net.NetworkInterface.getNetworkInterfaces();
            while (ifs.hasMoreElements()) {
                java.net.NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                for (java.net.InterfaceAddress ia : ni.getInterfaceAddresses()) {
                    InetAddress b = ia.getBroadcast();
                    if (b != null) out.add(b);
                }
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static Thread listen(final PeerSeen cb) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                DatagramSocket s = null;
                try {
                    s = new DatagramSocket(null);
                    s.setReuseAddress(true);
                    s.bind(new InetSocketAddress(BEACON_PORT));
                    byte[] buf = new byte[512];
                    while (!Thread.currentThread().isInterrupted()) {
                        DatagramPacket p = new DatagramPacket(buf, buf.length);
                        s.receive(p);
                        String line = new String(p.getData(), 0, p.getLength(), "UTF-8");
                        String[] parts = line.split("\\|");
                        if (parts.length >= 3 && "NAQL1".equals(parts[0])) {
                            int port;
                            try { port = Integer.parseInt(parts[2]); } catch (Exception e) { port = 8988; }
                            cb.onPeer(p.getAddress().getHostAddress(), parts[1], port);
                        }
                    }
                } catch (Exception ignored) {
                } finally {
                    if (s != null) s.close();
                }
            }
        }, "naql-lan-listen");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Group owner side: the other phone tells us its IP here so we can connect to it. */
    public static Thread bootstrap(final String[] holder) {
        Thread t = new Thread(new Runnable() {
            @Override public void run() {
                java.net.ServerSocket ss = null;
                try {
                    ss = new java.net.ServerSocket(BOOT_PORT);
                    java.net.Socket s = ss.accept();
                    java.io.BufferedReader r = new java.io.BufferedReader(
                            new java.io.InputStreamReader(s.getInputStream(), "UTF-8"));
                    String ip = r.readLine();
                    if (ip != null) holder[0] = ip.trim();
                    s.close();
                } catch (Exception ignored) {
                } finally {
                    if (ss != null) try { ss.close(); } catch (Exception ignored) {}
                }
            }
        }, "naql-boot");
        t.setDaemon(true);
        t.start();
        return t;
    }

    public static void announce(String ownerIp, String myIp) {
        try {
            Socket s = new Socket();
            s.connect(new InetSocketAddress(ownerIp, BOOT_PORT), 4000);
            s.getOutputStream().write((myIp + "\n").getBytes("UTF-8"));
            s.getOutputStream().flush();
            s.close();
        } catch (Exception ignored) {
        }
    }

    private Lan() {}
}
