package com.rafiq.naql;

import android.content.Context;
import android.content.res.ColorStateList;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

/** The live transfer panel: percentage, speed, current file, pause and cancel. */
public final class ProgressPanel extends LinearLayout {

    private final TextView pct;
    private final TextView head;
    private final TextView sub;
    private final TextView file;
    private final TextView pause;
    private final ProgressBar bar;
    private final boolean receiver;

    public ProgressPanel(Context c, boolean receiver, final Runnable onCancel) {
        super(c);
        this.receiver = receiver;
        setOrientation(VERTICAL);
        setBackground(Ui.round(c, Ui.CARD, 22));
        Ui.pad(this, 18, 22, 18, 18);

        pct = Ui.text(c, "0%", 46, Ui.TEXT, true);
        pct.setGravity(Gravity.CENTER);
        addView(pct, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        head = Ui.text(c, "", 15, Ui.ACCENT, true);
        head.setGravity(Gravity.CENTER);
        addView(head, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        Ui.spacer(c, 14);
        addView(Ui.spacer(c, 14));

        bar = new ProgressBar(c, null, android.R.attr.progressBarStyleHorizontal);
        bar.setMax(1000);
        bar.setProgressTintList(ColorStateList.valueOf(Ui.ACCENT));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(0xFF22304C));
        addView(bar, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, Ui.dp(c, 10)));

        Ui.spacer(c, 10);
        addView(Ui.spacer(c, 12));

        sub = Ui.text(c, "", 14, Ui.MUTED, false);
        sub.setGravity(Gravity.CENTER);
        addView(sub, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        file = Ui.text(c, "", 13, Ui.MUTED, false);
        file.setGravity(Gravity.CENTER);
        file.setSingleLine(true);
        file.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        flp.setMargins(0, Ui.dp(c, 6), 0, 0);
        addView(file, flp);

        LinearLayout buttons = Ui.row(c);
        buttons.setGravity(Gravity.CENTER);
        addView(buttons, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        pause = Ui.ghostButton(c, "إيقاف مؤقت");
        pause.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                TransferService.togglePause();
                refresh();
            }
        });
        buttons.addView(pause, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Ui.margin(pause, 0, 0, 6, 0);

        TextView cancel = Ui.ghostButton(c, "إنهاء");
        cancel.setOnClickListener(new OnClickListener() {
            @Override public void onClick(View v) {
                onCancel.run();
            }
        });
        buttons.addView(cancel, Ui.lp(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        Ui.margin(cancel, 6, 0, 0, 0);

    }

    public void refresh() {
        long total = TransferService.totalBytes;
        long done = TransferService.doneBytes;
        if (!receiver && TransferService.activeSender != null) {
            total = TransferService.activeSender.bytesTotal();
            done = TransferService.activeSender.bytesDone();
        }
        int p = total > 0 ? (int) Math.min(100, done * 100 / total) : 0;
        pct.setText(p + "%");
        bar.setProgress(total > 0 ? (int) (done * 1000 / total) : 0);
        String phase;
        if (TransferService.state == TransferService.DONE) phase = receiver ? "تم الاستلام" : "تم الإرسال";
        else if (TransferService.paused) phase = "متوقف مؤقتًا";
        else phase = receiver ? "بستقبل من " + TransferService.peer : "ببعت إلى " + TransferService.peer;
        head.setText(phase);
        String line = Ui.bytes(done) + " من " + Ui.bytes(total) + "  •  " + Ui.speed(TransferService.speed);
        if (TransferService.planned > 0) {
            line = line + "  •  " + TransferService.itemsDone + "/" + TransferService.planned + " ملف";
        }
        sub.setText(line);
        file.setText(TransferService.current);
        pause.setText(TransferService.paused ? "استكمال" : "إيقاف مؤقت");
        if (TransferService.state == TransferService.DONE) {
            pause.setVisibility(View.GONE);
            file.setText(TransferService.summary);
            file.setSingleLine(false);
        } else if (TransferService.state == TransferService.ERROR) {
            head.setText("حصلت مشكلة");
            head.setTextColor(Ui.RED);
            file.setSingleLine(false);
            file.setText(TransferService.error
                    + "\n\nاتأكد إن التطبيق مفتوح على الموبايل التاني على شاشة «أنا المستقبل»،"
                    + " وإن الاتنين على نفس الواي فاي.\n"
                    + "ولو لسه: ارجع واكتب العنوان اللي على شاشة التاني في خانة العنوان واضغط اتصل.");
        }
    }
}
