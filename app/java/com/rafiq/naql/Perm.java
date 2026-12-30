package com.rafiq.naql;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.List;

/** Runtime permissions the transfer needs, shaped by Android version. */
public final class Perm {

    public static String[] needed() {
        List<String> p = new ArrayList<String>();
        p.add(Manifest.permission.READ_CONTACTS);
        p.add(Manifest.permission.WRITE_CONTACTS);
        p.add(Manifest.permission.READ_CALL_LOG);
        p.add(Manifest.permission.WRITE_CALL_LOG);
        p.add(Manifest.permission.READ_SMS);
        p.add(Manifest.permission.SEND_SMS);
        p.add(Manifest.permission.RECEIVE_SMS);
        if (Build.VERSION.SDK_INT >= 33) {
            p.add(Manifest.permission.READ_MEDIA_IMAGES);
            p.add(Manifest.permission.READ_MEDIA_VIDEO);
            p.add(Manifest.permission.READ_MEDIA_AUDIO);
            p.add(Manifest.permission.POST_NOTIFICATIONS);
            p.add(Manifest.permission.NEARBY_WIFI_DEVICES);
        } else {
            p.add(Manifest.permission.READ_EXTERNAL_STORAGE);
            p.add(Manifest.permission.ACCESS_FINE_LOCATION);
            if (Build.VERSION.SDK_INT <= 28) p.add(Manifest.permission.WRITE_EXTERNAL_STORAGE);
        }
        return p.toArray(new String[0]);
    }

    public static boolean missing(Activity a) {
        for (String p : needed()) {
            if (a.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return true;
        }
        return false;
    }

    public static void request(Activity a, int code) {
        List<String> ask = new ArrayList<String>();
        for (String p : needed()) {
            if (a.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) ask.add(p);
        }
        if (ask.isEmpty()) return;
        a.requestPermissions(ask.toArray(new String[0]), code);
    }

    private Perm() {}
}
