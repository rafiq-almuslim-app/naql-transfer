package com.rafiq.naql;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Method;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;
import java.util.concurrent.Executor;

/**
 * The receiving phone turns itself into a Wi-Fi access point with no user action at all.
 * Android hands back the network name, the password and the address, which go into the QR code.
 *
 * The 5 GHz band is requested through reflection: the public builder class is missing from some
 * SDK stubs, so it is looked up on the device and skipped silently when it is not there.
 */
public final class Hotspot {

    public interface Cb {
        void onReady(String ssid, String pass, String ip);

        void onFailed(String why);
    }

    private WifiManager.LocalOnlyHotspotReservation reservation;
    private boolean starting;
    /** "5" or "2.4": which band the access point ended up on. */
    public static volatile String usedBand = "";

    private String mySsid = "";
    private String myPass = "";
    private Context appCtx;
    private Cb cb;

    public boolean isRunning() {
        return reservation != null;
    }

    public void start(Context ctx, Cb callback) {
        this.appCtx = ctx.getApplicationContext();
        this.cb = callback;
        if (Build.VERSION.SDK_INT < 26) {
            callback.onFailed("أندرويد أقدم من ٨ — مفيش نقطة اتصال تلقائية");
            return;
        }
        if (reservation != null || starting) return;
        starting = true;
        mySsid = "Naql-" + (1000 + (int) (Math.random() * 8999));
        myPass = "naql" + (100000 + (int) (Math.random() * 899999));
        if (!tryBand5()) {
            startDefault();
        }
    }

    private WifiManager wm() {
        return (WifiManager) appCtx.getSystemService(Context.WIFI_SERVICE);
    }

    private WifiManager.LocalOnlyHotspotCallback makeCallback(final boolean canFallback) {
        return new WifiManager.LocalOnlyHotspotCallback() {
            @Override
            public void onStarted(WifiManager.LocalOnlyHotspotReservation r) {
                starting = false;
                reservation = r;
                String ssid = mySsid;
                String pass = myPass;
                try {
                    Object sc = null;
                    if (Build.VERSION.SDK_INT >= 30) {
                        Method m = r.getClass().getMethod("getSoftApConfiguration");
                        sc = m.invoke(r);
                    }
                    if (sc != null) {
                        Method gs = sc.getClass().getMethod("getSsid");
                        Method gp = sc.getClass().getMethod("getPassphrase");
                        String s1 = (String) gs.invoke(sc);
                        String p1 = (String) gp.invoke(sc);
                        if (s1 != null && !s1.isEmpty()) ssid = s1;
                        if (p1 != null && !p1.isEmpty()) pass = p1;
                    } else {
                        WifiConfiguration c = r.getWifiConfiguration();
                        if (c != null) {
                            if (c.SSID != null) ssid = strip(c.SSID);
                            if (c.preSharedKey != null) pass = strip(c.preSharedKey);
                        }
                    }
                } catch (Exception ignored) {
                }
                cb.onReady(ssid, pass, hotspotIp());
            }

            @Override
            public void onStopped() {
                starting = false;
                reservation = null;
            }

            @Override
            public void onFailed(int reason) {
                starting = false;
                if (canFallback) {
                    startDefault();
                    return;
                }
                cb.onFailed("النظام رفض تشغيل نقطة الاتصال (كود " + reason + ")");
            }
        };
    }

    private boolean tryBand5() {
        if (Build.VERSION.SDK_INT < 30) return false;
        try {
            usedBand = "5";
            Class<?> cfgClass = Class.forName("android.net.wifi.SoftApConfiguration");
            Class<?> builderClass = Class.forName("android.net.wifi.SoftApConfiguration$Builder");
            int band5;
            try {
                band5 = cfgClass.getField("BAND_5GHZ").getInt(null);
            } catch (Exception e) {
                return false;
            }
            int secWpa2 = cfgClass.getField("SECURITY_TYPE_WPA2_PSK").getInt(null);
            Object builder = builderClass.getConstructor().newInstance();
            builderClass.getMethod("setSsid", String.class).invoke(builder, mySsid);
            builderClass.getMethod("setPassphrase", String.class, int.class).invoke(builder, myPass, secWpa2);
            builderClass.getMethod("setBand", int.class).invoke(builder, band5);
            Object cfg = builderClass.getMethod("build").invoke(builder);

            Method start = WifiManager.class.getMethod("startLocalOnlyHotspot",
                    cfgClass, Executor.class, WifiManager.LocalOnlyHotspotCallback.class);
            start.invoke(wm(), cfg, appCtx.getMainExecutor(), makeCallback(true));
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void startDefault() {
        if (usedBand.isEmpty()) usedBand = "2.4";
        WifiManager w = wm();
        if (w == null) {
            starting = false;
            cb.onFailed("مفيش واي فاي");
            return;
        }
        try {
            w.startLocalOnlyHotspot(makeCallback(false), new Handler(Looper.getMainLooper()));
        } catch (SecurityException e) {
            starting = false;
            cb.onFailed("محتاج إذن الواي فاي والموقع");
        } catch (Exception e) {
            starting = false;
            cb.onFailed(String.valueOf(e.getMessage()));
        }
    }

    private static String strip(String v) {
        if (v.startsWith("\"") && v.endsWith("\"") && v.length() > 1) return v.substring(1, v.length() - 1);
        return v;
    }

    public void stop() {
        if (reservation != null) {
            try {
                reservation.close();
            } catch (Exception ignored) {
            }
            reservation = null;
        }
    }

    /** Address of the access point itself, e.g. 192.168.43.1. */
    public static String hotspotIp() {
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String name = ni.getName() == null ? "" : ni.getName();
                if (name.startsWith("ap") || name.startsWith("swlan") || name.startsWith("softap")
                        || name.startsWith("wlan1")) {
                    for (InetAddress a : Collections.list(ni.getInetAddresses())) {
                        if (a instanceof Inet4Address && !a.isLoopbackAddress()) return a.getHostAddress();
                    }
                }
            }
        } catch (Exception ignored) {
        }
        return "192.168.43.1";
    }
}
