import com.rafiq.naql.core.*;

import java.io.*;
import java.security.MessageDigest;
import java.util.*;

/** Loopback exercise of the transfer core: framing, dedupe, resume, parallel data connections. */
public final class TestCore {

    static final class FileStore implements Store {
        final File done;
        final File part;
        FileStore(File root) {
            done = new File(root, "done");
            part = new File(root, "part");
            done.mkdirs();
            part.mkdirs();
        }
        @Override public boolean exists(Item it) {
            return new File(done, it.id).exists();
        }
        @Override public File part(Item it) {
            return new File(part, it.id + ".part");
        }
        @Override public void complete(Item it, File p) throws Exception {
            File target = new File(done, it.id);
            if (!p.renameTo(target)) throw new IOException("rename failed");
        }
    }

    static String sha(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = new FileInputStream(f);
        byte[] b = new byte[65536];
        int n;
        while ((n = in.read(b)) > 0) md.update(b, 0, n);
        in.close();
        StringBuilder sb = new StringBuilder();
        for (byte x : md.digest()) sb.append(String.format("%02x", x));
        return sb.toString();
    }

    public static void main(String[] args) throws Exception {
        File root = new File(args.length > 0 ? args[0] : "/tmp/naql-test");
        deleteTree(root);
        File srcDir = new File(root, "src");
        File storeDir = new File(root, "store");
        srcDir.mkdirs();
        storeDir.mkdirs();

        Random rnd = new Random(42);
        List<Item> items = new ArrayList<Item>();
        for (int i = 0; i < 40; i++) {
            int size = 1024 + rnd.nextInt(3 * 1024 * 1024);
            File f = new File(srcDir, "f" + i + ".bin");
            FileOutputStream out = new FileOutputStream(f);
            byte[] buf = new byte[65536];
            int written = 0;
            while (written < size) {
                rnd.nextBytes(buf);
                int w = Math.min(buf.length, size - written);
                out.write(buf, 0, w);
                written += w;
            }
            out.close();
            items.add(new Item("id" + i, Item.CAT_IMAGE, "key" + i, f.getName(), "Pictures/Naql", f.length(), 1000 + i));
        }

        FileStore store = new FileStore(storeDir);

        // simulate an item already on the receiving phone
        new File(store.done, items.get(3).id).createNewFile();
        // simulate a half-finished transfer of another item
        File partial = store.part(items.get(7));
        FileOutputStream pout = new FileOutputStream(partial);
        FileInputStream pin = new FileInputStream(new File(srcDir, items.get(7).name));
        byte[] head = new byte[100000];
        int h = pin.read(head);
        pout.write(head, 0, h);
        pout.close();
        pin.close();

        final Receiver[] recvHolder = new Receiver[1];
        final List<String> events = Collections.synchronizedList(new ArrayList<String>());
        Receiver recv = new Receiver(0, "جهاز الاستقبال", store, new Receiver.Listener() {
            @Override public void onPeer(String name) { events.add("peer:" + name); }
            @Override public void onPlan(int count, long bytes) { events.add("plan:" + count + ":" + bytes); }
            @Override public void onProgress(long received, long total, String cur) {}
            @Override public void onItemDone(Item it, boolean skipped) {}
            @Override public void onFinished(int stored, int skipped, long bytes) { events.add("finished:" + stored + ":" + skipped + ":" + bytes); }
            @Override public void onError(Exception e) { events.add("error:" + e); e.printStackTrace(); }
        });
        recvHolder[0] = recv;
        recv.start();
        int port = recv.getPort();
        System.out.println("receiver listening on " + port);

        final File srcDirF = srcDir;
        Sender.Source source = new Sender.Source() {
            @Override public InputStream open(Item it) throws IOException {
                return new FileInputStream(new File(srcDirF, it.name));
            }
        };

        long t0 = System.currentTimeMillis();
        Sender sender = new Sender("127.0.0.1", port, "جهاز الإرسال", items, source, 4, new Sender.Listener() {
            @Override public void onPeer(String name) { events.add("sendpeer:" + name); }
            @Override public void onPlan(int toSend, int skipped, long bytes) { events.add("sendplan:" + toSend + ":" + skipped + ":" + bytes); }
            @Override public void onProgress(long d, long t, String c) {}
            @Override public void onItemDone(Item it, boolean skipped) {}
            @Override public void onFinished(Sender.Result r) { events.add("sendfinished:" + r.stored + ":" + r.skipped + ":" + r.bytes); }
            @Override public void onError(Exception e) { events.add("senderror:" + e); e.printStackTrace(); }
        });
        Sender.Result r1 = sender.run();
        long dt = System.currentTimeMillis() - t0;

        int okCount = 0;
        int bad = 0;
        long totalBytes = 0;
        for (int ii = 0; ii < items.size(); ii++) {
            Item it = items.get(ii);
            if (ii == 3) { continue; } // pre-seeded as already present
            File dst = new File(store.done, it.id);
            if (!dst.exists()) { System.out.println("MISSING " + it.name); bad++; continue; }
            totalBytes += it.size;
            if (!sha(dst).equals(sha(new File(srcDir, it.name)))) { System.out.println("CORRUPT " + it.name); bad++; }
            else okCount++;
        }
        System.out.println("run1 stored=" + r1.stored + " skipped=" + r1.skipped + " bad=" + bad + " ok=" + okCount
                + " bytes=" + totalBytes + " ms=" + dt + " MBps=" + String.format("%.1f", totalBytes / 1048576.0 / (dt / 1000.0)));
        System.out.println("events1=" + events);

        // second run: everything must be skipped
        final List<String> events2 = Collections.synchronizedList(new ArrayList<String>());
        Sender sender2 = new Sender("127.0.0.1", port, "جهاز الإرسال", items, source, 4, new Sender.Listener() {
            @Override public void onPeer(String name) {}
            @Override public void onPlan(int toSend, int skipped, long bytes) { events2.add("plan:" + toSend + ":" + skipped); }
            @Override public void onProgress(long d, long t, String c) {}
            @Override public void onItemDone(Item it, boolean skipped) {}
            @Override public void onFinished(Sender.Result r) { events2.add("finished:" + r.stored + ":" + r.skipped); }
            @Override public void onError(Exception e) { events2.add("error:" + e); }
        });
        Sender.Result r2 = sender2.run();
        System.out.println("run2 stored=" + r2.stored + " skipped=" + r2.skipped + " events2=" + events2);

        // ---- phase 3: simulate a dropped Wi-Fi link, then resume on a second attempt ----
        FileStore store2 = new FileStore(new File(root, "store2"));
        final Receiver recv2 = new Receiver(0, "recv2", store2, new Receiver.Listener() {
            @Override public void onPeer(String n) {}
            @Override public void onPlan(int c, long b) {}
            @Override public void onProgress(long r, long t, String c) {}
            @Override public void onItemDone(Item it, boolean sk) {}
            @Override public void onFinished(int s, int k, long b) {}
            @Override public void onError(Exception e) {}
        });
        recv2.start();
        int port2 = recv2.getPort();
        Sender s3 = new Sender("127.0.0.1", port2, "s", items, source, 4, new Sender.Listener() {
            @Override public void onPeer(String n) {}
            @Override public void onPlan(int a, int b, long c) {}
            @Override public void onProgress(long d, long t, String c) {}
            @Override public void onItemDone(Item it, boolean sk) {}
            @Override public void onFinished(Sender.Result r) {}
            @Override public void onError(Exception e) {}
        });
        Thread t3 = new Thread(new Runnable() { @Override public void run() { s3.run(); } });
        t3.start();
        Thread.sleep(45);
        s3.cancel();
        t3.join(8000);
        long partBytes = 0;
        File[] parts = new File(new File(root, "store2"), "part").listFiles();
        if (parts != null) for (File f : parts) partBytes += f.length();
        int doneAfterDrop = new File(new File(root, "store2"), "done").listFiles().length;
        System.out.println("after drop: partial bytes=" + partBytes + " completed=" + doneAfterDrop);

        long t4 = System.currentTimeMillis();
        Sender s4 = new Sender("127.0.0.1", port2, "s", items, source, 4, new Sender.Listener() {
            @Override public void onPeer(String n) {}
            @Override public void onPlan(int a, int b, long c) {}
            @Override public void onProgress(long d, long t, String c) {}
            @Override public void onItemDone(Item it, boolean sk) {}
            @Override public void onFinished(Sender.Result r) {}
            @Override public void onError(Exception e) { System.out.println("resume error: " + e); }
        });
        Sender.Result r4 = s4.run();
        long dt4 = System.currentTimeMillis() - t4;
        int bad2 = 0;
        for (Item it : items) {
            File dst = new File(store2.done, it.id);
            if (!dst.exists() || !sha(dst).equals(sha(new File(srcDir, it.name)))) bad2++;
        }
        System.out.println("resume run: stored=" + r4.stored + " skipped=" + r4.skipped + " bad=" + bad2
                + " bytes=" + r4.bytes + " ms=" + dt4 + " MBps=" + String.format("%.1f", r4.bytes / 1048576.0 / (dt4 / 1000.0)));
        recv2.stop();
        recv.stop();
        boolean pass = bad == 0 && bad2 == 0 && r1.stored == 39 && r1.skipped == 1 && r2.stored == 0 && r2.skipped == 40;
        System.out.println(pass ? "RESULT PASS" : "RESULT FAIL");
        if (!pass) System.exit(1);
    }

    static void deleteTree(File f) {
        File[] kids = f.listFiles();
        if (kids != null) for (File k : kids) deleteTree(k);
        f.delete();
    }
}
