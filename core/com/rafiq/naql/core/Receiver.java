package com.rafiq.naql.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

/** Receiving end: hosts the session, decides skip/resume per item, writes bytes and imports. */
public final class Receiver {

    /** Anything at or below this size is buffered in memory instead of going through a part file. */
    public static final int MEM_LIMIT = 512 * 1024;

    public interface Listener {
        void onPeer(String name);
        void onPlan(int count, long bytes);
        void onProgress(long received, long total, String currentItem);
        void onItemDone(Item it, boolean skipped);
        void onFinished(int stored, int skipped, long bytes);
        void onError(Exception e);
    }

    private final int port;
    private final Store store;
    private final Listener listener;
    private final String deviceName;

    private volatile ServerSocket server;
    private volatile boolean running;
    private Thread acceptThread;
    private volatile Session session;
    private final List<Socket> sockets = new ArrayList<Socket>();

    public Receiver(int port, String deviceName, Store store, Listener listener) {
        this.port = port;
        this.deviceName = deviceName;
        this.store = store;
        this.listener = listener;
    }

    public int getPort() {
        ServerSocket s = server;
        return s == null ? port : s.getLocalPort();
    }

    public void start() throws IOException {
        server = new ServerSocket(port);
        server.setReuseAddress(true);
        running = true;
        acceptThread = new Thread(new Runnable() {
            @Override public void run() { acceptLoop(); }
        }, "naql-accept");
        acceptThread.start();
    }

    public void stop() {
        running = false;
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        synchronized (sockets) {
            for (Socket s : sockets) try { s.close(); } catch (IOException ignored) {}
            sockets.clear();
        }
        if (acceptThread != null) acceptThread.interrupt();
    }

    private void acceptLoop() {
        while (running) {
            try {
                final Socket s = server.accept();
                s.setTcpNoDelay(true);
                s.setReceiveBufferSize(1024 * 1024);
                synchronized (sockets) { sockets.add(s); }
                Thread t = new Thread(new Runnable() {
                    @Override public void run() { handle(s); }
                }, "naql-conn");
                t.start();
            } catch (IOException e) {
                if (running && listener != null) listener.onError(e);
                return;
            }
        }
    }

    private void handle(Socket s) {
        try {
            InputStream in = new BufferedInputStream(s.getInputStream(), 1024 * 1024);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 64 * 1024);
            Map<String, Object> first = Wire.readLine(in);
            if (first == null) { s.close(); return; }
            String t = Wire.str(first, "t", "");
            if ("hello".equals(t)) {
                control(in, out, first);
            } else if ("conn".equals(t)) {
                data(in, out);
            } else {
                s.close();
            }
        } catch (Exception e) {
            if (running && listener != null) listener.onError(e);
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    private void control(InputStream in, OutputStream out, Map<String, Object> hello) throws Exception {
        String peer = Wire.str(hello, "name", "جهاز");
        if (listener != null) listener.onPeer(peer);
        Map<String, Object> ack = new LinkedHashMap<String, Object>();
        ack.put("t", "helloAck");
        ack.put("name", deviceName);
        Wire.writeLine(out, ack);

        Map<String, Object> mstart = Wire.readLine(in);
        if (mstart == null) return;
        int n = (int) Wire.num(mstart, "n", 0);
        final long declaredTotal = Wire.num(mstart, "total", 0);

        Session sess = new Session();
        session = sess;

        for (int i = 0; i < n; i++) {
            Map<String, Object> line = Wire.readLine(in);
            if (line == null) return;
            Item it = Item.fromMap(line);
            sess.items.put(it.id, it);
        }
        Map<String, Object> mend = Wire.readLine(in); // "mend"
        if (mend == null) return;

        long total = 0;
        int count = 0;
        for (Item it : sess.items.values()) {
            boolean skip = false;
            long from = 0;
            try {
                skip = store.exists(it);
                if (!skip) {
                    File p = store.part(it);
                    if (p != null && p.exists()) {
                        from = p.length();
                        if (from > it.size) from = 0;
                    }
                }
            } catch (Exception e) {
                skip = false;
            }
            if (skip) {
                sess.skipped.add(it.id);
            } else {
                count++;
                total += Math.max(0, it.size - from);
            }
            Map<String, Object> plan = new LinkedHashMap<String, Object>();
            plan.put("t", "plan");
            plan.put("id", it.id);
            plan.put("skip", skip);
            plan.put("from", from);
            Wire.writeLine(out, plan);
        }
        Map<String, Object> pe = new LinkedHashMap<String, Object>();
        pe.put("t", "planend");
        Wire.writeLine(out, pe);

        sess.totalBytes = declaredTotal > 0 ? declaredTotal : total;
        sess.planned = count;
        sess.controlOut = out;
        sess.open = true;
        if (listener != null) listener.onPlan(count, total);

        // wait for the sender's finish line
        while (true) {
            Map<String, Object> m = Wire.readLine(in);
            if (m == null) return;
            if ("finish".equals(Wire.str(m, "t", ""))) {
                // give data connections a moment to finish their acks
                long deadline = System.currentTimeMillis() + 30000;
                while (sess.activeData.get() > 0 && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50);
                }
                Map<String, Object> done = new LinkedHashMap<String, Object>();
                done.put("t", "done");
                done.put("stored", sess.stored.get());
                done.put("skipped", sess.skipped.size());
                done.put("bytes", sess.received.get());
                Wire.writeLine(out, done);
                if (listener != null) listener.onFinished((int) sess.stored.get(), sess.skipped.size(), sess.received.get());
                return;
            }
        }
    }

