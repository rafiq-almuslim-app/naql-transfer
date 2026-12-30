package com.rafiq.naql;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class MainActivity extends Activity {

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        LinearLayout root = Ui.col(this);
        Ui.pad(root, 18, 30, 18, 26);
        sv.addView(root);
        setContentView(sv);

        TextView title = Ui.text(this, "نقل البيانات", 32, Ui.TEXT, true);
        root.addView(title);
        TextView sub = Ui.text(this,
                "انقل الأسماء والرسائل وسجل المكالمات والصور والفيديوهات بين أي موبايلين.\nواي فاي مباشر بين الجهازين، من غير إنترنت ومن غير سيرفر.",
                14, Ui.MUTED, false);
        Ui.margin(sub, 0, 8, 0, 0);
        sub.setLineSpacing(Ui.dp(this, 3), 1f);
        root.addView(sub);

        root.addView(Ui.spacer(this, 22));

        root.addView(tile("أنا المرسل", "اختار اللي عايز تنقله وابعته للجهاز التاني", Ui.ACCENT, "↑", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SendActivity.class));
            }
        }));

        root.addView(Ui.spacer(this, 14));

        root.addView(tile("أنا المستقبل", "استلم كل حاجة على الموبايل ده", Ui.BLUE, "↓", new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ReceiveActivity.class));
            }
        }));

        root.addView(Ui.spacer(this, 22));

        LinearLayout info = Ui.card(this);
        info.addView(Ui.text(this, "إزاي بيشتغل", 16, Ui.TEXT, true));
        info.addView(Ui.spacer(this, 8));
        String[] lines = new String[]{
                "١. افتح التطبيق على الجهازين: واحد يختار «أنا المرسل» والتاني «أنا المستقبل».",
                "٢. المرسل يدوس على اسم الجهاز اللي ظهر له.",
                "٣. النقل يبدأ على واي فاي مباشر — أسرع بكتير من البلوتوث.",
                "٤. لو مش لاقي الجهاز: خلّي الجهازين على نفس شبكة الواي فاي، وهيبانوا لوحدهم."
        };
        for (String l : lines) {
            TextView t = Ui.text(this, l, 13, Ui.MUTED, false);
            t.setLineSpacing(Ui.dp(this, 3), 1f);
            Ui.margin(t, 0, 6, 0, 0);
            info.addView(t);
        }
        root.addView(info);

        root.addView(Ui.spacer(this, 16));

        LinearLayout dev = Ui.card(this);
        dev.addView(Ui.text(this, "الجهاز ده", 14, Ui.TEXT, true));
        TextView d1 = Ui.text(this, android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL
                + " • أندرويد " + android.os.Build.VERSION.RELEASE, 13, Ui.MUTED, false);
        Ui.margin(d1, 0, 6, 0, 0);
        dev.addView(d1);
        root.addView(dev);

        String ver = "";
        try {
            ver = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception ignored) {
        }
        TextView version = Ui.text(this, "الإصدار " + ver, 12, Ui.MUTED, false);
        version.setGravity(Gravity.CENTER);
        Ui.margin(version, 0, 16, 0, 0);
        root.addView(version);
    }

    private LinearLayout tile(String head, String sub, int accent, String glyph, View.OnClickListener click) {
        LinearLayout l = Ui.col(this);
        l.setBackground(Ui.roundStroke(this, Ui.CARD, 24, 0xFF243354, 1));
        Ui.pad(l, 20, 22, 20, 22);
        l.setClickable(true);
        l.setOnClickListener(click);

        LinearLayout top = Ui.row(this);
        TextView icon = Ui.text(this, glyph, 34, accent, true);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(Ui.round(this, 0xFF0E1729, 18));
        top.addView(icon, Ui.lp(Ui.dp(this, 58), Ui.dp(this, 58)));
        Ui.margin(icon, 0, 0, 14, 0);

        LinearLayout texts = Ui.col(this);
        texts.addView(Ui.text(this, head, 22, Ui.TEXT, true));
        TextView s = Ui.text(this, sub, 13, Ui.MUTED, false);
        Ui.margin(s, 0, 4, 0, 0);
        texts.addView(s);
        top.addView(texts, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        l.addView(top);
        return l;
    }
}
