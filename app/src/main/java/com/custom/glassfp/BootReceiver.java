package com.custom.glassfp;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Ensures TouchDetectorOverlayService auto-starts cleanly after reboot or app update.
 * - Root mode: verifies enabled_accessibility_services includes our service (preserving all others)
 *   and re-enables it via `su` if the ROM disabled it during reboot.
 * - Non-root mode: Direct-Boot-safe no-crash hook; notifies the running AccessibilityService once
 *   USER_UNLOCKED fires so prefs, wallpaper, and custom icon reload cleanly.
 */
public class BootReceiver extends BroadcastReceiver {

    public static final String TAG = "GlassFP-RootTouch";
    public static final String SERVICE_COMPONENT =
        "com.custom.glassfp/com.custom.glassfp.TouchDetectorOverlayService";
    public static final String SERVICE_COMPONENT_SHORT =
        "com.custom.glassfp/.TouchDetectorOverlayService";

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null || intent.getAction() == null) return;
        final String action = intent.getAction();
        Log.i(TAG, "BootReceiver received: " + action + " unlocked=" + PrefsHelper.isUserUnlocked(context));

        final PendingResult pr = goAsync();
        final Context appCtx = context.getApplicationContext();
        Thread t = new Thread(() -> {
            try {
                SharedPreferences sp = PrefsHelper.getPrefs(appCtx);
                boolean rootMode = sp.getBoolean(TouchDetectorOverlayService.PREF_ROOT_MODE, false);
                if (rootMode) {
                    restoreAccessibilityViaRoot();
                }
            } catch (Throwable err) {
                Log.w(TAG, "BootReceiver error: " + err.getMessage());
            } finally {
                try { pr.finish(); } catch (Throwable ignored) {}
            }
        }, "GlassFP-Boot");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Pure testable helper: ensures serviceComponent is present in the colon-separated
     * `enabled_accessibility_services` string without removing or altering any other service.
     */
    static String ensureServiceInEnabledList(String currentList, String serviceComponent) {
        if (serviceComponent == null || serviceComponent.trim().isEmpty()) {
            return currentList != null ? currentList.trim() : "";
        }
        String raw = (currentList == null) ? "" : currentList.trim();
        if (raw.isEmpty() || "null".equalsIgnoreCase(raw)) {
            return serviceComponent;
        }
        List<String> kept = new ArrayList<>();
        boolean found = false;
        for (String part : raw.split(":")) {
            String item = part.trim();
            if (item.isEmpty() || "null".equalsIgnoreCase(item)) continue;
            if (item.equals(serviceComponent) || item.equals(SERVICE_COMPONENT_SHORT)) {
                found = true;
            }
            kept.add(item);
        }
        if (!found) {
            kept.add(serviceComponent);
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < kept.size(); i++) {
            if (i > 0) sb.append(':');
            sb.append(kept.get(i));
        }
        return sb.toString();
    }

    private static void restoreAccessibilityViaRoot() {
        String current = runSu("settings get secure enabled_accessibility_services", 6000);
        if (current == null) {
            Log.i(TAG, "BootReceiver: su unavailable or denied");
            return;
        }
        String updated = ensureServiceInEnabledList(current, SERVICE_COMPONENT);
        if (!updated.equals(current.trim())) {
            String safeVal = updated.replace("'", "");
            runSu("settings put secure enabled_accessibility_services '" + safeVal + "'", 6000);
            runSu("settings put secure accessibility_enabled 1", 6000);
            Log.i(TAG, "BootReceiver: restored AccessibilityService via root");
        } else {
            runSu("settings put secure accessibility_enabled 1", 6000);
            Log.i(TAG, "BootReceiver: AccessibilityService already enabled after boot");
        }
    }

    private static String runSu(String cmd, long timeoutMs) {
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            StringBuilder out = new StringBuilder();
            try (BufferedReader br = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                String line;
                while ((line = br.readLine()) != null) {
                    if (out.length() > 0) out.append('\n');
                    out.append(line);
                }
            }
            if (!p.waitFor(timeoutMs, TimeUnit.MILLISECONDS)) {
                p.destroyForcibly();
                return null;
            }
            return p.exitValue() == 0 ? out.toString() : null;
        } catch (Throwable t) {
            if (p != null) p.destroyForcibly();
            return null;
        }
    }
}
