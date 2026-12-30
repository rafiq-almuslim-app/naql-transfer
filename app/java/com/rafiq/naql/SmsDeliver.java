package com.rafiq.naql;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.telephony.SmsMessage;

/** Stores incoming texts while this app is the default SMS app, so nothing is lost. */
public class SmsDeliver extends BroadcastReceiver {

    @Override
    public void onReceive(Context ctx, Intent intent) {
        try {
            SmsMessage[] msgs = android.provider.Telephony.Sms.Intents.getMessagesFromIntent(intent);
            if (msgs == null || msgs.length == 0) return;
            StringBuilder body = new StringBuilder();
            String address = "";
            long date = System.currentTimeMillis();
            for (SmsMessage m : msgs) {
                if (m == null) continue;
                if (m.getOriginatingAddress() != null) address = m.getOriginatingAddress();
                body.append(m.getMessageBody() == null ? "" : m.getMessageBody());
                date = m.getTimestampMillis();
            }
            ContentValues cv = new ContentValues();
            cv.put("address", address);
            cv.put("body", body.toString());
            cv.put("date", date);
            cv.put("type", 1);
            cv.put("read", 0);
            cv.put("seen", 0);
            ctx.getContentResolver().insert(Uri.parse("content://sms/inbox"), cv);

            NotificationManager nm = (NotificationManager) ctx.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                String ch = "naql_sms";
                if (Build.VERSION.SDK_INT >= 26) {
                    nm.createNotificationChannel(new NotificationChannel(ch, "رسائل", NotificationManager.IMPORTANCE_HIGH));
                }
                Notification.Builder b = Build.VERSION.SDK_INT >= 26
                        ? new Notification.Builder(ctx, ch) : new Notification.Builder(ctx);
                b.setSmallIcon(android.R.drawable.ic_dialog_email)
                        .setContentTitle(address)
                        .setContentText(body.toString())
                        .setAutoCancel(true);
                nm.notify((int) (System.currentTimeMillis() % 100000), b.build());
            }
        } catch (Exception ignored) {
        }
    }
}
