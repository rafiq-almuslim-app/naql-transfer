package com.rafiq.naql;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

import com.rafiq.naql.core.Item;
import com.rafiq.naql.core.Receiver;
import com.rafiq.naql.core.Sender;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;

/**
 * Keeps the transfer alive with the screen off: a foreground service holding the Wi-Fi lock,
 * the wake lock and the socket session.
 */
public final class TransferService extends Service {

    public static final int PORT = 8988;
    public static final int RELAY_PORT = 8991;

    public static final int IDLE = 0;
    public static final int WAITING = 1;
    public static final int CONNECTED = 2;
    public static final int TRANSFERRING = 3;
    public static final int DONE = 4;
    public static final int ERROR = 5;

    public static volatile int state = IDLE;
    public static volatile boolean receiving;
    public static volatile String peer = "";
    public static volatile String current = "";
    public static volatile String error = "";
    public static volatile String summary = "";
    public static volatile int planned;
    public static volatile int itemsDone;
    public static volatile int itemsSkipped;
    public static volatile long doneBytes;
    public static volatile long totalBytes;
    public static volatile double speed;
    public static volatile boolean paused;

    public static volatile ArrayList<Item> pendingItems;
    public static volatile com.rafiq.naql.core.Sender activeSender;
    public static volatile String sendHost = "";
    public static volatile int sendPort = PORT;
    public static volatile String localIp = "";
    public static volatile boolean serverBound;

    private static final int NOTIF_ID = 4211;
    private static final String CHANNEL = "naql_transfer";
    private static final String ACTION_RECEIVE = "com.rafiq.naql.RECEIVE";
    private static final String ACTION_SEND = "com.rafiq.naql.SEND";
    private static final String ACTION_STOP = "com.rafiq.naql.STOP";

    private Receiver receiver;
    private TcpRelay relay;
    private Sender sender;
    private Thread senderThread;
    private Thread beacon;
    private PowerManager.WakeLock wake;
    private WifiManager.WifiLock wifiLock;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private long lastTickBytes;
    private long lastTickAt;

