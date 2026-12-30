package com.rafiq.naql;

import android.app.Activity;
import android.app.role.RoleManager;
import android.content.Intent;
import android.os.Build;
import android.provider.Telephony;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

public class ReceiveActivity extends Activity {

    private static final int REQ_PERM = 21;

    private LinearLayout root;
    private ProgressPanel panel;
    private boolean panelShown;
    private final Handler poll = new Handler(Looper.getMainLooper());
    private P2p p2p;
    private int discoverTicks;
    private boolean doneHandled;
    private LinearLayout warnBox;
    private String lastQrIp = "";

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            int st = TransferService.state;
            if (st == TransferService.WAITING && p2p != null && discoverTicks++ % 30 == 0) {
                try { p2p.discover(); } catch (Exception ignored) {}
            }
            if (st >= TransferService.TRANSFERRING && !panelShown) showProgress();
            if (panel != null) panel.refresh();
            if (st == TransferService.DONE && !doneHandled) {
                doneHandled = true;
                afterDone();
            }
            if (st == TransferService.ERROR && panelShown) {
                // the panel already shows the numbers; surface the reason below it
            }
            poll.postDelayed(this, 600);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        buildWaiting();
        if (Perm.missing(this)) Perm.request(this, REQ_PERM);
        TransferService.resetState();
        TransferService.startReceive(this);

