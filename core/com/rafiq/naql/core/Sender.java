package com.rafiq.naql.core;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Sending end. Speaks the Naql protocol over one control connection plus N parallel data
 * connections so a fast Wi-Fi link is actually saturated.
 */
public final class Sender {

    public static final int CHUNK = 1024 * 1024;
    public static final int DEFAULT_CONNS = 8;

    public interface Source {
        InputStream open(Item it) throws IOException;
    }

    public interface Listener {
        void onPeer(String name);
        void onPlan(int toSend, int skipped, long bytes);
        void onProgress(long doneBytes, long totalBytes, String currentItem);
        void onItemDone(Item it, boolean skipped);
        void onFinished(Result r);
        void onError(Exception e);
    }

    public static final class Result {
        public int stored;
        public int skipped;
        public long bytes;
    }

    private final String host;
    private final int port;
    private final int[] ports;
    private volatile int livePort = -1;
    private final List<Item> items;
    private final Source source;
    private final int conns;
    private final Listener listener;
    private final String deviceName;

    private final AtomicLong doneBytes = new AtomicLong();

    /** The socket-written byte count: the only number the UI should trust. */
    public long bytesDone() { return doneBytes.get(); }

    public long bytesTotal() { return totalBytes.get(); }
    private final AtomicLong totalBytes = new AtomicLong();
    private final AtomicInteger storedCount = new AtomicInteger();
    private final AtomicInteger skippedCount = new AtomicInteger();
    private volatile String current = "";
    private final AtomicBoolean paused = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private final List<Item> queue = new ArrayList<Item>();
    private final Map<String, Long> resumeFrom = new LinkedHashMap<String, Long>();
    private int queuePos = 0;

    public Sender(String host, int port, String deviceName, List<Item> items, Source source,
                  int conns, Listener listener) {
        this(host, new int[]{port}, deviceName, items, source, conns, listener);
    }

    public Sender(String host, int[] ports, String deviceName, List<Item> items, Source source,
                  int conns, Listener listener) {
        this.host = host;
        this.ports = (ports == null || ports.length == 0) ? new int[]{8988} : ports;
        this.port = this.ports[0];
        this.deviceName = deviceName;
        this.items = items;
        this.source = source;
        this.conns = Math.max(1, conns);
        this.listener = listener;
    }

    public void pause() { paused.set(true); }

    public void resume() { paused.set(false); }

    public void cancel() { cancelled.set(true); paused.set(false); }

    public Result run() {
        Result r = new Result();
        Socket control = null;
        try {
            control = connect();
            InputStream cin = new BufferedInputStream(control.getInputStream(), 64 * 1024);
            OutputStream cout = new BufferedOutputStream(control.getOutputStream(), 64 * 1024);

            Map<String, Object> hello = new LinkedHashMap<String, Object>();
            hello.put("t", "hello");
            hello.put("v", 1);
            hello.put("name", deviceName);
            Wire.writeLine(cout, hello);
            Map<String, Object> ack = Wire.readLine(cin);
            if (ack == null || !"helloAck".equals(Wire.str(ack, "t", ""))) {
                throw new IOException("no helloAck");
            }
            if (listener != null) listener.onPeer(Wire.str(ack, "name", ""));

            // manifest
            long manifestTotal = 0;
            for (Item it : items) manifestTotal += Math.max(0, it.size);
            Map<String, Object> ms = new LinkedHashMap<String, Object>();
            ms.put("t", "mstart");
            ms.put("n", items.size());
            ms.put("total", manifestTotal);
            Wire.writeLine(cout, ms);
            for (Item it : items) Wire.writeLine(cout, it.toMap());
            Map<String, Object> me = new LinkedHashMap<String, Object>();
            me.put("t", "mend");
            Wire.writeLine(cout, me);

            // plan
            int planned = 0;
            long total = 0;
            while (true) {
                Map<String, Object> p = Wire.readLine(cin);
                if (p == null) throw new IOException("connection lost while planning");
                String t = Wire.str(p, "t", "");
                if ("planend".equals(t)) break;
                if (!"plan".equals(t)) continue;
                String id = Wire.str(p, "id", "");
                Item it = find(id);
                if (it == null) continue;
                if (Wire.bool(p, "skip", false)) {
                    skippedCount.incrementAndGet();
                    if (listener != null) listener.onItemDone(it, true);
                } else {
                    long from = Wire.num(p, "from", 0);
                    resumeFrom.put(id, from);
                    queue.add(it);
                    total += Math.max(0, it.size - from);
                    planned++;
                }
            }
            totalBytes.set(total);
            doneBytes.set(0);
            if (listener != null) listener.onPlan(planned, skippedCount.get(), total);
            if (cancelled.get()) throw new IOException("cancelled");

            final AtomicInteger errors = new AtomicInteger();
            final List<Thread> threads = new ArrayList<Thread>();
            for (int i = 0; i < Math.min(conns, Math.max(1, queue.size())); i++) {
                final int idx = i;
                Thread t = new Thread(new Runnable() {
                    @Override public void run() {
                        try {
                            dataLoop(idx);
                        } catch (Exception e) {
                            errors.incrementAndGet();
                            if (listener != null) listener.onError(e);
                        }
                    }
                }, "naql-data-" + i);
                threads.add(t);
                t.start();
            }
            for (Thread t : threads) t.join();

            if (errors.get() > 0) throw new IOException("data connection failed");

            Map<String, Object> fin = new LinkedHashMap<String, Object>();
            fin.put("t", "finish");
            Wire.writeLine(cout, fin);
            Map<String, Object> done = Wire.readLine(cin);
            if (done == null) throw new IOException("no done");
            r.stored = (int) Wire.num(done, "stored", storedCount.get());
            r.skipped = (int) Wire.num(done, "skipped", skippedCount.get());
            r.bytes = Wire.num(done, "bytes", doneBytes.get());
            if (listener != null) listener.onFinished(r);
            return r;
        } catch (Exception e) {
            if (listener != null) listener.onError(e);
            return r;
        } finally {
            closeQuietly(control);
        }
    }

