package com.custom.glassfp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.util.Log;

/**
 * Direct-Boot-safe receiver. Android rebinds the enabled AccessibilityService itself;
 * this receiver refreshes that service after boot, first unlock, or an app update.
 */
public class BootReceiver extends BroadcastReceiver {
    public static final String TAG = "GlassFP";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        final String action = intent.getAction();
        Log.i(TAG, "BootReceiver received: " + action + " unlocked=" + PrefsHelper.isUserUnlocked(context));
        try {
            PrefsHelper.mirrorCriticalToDeviceProtected(context);
            Intent refresh = new Intent(TouchDetectorOverlayService.ACTION_REFRESH_STATE);
            refresh.setPackage(context.getPackageName());
            context.sendBroadcast(refresh);
        } catch (Throwable err) {
            Log.w(TAG, "BootReceiver error: " + err.getMessage());
        }
    }
}
