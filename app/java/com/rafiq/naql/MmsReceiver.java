package com.rafiq.naql;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

/** Placeholder MMS receiver required for the default-SMS-app role. */
public class MmsReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context ctx, Intent intent) {
        // MMS decoding is out of scope; the app is only the default handler for a few minutes.
    }
}