    public static void startReceive(Context c) {
        Intent i = new Intent(c, TransferService.class);
        i.setAction(ACTION_RECEIVE);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            try { c.startService(i); } catch (Exception ignored) {}
        }
    }

    public static void startSend(Context c) {
        Intent i = new Intent(c, TransferService.class);
        i.setAction(ACTION_SEND);
        try {
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i); else c.startService(i);
        } catch (Exception e) {
            try { c.startService(i); } catch (Exception ignored) {}
        }
    }

    public static void stopSession(Context c) {
        Intent i = new Intent(c, TransferService.class);
        i.setAction(ACTION_STOP);
        c.startService(i);
    }

    public static void resetState() {
        state = IDLE;
        peer = "";
        current = "";
        error = "";
        summary = "";
        planned = 0;
        itemsDone = 0;
        itemsSkipped = 0;
        doneBytes = 0;
        totalBytes = 0;
        speed = 0;
        paused = false;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        INSTANCE = this;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (Build.VERSION.SDK_INT >= 26 && nm != null) {
            NotificationChannel ch = new NotificationChannel(CHANNEL, "نقل البيانات", NotificationManager.IMPORTANCE_LOW);
            ch.setShowBadge(false);
            nm.createNotificationChannel(ch);
        }
        startForeground(NOTIF_ID, buildNotification());
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) {
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "naql:transfer");
            wake.setReferenceCounted(false);
            wake.acquire(60 * 60 * 1000L);
        }
        WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
        if (wm != null) {
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "naql:wifi");
            wifiLock.setReferenceCounted(false);
            wifiLock.acquire();
        }
        localIp = localIp();
        handler.post(ticker);
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        String action = intent == null ? null : intent.getAction();
        if (ACTION_RECEIVE.equals(action)) {
            startReceiveSession();
        } else if (ACTION_SEND.equals(action)) {
            startSendSession();
        } else if (ACTION_STOP.equals(action)) {
            shutdown();
            stopSelf();
        }
        return START_NOT_STICKY;
    }

    private void startReceiveSession() {
        if (receiver != null) return;
        receiving = true;
        resetState();
        Importer.reset();
        AndroidStore.failed = 0;
        AndroidStore.lastFailure = "";
        state = WAITING;
        receiver = new Receiver(PORT, Build.MODEL, new AndroidStore(this), new Receiver.Listener() {
            @Override public void onPeer(String name) {
                peer = name;
                state = CONNECTED;
                notifyUpdate();
            }
            @Override public void onPlan(int count, long bytes) {
                planned = count;
                totalBytes = bytes;
                state = TRANSFERRING;
                notifyUpdate();
            }
            @Override public void onProgress(long received, long total, String item) {
                doneBytes = received;
                totalBytes = total;
                current = item;
                state = TRANSFERRING;
            }
            @Override public void onItemDone(Item it, boolean skipped) {
                if (skipped) itemsSkipped++; else itemsDone++;
            }
            @Override public void onFinished(int stored, int skipped, long bytes) {
                itemsDone = stored;
                itemsSkipped = skipped;
                doneBytes = bytes;
                summary = Importer.summary();
                if (summary.trim().isEmpty()) {
                    summary = "مفيش حاجة جديدة — " + skipped + " عنصر موجود بالفعل";
                }
                if (AndroidStore.failed > 0) {
                    summary = summary + "\n" + AndroidStore.failed + " عنصر مش اتنقل — هيتكرر في المحاولة الجاية";
                }
                state = DONE;
                notifyUpdate();
            }
            @Override public void onError(Exception e) {
                if (state == TRANSFERRING || state == CONNECTED) {
                    error = String.valueOf(e.getMessage());
                    state = ERROR;
                    notifyUpdate();
                }
            }
        });
        try {
            receiver.start();
            relay = new TcpRelay();
            relay.start(RELAY_PORT, PORT);
            serverBound = true;
            beacon = Lan.beacon(Build.MODEL, PORT, null);
        } catch (Exception e) {
            serverBound = false;
            error = "مش قادر أفتح الاتصال: " + e.getMessage();
            state = ERROR;
        }
        notifyUpdate();
    }

    private void startSendSession() {
        final ArrayList<Item> items = pendingItems;
        if (items == null || items.isEmpty()) {
            error = "مفيش حاجة تتنقل";
            state = ERROR;
            return;
        }
        receiving = false;
        resetState();
        activeSender = null;
        state = CONNECTED;
        notifyUpdate();
        final String host = sendHost;
        final int port = sendPort;
        senderThread = new Thread(new Runnable() {
            @Override public void run() {
                sender = new Sender(host, new int[]{port, PORT, RELAY_PORT}, Build.MODEL, items, new Sender.Source() {
                    @Override public java.io.InputStream open(Item it) throws java.io.IOException {
                        try {
                            return DataCollector.open(TransferService.this, it);
                        } catch (Exception e) {
                            throw new java.io.IOException(e.getMessage());
                        }
                    }
                }, 8, new Sender.Listener() {
                    @Override public void onPeer(String name) { peer = name; }
                    @Override public void onPlan(int toSend, int skipped, long bytes) {
                        planned = toSend;
                        itemsSkipped = skipped;
                        totalBytes = bytes;
                        state = TRANSFERRING;
                        notifyUpdate();
                    }
                    @Override public void onProgress(long d, long t, String item) {
                        doneBytes = d;
                        totalBytes = t;
                        current = item;
                    }
                    @Override public void onItemDone(Item it, boolean skipped) {
                        if (!skipped) itemsDone++;
                    }
                    @Override public void onFinished(Sender.Result r) {
                        itemsDone = r.stored;
                        itemsSkipped = r.skipped;
                        doneBytes = r.bytes;
                        summary = r.stored > 0 ? (r.stored + " ملف اتنقل")
                                : ("مفيش حاجة جديدة — " + r.skipped + " عنصر موجود بالفعل على الجهاز التاني");
                        state = DONE;
                        notifyUpdate();
                    }
                    @Override public void onError(Exception e) {
                        if (state == DONE) return;
                        String msg = String.valueOf(e.getMessage());
                        if (msg.startsWith("CONNECT")) {
                            error = NetDiag.test(host);
                        } else {
                            error = msg;
                        }
                        state = ERROR;
                        notifyUpdate();
                    }
                });
                activeSender = sender;
                sender.run();
                activeSender = null;
            }
        }, "naql-sender");
        senderThread.start();
    }

    public static void togglePause() {
        paused = !paused;
        TransferService svc = INSTANCE;
        if (svc != null && svc.sender != null) {
            if (paused) svc.sender.pause(); else svc.sender.resume();
        }
    }

    private static volatile TransferService INSTANCE;

    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            com.rafiq.naql.core.Sender live = activeSender;
            if (live != null) {
                doneBytes = live.bytesDone();
                totalBytes = live.bytesTotal();
            }
            if (lastTickAt > 0 && now > lastTickAt) {
                double inst = (doneBytes - lastTickBytes) / ((now - lastTickAt) / 1000.0);
                speed = speed == 0 ? inst : speed * 0.6 + inst * 0.4;
            }
            lastTickBytes = doneBytes;
            lastTickAt = now;
            if (state == TRANSFERRING || state == CONNECTED) notifyUpdate();
            handler.postDelayed(this, 900);
        }
    };

    private void notifyUpdate() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            try {
                nm.notify(NOTIF_ID, buildNotification());
            } catch (Exception ignored) {
            }
        }
    }

    private Notification buildNotification() {
        Intent open = new Intent(this, MainActivity.class);
        open.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        PendingIntent pi = PendingIntent.getActivity(this, 0, open,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);
        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) b = new Notification.Builder(this, CHANNEL);
        else b = new Notification.Builder(this);
        b.setSmallIcon(android.R.drawable.stat_sys_download_done);
        b.setContentTitle(receiving ? "بيتم استقبال البيانات" : "بيتم إرسال البيانات");
        String text;
        if (state == TRANSFERRING && totalBytes > 0) {
            int pct = (int) (doneBytes * 100 / Math.max(1, totalBytes));
            text = pct + "% • " + Ui.speed(speed) + " • " + itemsDone + " ملف";
            b.setProgress(100, pct, false);
        } else if (state == WAITING) {
            text = "مستني الجهاز التاني...";
        } else if (state == DONE) {
            text = "خلص النقل";
        } else {
            text = "شغّال";
        }
        b.setContentText(text);
        b.setContentIntent(pi);
        Intent stopIntent = new Intent(this, TransferService.class);
        stopIntent.setAction(ACTION_STOP);
        PendingIntent stopPi = PendingIntent.getService(this, 1, stopIntent,
                Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                        : PendingIntent.FLAG_UPDATE_CURRENT);
        b.addAction(new Notification.Action.Builder(android.R.drawable.ic_menu_close_clear_cancel, "إنهاء", stopPi).build());
        b.setOngoing(true);
        b.setOnlyAlertOnce(true);
        return b.build();
    }

    @Override
    public void onDestroy() {
        shutdown();
        super.onDestroy();
    }

    private void shutdown() {
        INSTANCE = null;
        serverBound = false;
        handler.removeCallbacks(ticker);
        try { if (receiver != null) receiver.stop(); } catch (Exception ignored) {}
        receiver = null;
        activeSender = null;
        try { if (sender != null) sender.cancel(); } catch (Exception ignored) {}
        sender = null;
        if (beacon != null) beacon.interrupt();
        beacon = null;
        if (wake != null && wake.isHeld()) wake.release();
        if (wifiLock != null && wifiLock.isHeld()) wifiLock.release();
        try { stopForeground(true); } catch (Exception ignored) {}
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    /** Prefers the Wi-Fi address: that is the one the other phone can actually reach. */
    public static String localIp() {
        try {
            String wifi = "";
            String p2p = "";
            String other = "";
            java.util.List<NetworkInterface> ifs = Collections.list(NetworkInterface.getNetworkInterfaces());
            for (NetworkInterface ni : ifs) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName();
                for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                    if (!(a instanceof Inet4Address) || a.isLoopbackAddress()) continue;
                    String ip = a.getHostAddress();
                    if (name.startsWith("wlan") && wifi.isEmpty()) wifi = ip;
                    else if (name.startsWith("p2p") && p2p.isEmpty()) p2p = ip;
                    else if (other.isEmpty()) other = ip;
                }
            }
            if (!wifi.isEmpty()) return wifi;
            if (!p2p.isEmpty()) return p2p;
            return other;
        } catch (Exception e) {
            return "";
        }
    }
}