    private void data(InputStream in, OutputStream out) throws Exception {
        Session sess = session;
        if (sess == null) throw new IOException("no session");
        sess.activeData.incrementAndGet();
        RandomAccessFile raf = null;
        Item openItem = null;
        java.io.ByteArrayOutputStream memBuf = null;
        Item memItem = null;
        try {
            while (true) {
                Map<String, Object> m = Wire.readLine(in);
                if (m == null) break;
                String t = Wire.str(m, "t", "");
                if ("put".equals(t)) {
                    String id = Wire.str(m, "id", "");
                    long off = Wire.num(m, "off", 0);
                    int len = (int) Wire.num(m, "len", 0);
                    Item it = sess.items.get(id);
                    if (it == null) throw new IOException("unknown item " + id);
                    boolean inMemory = it.size <= MEM_LIMIT && off == 0;
                    if (inMemory) {
                        if (memItem == null || !memItem.id.equals(id)) {
                            if (raf != null) { raf.close(); raf = null; openItem = null; }
                            memBuf = new java.io.ByteArrayOutputStream((int) Math.max(1024, it.size));
                            memItem = it;
                        }
                    } else {
                        memBuf = null;
                        memItem = null;
                        if (raf == null || openItem == null || !openItem.id.equals(id)) {
                            if (raf != null) raf.close();
                            File p = store.part(it);
                            raf = new RandomAccessFile(p, "rw");
                            openItem = it;
                        }
                        raf.seek(off);
                    }
                    byte[] buf = new byte[Math.min(len, Sender.CHUNK)];
                    int remaining = len;
                    while (remaining > 0) {
                        int want = Math.min(buf.length, remaining);
                        int got = in.read(buf, 0, want);
                        if (got < 0) throw new IOException("eof mid chunk");
                        if (memBuf != null) memBuf.write(buf, 0, got);
                        else raf.write(buf, 0, got);
                        remaining -= got;
                        sess.received.addAndGet(got);
                        if (listener != null) listener.onProgress(sess.received.get(), sess.totalBytes, it.name);
                    }
                } else if ("putend".equals(t)) {
                    String id = Wire.str(m, "id", "");
                    Item it = sess.items.get(id);
                    if (raf != null) { raf.close(); raf = null; openItem = null; }
                    if (it == null) throw new IOException("unknown item " + id);
                    if (memBuf != null && memItem != null && memItem.id.equals(id)) {
                        byte[] data = memBuf.toByteArray();
                        memBuf = null;
                        memItem = null;
                        if (data.length != it.size) throw new IOException("size mismatch " + it.name);
                        store.completeBytes(it, data);
                    } else {
                        File p = store.part(it);
                        long len = p.length();
                        if (len != it.size) throw new IOException("size mismatch " + it.name + " " + len + "/" + it.size);
                        store.complete(it, p);
                    }
                    sess.stored.incrementAndGet();
                    if (listener != null) listener.onItemDone(it, false);
                    Map<String, Object> ok = new LinkedHashMap<String, Object>();
                    ok.put("t", "putok");
                    ok.put("id", id);
                    Wire.writeLine(out, ok);
                }
            }
        } finally {
            if (raf != null) try { raf.close(); } catch (IOException ignored) {}
            sess.activeData.decrementAndGet();
        }
    }

    private static final class Session {
        final Map<String, Item> items = new LinkedHashMap<String, Item>();
        final Set<String> skipped = new HashSet<String>();
        final AtomicLong received = new AtomicLong();
        final AtomicLong stored = new AtomicLong();
        final java.util.concurrent.atomic.AtomicInteger activeData = new java.util.concurrent.atomic.AtomicInteger();
        volatile long totalBytes;
        volatile int planned;
        volatile OutputStream controlOut;
        volatile boolean open;
    }

    public static String localAddressHint() {
        try {
            return InetAddress.getLocalHost().getHostAddress();
        } catch (Exception e) {
            return "";
        }
    }
}
