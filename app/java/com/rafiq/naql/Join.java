package com.rafiq.naql;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiNetworkSpecifier;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

/**
 * Sending phone: joins the access point the other phone created, straight from the QR code,
 * then keeps all sockets on that network so the transfer never leaks onto mobile data.
 */
public final class Join {

    public interface Cb {
        void onJoined();

        void onFailed(String why);
    }

    private ConnectivityManager.NetworkCallback callback;
    private ConnectivityManager cm;
    private Network bound;

    public void join(Context ctx, String ssid, String pass, final Cb cb) {
        if (Build.VERSION.SDK_INT < 29) {
            cb.onFailed("الإصدار ده من أندرويد مش بيدعم الانضمام التلقائي للشبكة");
            return;
        }
        if (ssid == null || ssid.isEmpty()) {
            cb.onFailed("الكود مفيهوش اسم شبكة");
            return;
        }
        cm = (ConnectivityManager) ctx.getApplicationContext().getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) {
            cb.onFailed("مفيش مدير شبكة");
            return;
        }
        WifiNetworkSpecifier.Builder b = new WifiNetworkSpecifier.Builder().setSsid(ssid);
        if (pass != null && !pass.isEmpty()) b.setWpa2Passphrase(pass);
        NetworkRequest req = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .setNetworkSpecifier(b.build())
                .build();

        final Handler main = new Handler(Looper.getMainLooper());
        callback = new ConnectivityManager.NetworkCallback() {
            @Override
            public void onAvailable(final Network network) {
                bound = network;
                try {
                    cm.bindProcessToNetwork(network);
                } catch (Exception ignored) {
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onJoined();
                    }
                });
            }

            @Override
            public void onUnavailable() {
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onFailed("الشبكة مش متاحة — جرّب تمسح الكود تاني");
                    }
                });
            }
        };
        try {
            cm.requestNetwork(req, callback, 45000);
        } catch (SecurityException e) {
            cb.onFailed("محتاج إذن الواي فاي");
        } catch (Exception e) {
            cb.onFailed(String.valueOf(e.getMessage()));
        }
    }

    public void leave(Context ctx) {
        try {
            if (cm != null) {
                cm.bindProcessToNetwork(null);
                if (callback != null) cm.unregisterNetworkCallback(callback);
            }
        } catch (Exception ignored) {
        }
        callback = null;
        bound = null;
    }
}