    private Item find(String id) {
        for (Item it : items) if (it.id.equals(id)) return it;
        return null;
    }

    private Socket connect() throws IOException {
        if (livePort > 0) {
            Socket s = tryPort(livePort);
            if (s != null) return s;
            livePort = -1;
        }
        for (int p : ports) {
            Socket s = tryPort(p);
            if (s != null) {
                livePort = p;
                return s;
            }
        }
        throw new IOException("CONNECT:" + host);
    }

    private Socket tryPort(int p) {
        Socket s = new Socket();
        try {
            s.setTcpNoDelay(true);
            s.setSendBufferSize(1024 * 1024);
            s.connect(new InetSocketAddress(host, p), 6000);
            return s;
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) {}
            return null;
        }
    }

    private Item nextItem() {
        synchronized (queue) {
            if (queuePos >= queue.size()) return null;
            return queue.get(queuePos++);
        }
    }

    private void dataLoop(int idx) throws IOException {
        byte[] chunkBuf = new byte[CHUNK];
        Socket s = connect();
        try {
            s.setSoTimeout(0);
            OutputStream out = new BufferedOutputStream(s.getOutputStream(), 1024 * 1024);
            InputStream in = new BufferedInputStream(s.getInputStream(), 64 * 1024);

            Map<String, Object> conn = new LinkedHashMap<String, Object>();
            conn.put("t", "conn");
            conn.put("i", idx);
            Wire.writeLine(out, conn);

            Item it;
            while ((it = nextItem()) != null) {
                if (cancelled.get()) return;
                long from = resumeFrom.containsKey(it.id) ? resumeFrom.get(it.id) : 0L;
                if (from > it.size) from = 0;
                sendItem(out, in, it, from, chunkBuf);
            }
        } finally {
            closeQuietly(s);
        }
    }

    private void sendItem(OutputStream out, InputStream in, Item it, long from, byte[] buf) throws IOException {
        current = it.name;
        InputStream file = source.open(it);
        try {
            long pos = from;
            if (from > 0) {
                long remaining = from;
                byte[] skipBuf = new byte[64 * 1024];
                while (remaining > 0) {
                    long s = file.skip(remaining);
                    if (s > 0) {
                        remaining -= s;
                        continue;
                    }
                    int r = file.read(skipBuf, 0, (int) Math.min(skipBuf.length, remaining));
                    if (r < 0) throw new IOException("file shorter than expected: " + it.name);
                    remaining -= r;
                }
            }
            while (pos < it.size) {
                while (paused.get() && !cancelled.get()) {
                    try { Thread.sleep(120); } catch (InterruptedException ignored) {}
                }
                if (cancelled.get()) throw new IOException("cancelled");
                int want = (int) Math.min(CHUNK, it.size - pos);
                int got = file.read(buf, 0, want);
                if (got <= 0) throw new IOException("short read on " + it.name);
                Map<String, Object> h = new LinkedHashMap<String, Object>();
                h.put("t", "put");
                h.put("id", it.id);
                h.put("off", pos);
                h.put("len", got);
                Wire.writeLine(out, h);
                out.write(buf, 0, got);
                out.flush();
                pos += got;
                doneBytes.addAndGet(got);
                if (listener != null) listener.onProgress(doneBytes.get(), totalBytes.get(), it.name);
            }
            Map<String, Object> end = new LinkedHashMap<String, Object>();
            end.put("t", "putend");
            end.put("id", it.id);
            Wire.writeLine(out, end);
            Map<String, Object> ok = Wire.readLine(in);
            if (ok == null || !"putok".equals(Wire.str(ok, "t", ""))) {
                throw new IOException("item not acknowledged: " + it.name);
            }
            storedCount.incrementAndGet();
            if (listener != null) listener.onItemDone(it, false);
        } finally {
            try { file.close(); } catch (IOException ignored) {}
        }
    }

    private static void closeQuietly(Socket s) {
        if (s != null) try { s.close(); } catch (IOException ignored) {}
    }
}
