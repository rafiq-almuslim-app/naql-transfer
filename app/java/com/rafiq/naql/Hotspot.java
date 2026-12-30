package com.rafiq.naql;

import android.content.Context;
import android.net.wifi.WifiConfiguration;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.util.Collections;

/**
 * The receiving phone turns itself into a Wi-Fi access point with no user action at all.
 * Android hands back the network name, the password and the address, which we put in the QR code.
 */
public final class Hotspot {

    public interface Cb {
        void onReady(String ssid, String pass, String ip);

        void onFailed(String why);
    }

    private WifiManager.LocalOnlyHotspotReservation reservation;
    private boolean starting;

    public boolean isRunning() {
        return reservation != null;
    }

    public void start(Context ctx, final Cb cb) {
        if (Build.VERSION.SDK_INT < 26) {
            cb.onFailed("أندرويد أقدم من ٨ — مفيش نقطة اتصال تلقائية");
            return;
        }
        if (reservation != null) return;
        if (starting) return;
        starting = true;
        final WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) {
            starting = false;
            cb.onFailed("مفيش واي فاي");
            return;
        }
        try {
            wm.startLocalOnlyHotspot(new WifiManager.LocalOnlyHotspotCallback() {
                @Override
                public void onStarted(WifiManager.LocalOnlyHotspotReservation r) {
                    starting = false;
                    reservation = r;
                    String ssid = "";
                    String pass = "";
                    try {
                        WifiConfiguration c = r.getWifiConfiguration();
                        if (c != null) {
                            ssid = c.SSID == null ? "" : c.SSID;
                            pass = c.preSharedKey == null ? "" : c.preSharedKey;
                        }
                    } catch (Exception ignored) {
                    }
                    if (ssid.startsWith("\"") && ssid.endsWith("\"") && ssid.length() > 1) {
                        ssid = ssid.substring(1, ssid.length() - 1);
                    }
                    if (pass.startsWith("\"") && pass.endsWith("\"") && pass.length() > 1) {
                        pass = pass.substring(1, pass.length() - 1);
                    }
                    if (ssid.isEmpty()) {
                        cb.onFailed("النظام مش بيديني اسم الشبكة — شغّل خدمة الموقع (GPS) وجرّب تاني");
                        return;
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
                    cb.onFailed("النظام رفض تشغيل نقطة الاتصال (كود " + reason + ")");
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (SecurityException e) {
            starting = false;
            cb.onFailed("محتاج إذن الواي فاي والموقع");
        } catch (Exception e) {
            starting = false;
            cb.onFailed(String.valueOf(e.getMessage()));
        }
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
                        || name.equals("wlan1") || name.startsWith("wlan1")) {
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
