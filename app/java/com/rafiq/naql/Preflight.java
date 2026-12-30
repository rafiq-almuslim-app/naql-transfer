package com.rafiq.naql;

import android.content.Context;
import android.content.Intent;
import android.location.LocationManager;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;

/** Pre-flight checks: Wi-Fi on, and (before Android 13) location on, which Wi-Fi Direct needs. */
public final class Preflight {

    public static boolean wifiOn(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            return wm != null && wm.isWifiEnabled();
        } catch (Exception e) {
            return true;
        }
    }

    public static boolean locationOn(Context c) {
        if (Build.VERSION.SDK_INT >= 33) return true;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            if (lm == null) return true;
            if (Build.VERSION.SDK_INT >= 28) return lm.isLocationEnabled();
            return lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
                    || lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER);
        } catch (Exception e) {
            return true;
        }
    }

    public static Intent wifiSettings() {
        return new Intent(Settings.ACTION_WIFI_SETTINGS);
    }

    public static Intent hotspotSettings() {
        Intent i = new Intent("android.settings.TETHER_SETTINGS");
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    public static Intent locationSettings() {
        return new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS);
    }

    private Preflight() {}
}