        p2p = new P2p(this, new P2p.Listener() {
            @Override public void onPeers(List<android.net.wifi.p2p.WifiP2pDevice> peers) { }
            @Override public void onGroupReady(final boolean isOwner, final String ownerIp) {
                // If the sending phone ended up as the Wi-Fi Direct group owner, it needs our address
                // before it can connect. Tell it on its bootstrap port.
                if (!isOwner) {
                    new Thread(new Runnable() {
                        @Override public void run() {
                            Lan.announce(ownerIp, TransferService.localIp());
                        }
                    }, "naql-announce").start();
                }
            }
            @Override public void onStatus(String status) { }
            @Override public void onError(String message) { }
        });
        if (p2p.start()) p2p.discover();
    }

    @Override
    protected void onResume() {
        super.onResume();
        poll.removeCallbacks(tick);
        poll.post(tick);
        updateWarnings();
        if (Importer.isDefaultSms(this)) {
            int n = Importer.importPendingSms(this);
            if (n > 0) {
                android.widget.Toast.makeText(this, n + " رسالة اتضافت في الرسائل", android.widget.Toast.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        if (p2p != null) { p2p.stop(); p2p = null; }
        super.onDestroy();
    }

    @Override
    protected void onPause() {
        poll.removeCallbacks(tick);
        super.onPause();
    }

    private void buildWaiting() {
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        root = Ui.col(this);
        Ui.pad(root, 18, 26, 18, 24);
        sv.addView(root);
        setContentView(sv);

        LinearLayout top = Ui.row(this);
        TextView back = Ui.text(this, "‹", 28, Ui.TEXT, true);
        back.setGravity(Gravity.CENTER);
        back.setBackground(Ui.round(this, Ui.CARD, 14));
        back.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        });
        top.addView(back, Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)));
        Ui.margin(back, 0, 0, 12, 0);
        top.addView(Ui.text(this, "استقبال بيانات", 22, Ui.TEXT, true));
        root.addView(top);

        root.addView(Ui.spacer(this, 20));

        LinearLayout card = Ui.card(this);
        card.setGravity(Gravity.CENTER);
        Ui.pad(card, 18, 34, 18, 34);
        TextView dot = Ui.text(this, "◉", 64, Ui.BLUE, true);
        dot.setGravity(Gravity.CENTER);
        card.addView(dot);
        Ui.spacer(this, 6);
        card.addView(Ui.spacer(this, 12));
        TextView head = Ui.text(this, "جاهز للاستقبال", 24, Ui.TEXT, true);
        head.setGravity(Gravity.CENTER);
        card.addView(head);
        TextView sub = Ui.text(this, "سيب الشاشة دي مفتوحة، وافتح التطبيق على الموبايل التاني\nواختار «أنا المرسل» وهيظهر له اسم الجهاز ده", 13, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        sub.setLineSpacing(Ui.dp(this, 3), 1f);
        Ui.margin(sub, 0, 10, 0, 0);
        card.addView(sub);
        root.addView(card);

        root.addView(Ui.spacer(this, 14));

        warnBox = Ui.col(this);
        root.addView(warnBox);

        LinearLayout net = Ui.card(this);
        net.addView(Ui.text(this, "اسم الجهاز", 13, Ui.MUTED, false));
        net.addView(Ui.text(this, android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL, 15, Ui.TEXT, true));
        net.addView(Ui.spacer(this, 14));
        net.addView(Ui.text(this, "العنوان اللي تكتبه في الموبايل التاني", 13, Ui.MUTED, false));
        final TextView ip = Ui.text(this, "—", 30, Ui.ACCENT, true);
        net.addView(ip);
        final TextView portLine = Ui.text(this, "المنفذ " + TransferService.PORT, 13, Ui.MUTED, false);
        net.addView(portLine);
        final android.widget.ImageView qr = new android.widget.ImageView(this);
        qr.setBackgroundColor(0xFFFFFFFF);
        Ui.pad(qr, 10, 10, 10, 10);
        LinearLayout.LayoutParams qlp = new LinearLayout.LayoutParams(Ui.dp(this, 230), Ui.dp(this, 230));
        qlp.gravity = Gravity.CENTER_HORIZONTAL;
        qlp.topMargin = Ui.dp(this, 14);
        net.addView(qr, qlp);
        TextView qrHint = Ui.text(this, "صوّر الكود ده من الموبايل التاني وهو هيتصل لوحده", 12, Ui.MUTED, false);
        qrHint.setGravity(Gravity.CENTER);
        Ui.margin(qrHint, 0, 8, 0, 0);
        net.addView(qrHint);

        final TextView srv = Ui.text(this, "", 13, Ui.MUTED, false);
        Ui.margin(srv, 0, 10, 0, 0);
        net.addView(srv);

        LinearLayout btns = Ui.row(this);
        Ui.margin(btns, 0, 14, 0, 0);
        TextView hs = Ui.ghostButton(this, "افتح نقطة اتصال");
        hs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(Preflight.hotspotSettings()); }
                catch (Exception e) {
                    try { startActivity(Preflight.wifiSettings()); } catch (Exception ignored) {}
                }
            }
        });
        btns.addView(hs, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView wf = Ui.ghostButton(this, "إعدادات الواي فاي");
        Ui.margin(wf, 8, 0, 0, 0);
        wf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(Preflight.wifiSettings()); } catch (Exception ignored) {}
            }
        });
        btns.addView(wf, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        net.addView(btns);

        TextView tip = Ui.text(this,
                "لو الراوتر بيمنع الأجهزة تشوف بعض: اضغط «افتح نقطة اتصال»، شغّلها، ووصّل الموبايل التاني بالشبكة دي — وبعدها العنوان اللي فوق هيتغير، اكتبه في الموبايل التاني.",
                12, Ui.MUTED, false);
        tip.setLineSpacing(Ui.dp(this, 3), 1f);
        Ui.margin(tip, 0, 12, 0, 0);
        net.addView(tip);
        root.addView(net);

        poll.postDelayed(new Runnable() {
            @Override public void run() {
                String addr = TransferService.localIp();
                ip.setText(addr == null || addr.isEmpty() ? "مش متصل" : addr);
                if (!addr.isEmpty() && !addr.equals(lastQrIp)) {
                    lastQrIp = addr;
                    qr.setImageBitmap(QrUtil.bitmap(addr + ":" + TransferService.PORT, 600));
                }
                if (TransferService.state == TransferService.ERROR && !TransferService.error.isEmpty()) {
                    srv.setTextColor(Ui.RED);
                    srv.setText("● الخادم مش شغال: " + TransferService.error);
                } else if (TransferService.serverBound) {
                    srv.setTextColor(Ui.ACCENT);
                    srv.setText("● الخادم شغال ومستني الاتصال");
                } else {
                    srv.setTextColor(Ui.AMBER);
                    srv.setText("● بنجهز الخادم...");
                }
                if (TransferService.state == TransferService.WAITING || TransferService.state == TransferService.IDLE) {
                    poll.postDelayed(this, 1500);
                }
            }
        }, 400);

        root.addView(Ui.spacer(this, 16));
        TextView stop = Ui.ghostButton(this, "إنهاء الاستقبال");
        stop.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                TransferService.stopSession(ReceiveActivity.this);
                TransferService.resetState();
                finish();
            }
        });
        root.addView(stop);
    }

    private void updateWarnings() {
        if (warnBox == null) return;
        warnBox.removeAllViews();
        if (!Preflight.wifiOn(this)) {
            LinearLayout card = Ui.card(this);
            card.setBackground(Ui.roundStroke(this, 0xFF2A1F14, 16, 0xFF5C4425, 1));
            card.addView(Ui.text(this, "الواي فاي مقفول", 15, Ui.AMBER, true));
            card.addView(Ui.text(this, "شغّله عشان الجهاز التاني يلاقي الموبايل ده.", 12, Ui.MUTED, false));
            TextView b = Ui.ghostButton(this, "شغّل الواي فاي");
            Ui.margin(b, 0, 10, 0, 0);
            b.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    try { startActivity(Preflight.wifiSettings()); } catch (Exception ignored) {}
                }
            });
            card.addView(b);
            warnBox.addView(card);
            warnBox.addView(Ui.spacer(this, 10));
        }
    }

    private void afterDone() {
        if (Importer.savedSmsFiles <= 0) return;
        LinearLayout card = Ui.card(this);
        Ui.margin(card, 0, 14, 0, 0);
        card.addView(Ui.text(this, "الرسائل محفوظة في ملف", 16, Ui.AMBER, true));
        TextView t = Ui.text(this,
                "أندرويد مش بيسمح لأي تطبيق يكتب في الرسائل غير تطبيق الرسائل الافتراضي. عشان الرسائل تتضاف جوه تطبيق الرسائل عندك، خلي التطبيق ده هو الافتراضي لدقيقة وبعدها رجّعه زي ما كان.",
                13, Ui.MUTED, false);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        Ui.margin(t, 0, 6, 0, 0);
        card.addView(t);
        TextView b = Ui.primaryButton(this, "خلي التطبيق تطبيق الرسائل", Ui.BLUE);
        Ui.margin(b, 0, 12, 0, 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try {
                    if (Build.VERSION.SDK_INT >= 29) {
                        RoleManager rm = (RoleManager) getSystemService(ROLE_SERVICE);
                        if (rm != null && rm.isRoleAvailable(RoleManager.ROLE_SMS) && !rm.isRoleHeld(RoleManager.ROLE_SMS)) {
                            startActivityForResult(rm.createRequestRoleIntent(RoleManager.ROLE_SMS), 41);
                            return;
                        }
                    }
                    startActivity(new Intent(Telephony.Sms.Intents.ACTION_CHANGE_DEFAULT)
                            .putExtra(Telephony.Sms.Intents.EXTRA_PACKAGE_NAME, getPackageName()));
                } catch (Exception ignored) {
                }
            }
        });
        card.addView(b);
        root.addView(card);
    }

    private void showProgress() {
        panelShown = true;
        root.removeAllViews();

        LinearLayout top = Ui.row(this);
        top.addView(Ui.text(this, "بيتم الاستقبال", 22, Ui.TEXT, true));
        root.addView(top);
        root.addView(Ui.spacer(this, 18));

        panel = new ProgressPanel(this, true, new Runnable() {
            @Override public void run() {
                TransferService.stopSession(ReceiveActivity.this);
                TransferService.resetState();
                finish();
            }
        });
        root.addView(panel);
        root.addView(Ui.spacer(this, 14));

        TextView hint = Ui.text(this,
                "لو الاتصال قطع، شغّل النقل تاني من نفس الجهازين — بيكمل من المكان اللي وقف عنده ومش بيكرر حاجة.",
                13, Ui.MUTED, false);
        hint.setLineSpacing(Ui.dp(this, 3), 1f);
        root.addView(hint);
    }
}
