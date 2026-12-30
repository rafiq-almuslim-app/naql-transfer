package com.rafiq.naql;

import android.app.Activity;
import android.content.ContentValues;
import android.net.Uri;
import android.os.Bundle;
import android.telephony.SmsManager;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

/** Only exists so Android lets this app become the default SMS app long enough to import messages. */
public class SmsCompose extends Activity {

    private String number = "";
    private EditText body;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Uri data = getIntent() == null ? null : getIntent().getData();
        if (data != null) {
            String s = data.getSchemeSpecificPart();
            if (s != null) number = s.replace("smsto:", "").split(";")[0];
        }

        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(Ui.BG);
        LinearLayout root = Ui.col(this);
        Ui.pad(root, 18, 26, 18, 26);
        sv.addView(root);
        setContentView(sv);

        root.addView(Ui.text(this, "رسالة جديدة", 22, Ui.TEXT, true));
        root.addView(Ui.spacer(this, 14));

        final EditText to = new EditText(this);
        to.setText(number);
        to.setHint("الرقم");
        to.setInputType(InputType.TYPE_CLASS_PHONE);
        to.setTextColor(Ui.TEXT);
        to.setHintTextColor(Ui.MUTED);
        root.addView(to);

        body = new EditText(this);
        body.setHint("نص الرسالة");
        body.setMinLines(4);
        body.setGravity(Gravity.TOP | Gravity.START);
        body.setTextColor(Ui.TEXT);
        body.setHintTextColor(Ui.MUTED);
        root.addView(body);

        root.addView(Ui.spacer(this, 14));
        TextView send = Ui.primaryButton(this, "إرسال", Ui.ACCENT);
        send.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                String dest = to.getText().toString().trim();
                String text = body.getText().toString();
                if (dest.isEmpty() || text.isEmpty()) return;
                try {
                    SmsManager.getDefault().sendTextMessage(dest, null, text, null, null);
                    ContentValues cv = new ContentValues();
                    cv.put("address", dest);
                    cv.put("body", text);
                    cv.put("date", System.currentTimeMillis());
                    cv.put("type", 2);
                    cv.put("read", 1);
                    getContentResolver().insert(Uri.parse("content://sms/sent"), cv);
                    Toast.makeText(SmsCompose.this, "اترسلت", Toast.LENGTH_SHORT).show();
                    finish();
                } catch (Exception e) {
                    Toast.makeText(SmsCompose.this, "الرسالة مترسلتش: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        });
        root.addView(send);
    }
}
