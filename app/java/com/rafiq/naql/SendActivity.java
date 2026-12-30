package com.rafiq.naql;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.net.Uri;
import android.net.wifi.p2p.WifiP2pDevice;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.rafiq.naql.core.Item;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class SendActivity extends Activity {

    private static final int REQ_PERM = 11;
    private static final int REQ_TREE = 12;
    private static final int REQ_SCAN = 13;

    private LinearLayout root;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<Item> all = new ArrayList<Item>();
    private final List<Item> pickedTree = new ArrayList<Item>();
    private final Set<String> cats = new LinkedHashSet<String>(
            Arrays.asList("contact", "calllog", "sms", "image", "video", "audio"));
    private final Map<String, Integer> counts = new LinkedHashMap<String, Integer>();
    private final Map<String, Long> sizes = new LinkedHashMap<String, Long>();

    private P2p p2p;
    private Join join;
    private final Map<String, String> lanPeers = new LinkedHashMap<String, String>();
    private final Map<String, WifiP2pDevice> p2pPeers = new LinkedHashMap<String, WifiP2pDevice>();
    private LinearLayout peerList;
    private TextView statusLine;
    private ProgressPanel panel;
    private LinearLayout warnBox;
    private int phase; // 0 categories, 1 discovery, 2 progress
    private final Handler poll = new Handler(Looper.getMainLooper());

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (phase == 2 && panel != null) {
                panel.refresh();
                if (TransferService.state == TransferService.ERROR) {
                    panel.refresh();
                }
            }
            poll.postDelayed(this, 600);
        }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        root = Ui.col(this);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        Ui.pad(root, 18, 26, 18, 26);
        sv.addView(root);
        setContentView(sv);

        if (Perm.missing(this)) {
            showPermissions();
        } else {
            load();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        poll.removeCallbacks(tick);
        poll.post(tick);
        updateWarnings();
    }

    @Override
    protected void onPause() {
        poll.removeCallbacks(tick);
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        if (p2p != null && phase != 2) p2p.stop();
        super.onDestroy();
    }

    // ------------------------------------------------------------ permissions

    private void showPermissions() {
        root.removeAllViews();
        root.addView(header("أنا المرسل", "محتاجين أذونات", null));
        root.addView(Ui.spacer(this, 18));
        LinearLayout card = Ui.card(this);
        card.addView(Ui.text(this, "التطبيق محتاج إذن الأسماء والرسائل والصور عشان يقراها وينقلها. مفيش أي حاجة بتطلع من الجهاز.", 14, Ui.MUTED, false));
        Ui.spacer(this, 8);
        TextView b = Ui.primaryButton(this, "السماح", Ui.ACCENT);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { Perm.request(SendActivity.this, REQ_PERM); }
        });
        card.addView(Ui.spacer(this, 12));
        card.addView(b);
        card.addView(Ui.spacer(this, 10));
        TextView skip = Ui.ghostButton(this, "متابعة بالأذونات المتاحة");
        skip.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { load(); }
        });
        card.addView(skip);
        root.addView(card);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        super.onRequestPermissionsResult(code, perms, results);
        if (code == REQ_PERM) {
            load();
        }
    }

    // ------------------------------------------------------------ data

    private void load() {
        root.removeAllViews();
        root.addView(header("أنا المرسل", "بنجهز قائمة البيانات...", null));
        root.addView(Ui.spacer(this, 18));
        LinearLayout card = Ui.card(this);
        final TextView status = Ui.text(this, "ثانية واحدة...", 14, Ui.MUTED, false);
        card.addView(status);
        root.addView(card);

        new Thread(new Runnable() {
            @Override public void run() {
                final List<Item> items = DataCollector.collect(SendActivity.this, cats, new DataCollector.Step() {
                    @Override public void onStep(final String label) {
                        ui.post(new Runnable() {
                            @Override public void run() { status.setText(label); }
                        });
                    }
                });
                ui.post(new Runnable() {
                    @Override public void run() {
                        all.clear();
                        all.addAll(items);
                        buildCategories();
                    }
                });
            }
        }, "naql-collect").start();
    }

    private static final String[][] CAT_INFO = new String[][]{
            {"contact", "الأسماء", "كل جهات الاتصال وأرقامها"},
            {"calllog", "سجل المكالمات", "المكالمات الداخلية والخارجية"},
            {"sms", "الرسائل", "الرسائل النصية بكل تواريخها"},
            {"image", "الصور", "كل الصور على الجهاز"},
            {"video", "الفيديوهات", "كل الفيديوهات"},
            {"audio", "الصوتيات", "الملفات الصوتية والتسجيلات"}
    };

    private void buildCategories() {
        phase = 0;
        counts.clear();
        sizes.clear();
        for (Item it : all) {
            Integer c = counts.get(it.cat);
            counts.put(it.cat, c == null ? 1 : c + 1);
            Long s = sizes.get(it.cat);
            sizes.put(it.cat, (s == null ? 0 : s) + it.size);
        }

        root.removeAllViews();
        root.addView(header("أنا المرسل", "اختار اللي عايز تنقله", new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        root.addView(Ui.spacer(this, 16));

        for (final String[] info : CAT_INFO) {
            final String cat = info[0];
            int n = counts.containsKey(cat) ? counts.get(cat) : 0;
            long sz = sizes.containsKey(cat) ? sizes.get(cat) : 0;

            LinearLayout row = Ui.row(this);
            row.setBackground(Ui.round(this, Ui.CARD, 16));
            Ui.pad(row, 14, 14, 14, 14);

            final CheckBox cb = new CheckBox(this);
            cb.setChecked(cats.contains(cat));
            cb.setButtonTintList(new ColorStateList(
                    new int[][]{new int[]{android.R.attr.state_checked}, new int[]{}},
                    new int[]{Ui.ACCENT, 0xFF3A4A6B}));
            row.addView(cb, Ui.lp(Ui.dp(this, 40), Ui.dp(this, 40)));

            LinearLayout texts = Ui.col(this);
            texts.addView(Ui.text(this, info[1], 16, Ui.TEXT, true));
            String sub = n == 0 ? "مفيش حاجة" : n + " عنصر • " + Ui.bytes(sz);
            texts.addView(Ui.text(this, sub, 12, n == 0 ? Ui.RED : Ui.MUTED, false));
            row.addView(texts, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

            row.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) {
                    if (cats.contains(cat)) { cats.remove(cat); cb.setChecked(false); }
                    else { cats.add(cat); cb.setChecked(true); }
                    updateTotal();
                }
            });
            root.addView(row);
            root.addView(Ui.spacer(this, 10));
        }

        LinearLayout docRow = Ui.row(this);
        docRow.setBackground(Ui.roundStroke(this, Ui.CARD2, 16, 0xFF2A3A5C, 1));
        Ui.pad(docRow, 14, 14, 14, 14);
        LinearLayout docTexts = Ui.col(this);
        docTexts.addView(Ui.text(this, "مجلد ملفات (اختياري)", 16, Ui.TEXT, true));
        docTexts.addView(Ui.text(this, pickedTree.isEmpty() ? "اختار مجلد زي التنزيلات أو مستندات" : pickedTree.size() + " ملف اتضاف", 12, Ui.MUTED, false));
        docRow.addView(docTexts, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView add = Ui.ghostButton(this, "اختار");
        add.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { pickFolder(); }
        });
        docRow.addView(add);
        root.addView(docRow);

        root.addView(Ui.spacer(this, 18));
        totalLine = Ui.text(this, "", 14, Ui.ACCENT, true);
        totalLine.setGravity(Gravity.CENTER);
        root.addView(totalLine);

        root.addView(Ui.spacer(this, 12));
        TextView go = Ui.primaryButton(this, "ابدأ النقل", Ui.ACCENT);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { startDiscovery(); }
        });
        root.addView(go);
        updateTotal();
    }

    private TextView totalLine;

    private void updateTotal() {
        long total = 0;
        int n = 0;
        for (Item it : all) {
            if (cats.contains(it.cat)) { total += it.size; n++; }
        }
        for (Item it : pickedTree) { total += it.size; n++; }
        if (totalLine != null) {
            totalLine.setText(n + " عنصر • " + Ui.bytes(total));
        }
    }

    private void pickFolder() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, REQ_TREE);
        } catch (Exception ignored) {
        }
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_SCAN && res == RESULT_OK && data != null) {
            final QrUtil.Payload p = QrUtil.parsePayload(data.getStringExtra("payload"));
            if (p == null) {
                setStatus("الكود مش مفهوم — جرّب تمسحه تاني.");
                return;
            }
            if (p.ssid != null && !p.ssid.isEmpty()) {
                setStatus("بندخل على شبكة الموبايل التاني...");
                join = new Join();
                join.join(this, p.ssid, p.pass, new Join.Cb() {
                    @Override public void onJoined() {
                        setStatus("اتصلنا بالجهاز — بنبدأ النقل...");
                        beginSend(p.host, p.port);
                    }
                    @Override public void onFailed(String why) {
                        setStatus("مش قادر أدخل على شبكة الموبايل التاني: " + why + ". جرّب تمسح الكود تاني، أو استخدم الخطة البديلة.");
                    }
                });
            } else {
                setStatus("قريت الكود: " + p.host + " — بنتصل...");
                beginSend(p.host, p.port);
            }
            return;
        }
        if (req == REQ_TREE && res == RESULT_OK && data != null && data.getData() != null) {
            Uri tree = data.getData();
            try {
                getContentResolver().takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            } catch (Exception ignored) {
            }
            pickedTree.clear();
            DataCollector.collectTree(this, tree, pickedTree);
            buildCategories();
        }
    }

    // ------------------------------------------------------------ discovery

    private void startDiscovery() {
        phase = 1;
        root.removeAllViews();
        root.addView(header("أنا المرسل", "بنبحث عن الجهاز التاني", new View.OnClickListener() {
            @Override public void onClick(View v) { leaveDiscovery(); }
        }));
        root.addView(Ui.spacer(this, 16));

        warnBox = Ui.col(this);
        root.addView(warnBox);

        LinearLayout scanCard = Ui.card(this);
        scanCard.setBackground(Ui.gradient(this, 0xFF1B3A5C, 0xFF122A45, 20));
        scanCard.addView(Ui.text(this, "امسح الكود من الموبايل التاني", 18, Ui.TEXT, true));
        TextView scanSub = Ui.text(this, "على الموبايل التاني: اختار «أنا المستقبل» وهتلاقي كود على شاشته. امسحه وهنعمل الباقي لوحدنا.", 12, Ui.MUTED, false);
        scanSub.setLineSpacing(Ui.dp(this, 2), 1f);
        Ui.margin(scanSub, 0, 4, 0, 0);
        scanCard.addView(scanSub);
        TextView scanBig = Ui.primaryButton(this, "امسح الكود", Ui.BLUE);
        Ui.margin(scanBig, 0, 12, 0, 0);
        scanBig.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivityForResult(new Intent(SendActivity.this, ScanActivity.class), REQ_SCAN); }
                catch (Exception e) { setStatus("الكاميرا مش متاحة — استخدم الخطة البديلة تحت."); }
            }
        });
        scanCard.addView(scanBig);
        root.addView(scanCard);

        root.addView(Ui.spacer(this, 12));
        LinearLayout card = Ui.card(this);
        statusLine = Ui.text(this, "شغّل التطبيق على الجهاز التاني واختار «أنا المستقبل»", 14, Ui.MUTED, false);
        statusLine.setLineSpacing(Ui.dp(this, 3), 1f);
        card.addView(statusLine);
        root.addView(card);

        root.addView(Ui.spacer(this, 14));

        LinearLayout manualCard = Ui.card(this);
        manualCard.setBackground(Ui.roundStroke(this, Ui.CARD, 20, 0xFF2A3A5C, 1));
        manualCard.addView(Ui.text(this, "أو اكتب عنوان الجهاز التاني", 17, Ui.TEXT, true));
        TextView msub = Ui.text(this, "هتلاقي رقم كبير على شاشة الاستلام في الموبايل التاني — اكتبه هنا.", 12, Ui.MUTED, false);
        Ui.margin(msub, 0, 4, 0, 0);
        manualCard.addView(msub);

        TextView scanBtn = Ui.primaryButton(this, "امسح الكود من الموبايل التاني", Ui.BLUE);
        Ui.margin(scanBtn, 0, 12, 0, 0);
        scanBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivityForResult(new Intent(SendActivity.this, ScanActivity.class), REQ_SCAN); }
                catch (Exception e) { setStatus("الكاميرا مش متاحة — اكتب العنوان بالإيد."); }
            }
        });
        manualCard.addView(scanBtn);
        manualCard.setVisibility(View.GONE);

        LinearLayout manualRow = Ui.row(this);
        Ui.margin(manualRow, 0, 10, 0, 0);
        final android.widget.EditText ipBox = new android.widget.EditText(this);
        ipBox.setHint("192.168.1.5");
        ipBox.setInputType(android.text.InputType.TYPE_CLASS_TEXT);
        ipBox.setTextColor(Ui.TEXT);
        ipBox.setHintTextColor(Ui.MUTED);
        ipBox.setTextSize(17);
        ipBox.setBackground(Ui.roundStroke(this, 0xFF0E1729, 12, 0xFF2A3A5C, 1));
        Ui.pad(ipBox, 12, 10, 12, 10);
        manualRow.addView(ipBox, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView go = Ui.primaryButton(this, "اتصل", Ui.ACCENT);
        Ui.margin(go, 8, 0, 0, 0);
        go.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String ip = ipBox.getText().toString().trim();
                if (ip.isEmpty()) {
                    setStatus("اكتب عنوان الجهاز التاني الأول (الرقم اللي على شاشة الاستلام).");
                    return;
                }
                setStatus("بنتصل بـ " + ip + "...");
                beginSend(ip);
            }
        });
        manualRow.addView(go);
        manualCard.addView(manualRow);
        TextView manualToggle = Ui.text(this, "خطة بديلة (لو الكاميرا مش شغالة)", 13, Ui.MUTED, false);
        manualToggle.setGravity(Gravity.CENTER);
        Ui.margin(manualToggle, 0, 8, 0, 6);
        manualToggle.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                manualCard.setVisibility(manualCard.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE);
            }
        });
        root.addView(manualToggle);

        final TextView diag = Ui.text(this, "", 12, Ui.MUTED, false);
        diag.setLineSpacing(Ui.dp(this, 2), 1f);
        Ui.margin(diag, 0, 10, 0, 0);
        TextView testBtn = Ui.ghostButton(this, "اختبر الشبكة");
        Ui.margin(testBtn, 0, 10, 0, 0);
        testBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String ip = ipBox.getText().toString().trim();
                if (ip.isEmpty()) {
                    diag.setTextColor(Ui.AMBER);
                    diag.setText("اكتب عنوان الجهاز التاني الأول.");
                    return;
                }
                diag.setTextColor(Ui.MUTED);
                diag.setText("بختبر الاتصال بـ " + ip + "...");
                new Thread(new Runnable() {
                    @Override public void run() {
                        final String report = NetDiag.test(ip);
                        ui.post(new Runnable() {
                            @Override public void run() {
                                diag.setTextColor(report.contains("✓") ? Ui.ACCENT : Ui.AMBER);
                                diag.setText(report);
                            }
                        });
                    }
                }, "naql-diag").start();
            }
        });
        manualCard.addView(testBtn);
        manualCard.addView(diag);

        LinearLayout hsRow = Ui.row(this);
        Ui.margin(hsRow, 0, 10, 0, 0);
        TextView hs = Ui.ghostButton(this, "افتح نقطة اتصال");
        hs.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(Preflight.hotspotSettings()); }
                catch (Exception e) {
                    try { startActivity(Preflight.wifiSettings()); } catch (Exception ignored) {}
                }
            }
        });
        hsRow.addView(hs, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView wf = Ui.ghostButton(this, "إعدادات الواي فاي");
        Ui.margin(wf, 8, 0, 0, 0);
        wf.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(Preflight.wifiSettings()); } catch (Exception ignored) {}
            }
        });
        hsRow.addView(wf, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        manualCard.addView(hsRow);
        root.addView(manualCard);

        root.addView(Ui.spacer(this, 18));
        root.addView(Ui.text(this, "الأجهزة اللي ظهرت لوحدها", 15, Ui.TEXT, true));
        root.addView(Ui.spacer(this, 10));

        peerList = Ui.col(this);
        root.addView(peerList);

        root.addView(Ui.spacer(this, 14));
        TextView again = Ui.ghostButton(this, "إعادة البحث");
        again.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (p2p != null) p2p.discover();
                renderPeers();
            }
        });
        root.addView(again);

        root.addView(Ui.spacer(this, 12));
        TextView lanHint = Ui.text(this,
                "أضمن طريقة: خلّي الجهازين على نفس شبكة الواي فاي. لو مفيش شبكة، افتح «نقطة اتصال» من موبايل ووصّل التاني بيها، وبعدها اكتب العنوان اللي على شاشة الاستلام هنا.",
                12, Ui.MUTED, false);
        lanHint.setLineSpacing(Ui.dp(this, 3), 1f);
        root.addView(lanHint);

        updateWarnings();

        p2p = new P2p(this, new P2p.Listener() {
            @Override public void onPeers(List<WifiP2pDevice> peers) {
                p2pPeers.clear();
                for (WifiP2pDevice d : peers) p2pPeers.put(d.deviceAddress, d);
                renderPeers();
            }

            @Override public void onGroupReady(boolean isOwner, String ownerIp) {
                if (phase != 1) return;
                if (!isOwner) {
                    setStatus("اتصلنا بالجهاز، بنبدأ النقل...");
                    beginSend(ownerIp);
                } else {
                    setStatus("بنجهز الاتصال...");
                    final String[] holder = new String[1];
                    Lan.bootstrap(holder);
                    final long deadline = System.currentTimeMillis() + 20000;
                    final Runnable check = new Runnable() {
                        @Override public void run() {
                            if (holder[0] != null) {
                                beginSend(holder[0]);
                            } else if (System.currentTimeMillis() < deadline && phase == 1) {
                                ui.postDelayed(this, 500);
                            } else {
                                setStatus("الاتصال المباشر اتعطل. جرّب تخلي الجهازين على نفس الواي فاي.");
                            }
                        }
                    };
                    ui.postDelayed(check, 500);
                }
            }

            @Override public void onStatus(String status) { setStatus(status); }

            @Override public void onError(String message) { setStatus(message); }
        });

        boolean ok = p2p.start();
        if (ok) p2p.discover();

        Lan.listen(new Lan.PeerSeen() {
            @Override public void onPeer(final String ip, final String name, final int port) {
                ui.post(new Runnable() {
                    @Override public void run() {
                        if (phase != 1) return;
                        lanPeers.put(ip, name + "|" + port);
                        renderPeers();
                    }
                });
            }
        });
    }

    private void updateWarnings() {
        if (warnBox == null) return;
        warnBox.removeAllViews();
        if (!Preflight.wifiOn(this)) {
            warnBox.addView(warnCard("الواي فاي مقفول", "شغّل الواي فاي عشان الجهازين يتلاقوا.", "شغّل الواي فاي",
                    Preflight.wifiSettings()));
            warnBox.addView(Ui.spacer(this, 10));
        }
        if (!Preflight.locationOn(this)) {
            warnBox.addView(warnCard("خدمة الموقع مقفولة", "أندرويد محتاج خدمة الموقع شغالة عشان يقدر يلاقي الأجهزة القريبة.",
                    "افتح إعدادات الموقع", Preflight.locationSettings()));
            warnBox.addView(Ui.spacer(this, 10));
        }
    }

    private LinearLayout warnCard(String head, String body, String action, final Intent intent) {
        LinearLayout card = Ui.card(this);
        card.setBackground(Ui.roundStroke(this, 0xFF2A1F14, 16, 0xFF5C4425, 1));
        card.addView(Ui.text(this, head, 15, Ui.AMBER, true));
        TextView t = Ui.text(this, body, 12, Ui.MUTED, false);
        Ui.margin(t, 0, 4, 0, 0);
        card.addView(t);
        TextView b = Ui.ghostButton(this, action);
        Ui.margin(b, 0, 10, 0, 0);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                try { startActivity(intent); } catch (Exception ignored) {}
            }
        });
        card.addView(b);
        return card;
    }

    private void leaveDiscovery() {
        phase = 0;
        if (p2p != null) { p2p.stop(); p2p = null; }
        buildCategories();
    }

    private void setStatus(final String s) {
        ui.post(new Runnable() {
            @Override public void run() {
                if (statusLine != null) statusLine.setText(s);
            }
        });
    }

    private void renderPeers() {
        if (peerList == null) return;
        peerList.removeAllViews();
        boolean any = false;
        for (final WifiP2pDevice d : p2pPeers.values()) {
            if (d.status != WifiP2pDevice.AVAILABLE && d.status != WifiP2pDevice.INVITED) continue;
            any = true;
            peerList.addView(peerRow(d.deviceName == null || d.deviceName.isEmpty() ? "جهاز قريب" : d.deviceName,
                    "واي فاي مباشر", new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            setStatus("بنتصل بـ " + d.deviceName + "...");
                            p2p.connect(d, 0);
                        }
                    }));
            peerList.addView(Ui.spacer(this, 8));
        }
        for (final String ip : lanPeers.keySet()) {
            any = true;
            String raw = lanPeers.get(ip);
            final String name = raw.split("\\|")[0];
            final int port;
            try { port = Integer.parseInt(raw.split("\\|")[1]); } catch (Exception e) { continue; }
            peerList.addView(peerRow(name, "نفس الشبكة • " + ip, new View.OnClickListener() {
                @Override public void onClick(View v) {
                    setStatus("بنتصل بـ " + name + "...");
                    beginSend(ip);
                }
            }));
            peerList.addView(Ui.spacer(this, 8));
        }
        if (!any) {
            TextView none = Ui.text(this, "لسه مفيش أجهزة... بنكمل بحث", 13, Ui.MUTED, false);
            none.setGravity(Gravity.CENTER);
            peerList.addView(none);
        }
    }

    private LinearLayout peerRow(String name, String sub, View.OnClickListener click) {
        LinearLayout l = Ui.row(this);
        l.setBackground(Ui.roundStroke(this, Ui.CARD, 16, 0xFF243354, 1));
        Ui.pad(l, 16, 16, 16, 16);
        LinearLayout texts = Ui.col(this);
        texts.addView(Ui.text(this, name, 16, Ui.TEXT, true));
        texts.addView(Ui.text(this, sub, 12, Ui.MUTED, false));
        l.addView(texts, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView arrow = Ui.text(this, "‹", 22, Ui.ACCENT, true);
        l.addView(arrow);
        l.setClickable(true);
        l.setOnClickListener(click);
        return l;
    }

    // ------------------------------------------------------------ transfer

    private void beginSend(String host) {
        beginSend(host, TransferService.PORT);
    }

    private void beginSend(String host, int port) {
        if (phase == 2) return;
        if (p2p != null) { p2p.stop(); p2p = null; }
        ArrayList<Item> items = new ArrayList<Item>();
        for (Item it : all) if (cats.contains(it.cat)) items.add(it);
        items.addAll(pickedTree);
        java.util.Collections.sort(items, new java.util.Comparator<Item>() {
            @Override public int compare(Item a, Item b) {
                return Long.compare(b.size, a.size);
            }
        });
        TransferService.pendingItems = items;
        TransferService.sendHost = host;
        TransferService.sendPort = port;
        TransferService.resetState();
        TransferService.startSend(this);
        showProgress();
    }

    private void showProgress() {
        phase = 2;
        root.removeAllViews();
        root.addView(header("أنا المرسل", "بيتم الإرسال", null));
        root.addView(Ui.spacer(this, 18));
        panel = new ProgressPanel(this, false, new Runnable() {
            @Override public void run() {
                TransferService.stopSession(SendActivity.this);
                TransferService.resetState();
                finish();
            }
        });
        root.addView(panel);
        root.addView(Ui.spacer(this, 14));
        TextView hint = Ui.text(this,
                "سيب الشاشة دي مفتوحة. لو الاتصال قطع، جرّب تاني — النقل بيكمل من مكانه ومش بيكرر الملفات اللي وصلت.",
                13, Ui.MUTED, false);
        hint.setLineSpacing(Ui.dp(this, 3), 1f);
        root.addView(hint);
    }

    // ------------------------------------------------------------ chrome

    private LinearLayout header(String title, String sub, View.OnClickListener back) {
        LinearLayout top = Ui.col(this);
        LinearLayout row = Ui.row(this);
        if (back != null) {
            TextView b = Ui.text(this, "‹", 28, Ui.TEXT, true);
            b.setGravity(Gravity.CENTER);
            b.setBackground(Ui.round(this, Ui.CARD, 14));
            b.setOnClickListener(back);
            row.addView(b, Ui.lp(Ui.dp(this, 44), Ui.dp(this, 44)));
            Ui.margin(b, 0, 0, 12, 0);
        }
        row.addView(Ui.text(this, title, 22, Ui.TEXT, true));
        top.addView(row);
        if (sub != null) {
            TextView s = Ui.text(this, sub, 13, Ui.MUTED, false);
            Ui.margin(s, 0, 6, 0, 0);
            top.addView(s);
        }
        return top;
    }
}
