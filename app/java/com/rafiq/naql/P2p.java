package com.rafiq.naql;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.wifi.p2p.WifiP2pConfig;
import android.net.wifi.p2p.WifiP2pDevice;
import android.net.wifi.p2p.WifiP2pDeviceList;
import android.net.wifi.p2p.WifiP2pInfo;
import android.net.wifi.p2p.WifiP2pManager;
import android.net.wifi.p2p.WifiP2pManager.ActionListener;
import android.net.wifi.p2p.WifiP2pManager.Channel;
import android.net.wifi.p2p.WifiP2pManager.ConnectionInfoListener;
import android.net.wifi.p2p.WifiP2pManager.PeerListListener;
import android.os.Looper;

import java.util.ArrayList;
import java.util.List;

/** Wi-Fi Direct: direct radio link between the two phones, no router and no internet. */
public final class P2p {

    public interface Listener {
        void onPeers(List<WifiP2pDevice> peers);
        void onGroupReady(boolean isOwner, String ownerIp);
        void onStatus(String status);
        void onError(String message);
    }

    private final Context ctx;
    private final Listener listener;
    private WifiP2pManager manager;
    private Channel channel;
    private BroadcastReceiver receiver;
    private boolean registered;

    private final IntentFilter filter = new IntentFilter();

    public P2p(Context ctx, Listener listener) {
        this.ctx = ctx.getApplicationContext();
        this.listener = listener;
        filter.addAction(WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION);
        filter.addAction(WifiP2pManager.WIFI_P2P_THIS_DEVICE_CHANGED_ACTION);
    }

    public boolean start() {
        try {
            manager = (WifiP2pManager) ctx.getSystemService(Context.WIFI_P2P_SERVICE);
            if (manager == null) {
                listener.onError("الموبايل ده مش بيدعم الواي فاي المباشر");
                return false;
            }
            channel = manager.initialize(ctx, Looper.getMainLooper(), new WifiP2pManager.ChannelListener() {
                @Override public void onChannelDisconnected() {
                    listener.onError("انقطع الاتصال بالواي فاي، جرّب تاني");
                }
            });
            if (channel == null) {
                listener.onError("مش قادر أشغّل الواي فاي المباشر");
                return false;
            }
            receiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent intent) {
                    handle(intent);
                }
            };
            ctx.registerReceiver(receiver, filter);
            registered = true;
            return true;
        } catch (SecurityException e) {
            listener.onError("لازم تسمح بإذن الأجهزة القريبة");
            return false;
        } catch (Exception e) {
            listener.onError("مشكلة في الواي فاي المباشر: " + e.getMessage());
            return false;
        }
    }

    private void handle(Intent intent) {
        String action = intent.getAction();
        if (WifiP2pManager.WIFI_P2P_STATE_CHANGED_ACTION.equals(action)) {
            int state = intent.getIntExtra(WifiP2pManager.EXTRA_WIFI_STATE, -1);
            if (state != WifiP2pManager.WIFI_P2P_STATE_ENABLED) {
                listener.onError("شغّل الواي فاي الأول");
            }
        } else if (WifiP2pManager.WIFI_P2P_PEERS_CHANGED_ACTION.equals(action)) {
            requestPeers();
        } else if (WifiP2pManager.WIFI_P2P_CONNECTION_CHANGED_ACTION.equals(action)) {
            requestInfo();
        }
    }

    public void requestPeers() {
        if (manager == null || channel == null) return;
        try {
            manager.requestPeers(channel, new PeerListListener() {
                @Override public void onPeersAvailable(WifiP2pDeviceList peers) {
                    List<WifiP2pDevice> list = new ArrayList<WifiP2pDevice>();
                    if (peers != null) list.addAll(peers.getDeviceList());
                    listener.onPeers(list);
                }
            });
        } catch (SecurityException ignored) {
        }
    }

    private void requestInfo() {
        if (manager == null || channel == null) return;
        try {
            manager.requestConnectionInfo(channel, new ConnectionInfoListener() {
                @Override public void onConnectionInfoAvailable(WifiP2pInfo info) {
                    if (info != null && info.groupFormed && info.groupOwnerAddress != null) {
                        listener.onGroupReady(info.isGroupOwner, info.groupOwnerAddress.getHostAddress());
                    }
                }
            });
        } catch (SecurityException ignored) {
        }
    }

    public void discover() {
        if (manager == null || channel == null) return;
        try {
            listener.onStatus("بندور على الأجهزة...");
            manager.discoverPeers(channel, new ActionListener() {
                @Override public void onSuccess() { listener.onStatus("بندور على الأجهزة..."); }
                @Override public void onFailure(int reason) {
                    listener.onError("البحث فشل (" + reason + ")، قفل الواي فاي وشغّله تاني");
                }
            });
        } catch (SecurityException e) {
            listener.onError("محتاج إذن الأجهزة القريبة");
        }
    }

    /** groupOwnerIntent 15 makes this phone the group owner (it will host the server). */
    public void connect(final WifiP2pDevice device, final int intent) {
        if (manager == null || channel == null || device == null) return;
        try {
            manager.stopPeerDiscovery(channel, null);
        } catch (Exception ignored) {
        }
        attemptConnect(device, intent, 0);
    }

    /** BUSY (2) is the usual answer while discovery is still winding down: retry a couple of times. */
    private void attemptConnect(final WifiP2pDevice device, final int intent, final int attempt) {
        if (manager == null || channel == null) return;
        try {
            WifiP2pConfig cfg = new WifiP2pConfig();
            cfg.deviceAddress = device.deviceAddress;
            cfg.groupOwnerIntent = intent;
            manager.connect(channel, cfg, new ActionListener() {
                @Override public void onSuccess() { listener.onStatus("بنتصل بالجهاز..."); }
                @Override public void onFailure(int reason) {
                    if (attempt < 2 && (reason == 2 || reason == 0)) {
                        listener.onStatus("بنحاول تاني...");
                        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                            @Override public void run() { attemptConnect(device, intent, attempt + 1); }
                        }, 1500);
                    } else {
                        listener.onError("الاتصال المباشر فشل (" + reason + "). جرّب تخلي الجهازين على نفس شبكة الواي فاي.");
                    }
                }
            });
        } catch (SecurityException e) {
            listener.onError("محتاج إذن الأجهزة القريبة");
        }
    }

    /** Makes this phone the group owner up front, so the sender always knows where to connect. */
    public void becomeGroupOwner() {
        if (manager == null || channel == null) return;
        try {
            manager.createGroup(channel, new ActionListener() {
                @Override public void onSuccess() { listener.onStatus("الجهاز بقى جاهز كمجموعة واي فاي مباشر"); }
                @Override public void onFailure(int reason) { listener.onStatus("مش قادر أعمل مجموعة واي فاي مباشر (" + reason + ")"); }
            });
        } catch (SecurityException ignored) {
        }
    }

    public void stop() {
        try {
            if (registered && receiver != null) ctx.unregisterReceiver(receiver);
        } catch (Exception ignored) {
        }
        registered = false;
        try {
            if (manager != null && channel != null) {
                manager.stopPeerDiscovery(channel, null);
                manager.removeGroup(channel, null);
            }
        } catch (Exception ignored) {
        }
        manager = null;
        channel = null;
    }
}
