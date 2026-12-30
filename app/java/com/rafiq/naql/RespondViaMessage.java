package com.rafiq.naql;

import android.app.Service;
import android.content.Intent;
import android.os.IBinder;

/** Required stub for the default-SMS-app role ("reply with message" from the dialer). */
public class RespondViaMessage extends Service {
    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}
