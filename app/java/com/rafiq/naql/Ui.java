package com.rafiq.naql;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Small programmatic-UI toolkit: colours, rounded surfaces, text and button factories. */
public final class Ui {

    public static final int BG = 0xFF0A1020;
    public static final int CARD = 0xFF131C31;
    public static final int CARD2 = 0xFF1B2740;
    public static final int ACCENT = 0xFF3DDC97;
    public static final int BLUE = 0xFF4F8CFF;
    public static final int TEXT = 0xFFEAF0FF;
    public static final int MUTED = 0xFF8A9AB8;
    public static final int RED = 0xFFFF6B6B;
    public static final int AMBER = 0xFFFFC15E;

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable round(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundStroke(Context c, int color, float radiusDp, int stroke, float strokeDp) {
        GradientDrawable d = round(c, color, radiusDp);
        d.setStroke(dp(c, strokeDp), stroke);
        return d;
    }

    public static GradientDrawable gradient(Context c, int c1, int c2, float radiusDp) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c1, c2});
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static TextView text(Context c, CharSequence s, float sp, int color, boolean bold) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        if (bold) t.setTypeface(t.getTypeface(), android.graphics.Typeface.BOLD);
        return t;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c) {
            @Override protected LayoutParams generateDefaultLayoutParams() {
                return new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
            }
        };
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setGravity(Gravity.CENTER_VERTICAL);
        return l;
    }

    public static View spacer(Context c, int hDp) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, hDp)));
        return v;
    }

    public static void pad(View v, int l, int t, int r, int b) {
        v.setPadding(dp(v.getContext(), l), dp(v.getContext(), t), dp(v.getContext(), r), dp(v.getContext(), b));
    }

    public static void margin(View v, int l, int t, int r, int b) {
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        if (lp == null) {
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            p.setMargins(dp(v.getContext(), l), dp(v.getContext(), t), dp(v.getContext(), r), dp(v.getContext(), b));
            v.setLayoutParams(p);
            return;
        }
        if (lp instanceof LinearLayout.LayoutParams) {
            LinearLayout.LayoutParams p = (LinearLayout.LayoutParams) lp;
            p.setMargins(dp(v.getContext(), l), dp(v.getContext(), t), dp(v.getContext(), r), dp(v.getContext(), b));
            v.setLayoutParams(p);
        }
    }

    public static LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    public static LinearLayout.LayoutParams lp(int w, int h, float weight) {
        return new LinearLayout.LayoutParams(w, h, weight);
    }

    public static TextView primaryButton(Context c, String label, int color) {
        TextView b = text(c, label, 17, color == ACCENT ? 0xFF062018 : 0xFFFFFFFF, true);
        b.setGravity(Gravity.CENTER);
        b.setBackground(round(c, color, 18));
        pad(b, 18, 16, 18, 16);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static TextView ghostButton(Context c, String label) {
        TextView b = text(c, label, 15, TEXT, false);
        b.setGravity(Gravity.CENTER);
        b.setBackground(roundStroke(c, CARD2, 16, 0xFF2A3A5C, 1));
        pad(b, 16, 13, 16, 13);
        b.setClickable(true);
        b.setFocusable(true);
        return b;
    }

    public static LinearLayout card(Context c) {
        LinearLayout l = col(c);
        l.setBackground(round(c, CARD, 20));
        pad(l, 16, 16, 16, 16);
        return l;
    }

    public static String bytes(long b) {
        if (b < 1024) return b + " بايت";
        double kb = b / 1024.0;
        if (kb < 1024) return String.format("%.0f ك.ب", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format("%.1f م.ب", mb);
        return String.format("%.2f ج.ب", mb / 1024.0);
    }

    public static String speed(double bytesPerSec) {
        if (bytesPerSec < 1024) return String.format("%.0f ب/ث", bytesPerSec);
        double kb = bytesPerSec / 1024.0;
        if (kb < 1024) return String.format("%.0f ك.ب/ث", kb);
        return String.format("%.1f م.ب/ث", kb / 1024.0);
    }

    private Ui() {}
}
