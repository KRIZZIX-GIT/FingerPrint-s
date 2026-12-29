package com.custom.glassfp;

import java.util.Locale;

/**
 * Pure matcher (unit-testable) for under-display fingerprint (FOD / UDFPS) windows, views,
 * scanner-zone overlays, and keyguard indication hints across HyperOS/MIUI and other ROMs.
 */
public final class FodWindowMatcher {
    private FodWindowMatcher() {}

    public enum Kind {
        /** Not a fingerprint window/view. */
        NONE,
        /** Idle FOD icon window (may be present the whole time the lockscreen is shown). */
        ICON,
        /** FOD touch / HBM / animation window, shown while a finger is on the sensor. */
        ANIM
    }

    private static String n(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    /** Packages that host keyguard and FOD/UDFPS windows across OEM ROMs. */
    public static boolean isFodHostPackage(String pkg) {
        String p = n(pkg);
        if (p.isEmpty()) return true; // TYPE_WINDOWS_CHANGED / root==null often has no package
        return p.contains("systemui") || p.contains("miui.aod") || p.contains("keyguard")
            || p.contains("miui.home") || p.equals("android")
            || p.contains("oplus") || p.contains("coloros")
            || p.contains("samsung") || p.contains("nothing") || p.contains("biometric");
    }

    private static boolean hasFodToken(String s) {
        return s.contains("gxzw") || hasFodWord(s) || s.contains("fingerprint")
            || s.contains("udfps") || s.contains("biometric")
            || s.contains("finger_light") || s.contains("auth_icon")
            || s.contains("отпечат") || s.contains("сканер");
    }

    /** "fod" only as a token: fod, miui_fod, FodView, fod_anim; not "fodder". */
    private static boolean hasFodWord(String s) {
        int i = s.indexOf("fod");
        while (i >= 0) {
            boolean leftOk = i == 0 || !Character.isLetter(s.charAt(i - 1)) || endsWithMiui(s, i);
            int e = i + 3;
            boolean rightOk = e >= s.length() || !Character.isLetter(s.charAt(e))
                || s.startsWith("view", e) || s.startsWith("icon", e) || s.startsWith("anim", e)
                || s.startsWith("circle", e) || s.startsWith("light", e) || s.startsWith("tip", e);
            if (leftOk && rightOk) return true;
            i = s.indexOf("fod", i + 1);
        }
        return false;
    }

    private static boolean endsWithMiui(String s, int i) {
        return i >= 4 && s.startsWith("miui", i - 4);
    }

    private static boolean hasAnimToken(String s) {
        return s.contains("anim") || s.contains("hbm") || s.contains("touch")
            || s.contains("light") || s.contains("highlight") || s.contains("recogniz")
            || s.contains("unlock") || s.contains("effect") || s.contains("halo")
            || s.contains("circle") || s.contains("glow");
    }

    /**
     * Classifies one window title / view id / class name / content description.
     */
    public static Kind classify(String title, String viewId, String className, String desc) {
        String id = n(viewId);
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        String all = n(title) + " " + id + " " + n(className) + " " + n(desc);
        if (!hasFodToken(all)) return Kind.NONE;
        if (all.contains("settings") && !all.contains("gxzw")) return Kind.NONE;
        if (hasAnimToken(all)) return Kind.ANIM;
        return Kind.ICON;
    }

    public static boolean isFod(String title, String viewId, String className, String desc) {
        return classify(title, viewId, className, desc) != Kind.NONE;
    }

    /**
     * Matches SystemUI keyguard fingerprint/lock-icon node resource IDs
     * (e.g. com.android.systemui:id/lock_icon, udfps_view, miui_gxzw_icon, fod_icon, device_entry_icon).
     */
    public static boolean isKeyguardFingerprintNodeId(String viewId) {
        String id = n(viewId);
        if (id.isEmpty()) return false;
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        if (id.contains("settings")) return false;
        return hasFodToken(id)
            || id.contains("lock_icon")
            || id.contains("lockicon")
            || id.contains("device_entry_icon")
            || id.contains("keyguard_fingerprint");
    }

    /** Window titles that are definitely unrelated system UI overlays (never a FOD highlight). */
    public static boolean isExcludedOverlayTitle(String title) {
        String t = n(title);
        if (t.isEmpty()) return false;
        return t.contains("volume") || t.contains("toast") || t.contains("statusbar")
            || t.contains("status bar") || t.contains("navigationbar") || t.contains("navigation bar")
            || t.contains("inputmethod") || t.contains("keyboard") || t.contains("ime")
            || t.contains("bouncer") || t.contains("password") || t.contains("pin")
            || t.contains("screenshot") || t.contains("power") || t.contains("clipboard")
            || t.contains("glassfp") || t.contains("fingerprint's");
    }

    /**
     * Pure geometry check: returns true if a window/overlay rect overlaps the scanner hit zone
     * and looks like a dedicated FOD / HBM / scanner overlay (not a full-screen window, not a
     * status/nav bar strip). Works even when HyperOS/OEM hides window title and getRoot() == null.
     */
    public static boolean overlapsScannerZone(int left, int top, int right, int bottom,
                                              int scannerX, int scannerY, float hitRadiusPx,
                                              int screenW, int screenH) {
        int w = right - left;
        int h = bottom - top;
        if (w < 24 || h < 24 || screenW <= 0 || screenH <= 0) return false;
        // Exclude full-screen windows (notification shade, lockscreen root, dim background)
        if (w >= screenW * 0.92f && h >= screenH * 0.85f) return false;
        // Exclude status bar and bottom gesture pill
        if (bottom <= screenH * 0.15f || top >= screenH * 0.96f) return false;
        float margin = Math.max(48f, hitRadiusPx * 1.6f);
        float closestX = Math.max(left, Math.min(scannerX, right));
        float closestY = Math.max(top, Math.min(scannerY, bottom));
        float dx = scannerX - closestX;
        float dy = scannerY - closestY;
        return (dx * dx + dy * dy) <= (margin * margin);
    }

    /**
     * Generous scanner-band check for diagnostics node dumping: captures SystemUI keyguard nodes
     * intersecting a vertical/horizontal band around the scanner (excluding full-screen containers).
     */
    public static boolean overlapsScannerBandForDiag(int left, int top, int right, int bottom,
                                                     int scannerX, int scannerY,
                                                     int screenW, int screenH) {
        int w = right - left;
        int h = bottom - top;
        if (w <= 0 || h <= 0 || screenW <= 0 || screenH <= 0) return false;
        if (w >= screenW * 0.95f && h >= screenH * 0.80f) return false;
        int bandHalfX = Math.max(220, screenW / 3);
        int bandHalfY = Math.max(220, screenH / 8);
        return right >= (scannerX - bandHalfX) && left <= (scannerX + bandHalfX)
            && bottom >= (scannerY - bandHalfY) && top <= (scannerY + bandHalfY);
    }

    /**
     * Returns true if a keyguard indication / announcement text indicates the user is actively
     * pressing the fingerprint sensor (e.g. "Hold a little longer", "Press firmly", "Удерживайте").
     */
    public static boolean isActiveScanHint(String text) {
        String s = n(text);
        if (s.isEmpty()) return false;
        return s.contains("keep finger") || s.contains("hold") || s.contains("press firm")
            || s.contains("press hard") || s.contains("move finger") || s.contains("partially")
            || s.contains("scanning") || s.contains("verifying")
            || s.contains("удержива") || s.contains("прижмите") || s.contains("подержите")
            || s.contains("сильнее") || s.contains("сканир");
    }

    /** Excludes noisy lockscreen nodes (clock, battery, charging, notifications) from geometry triggers. */
    public static boolean isNoisyLockscreenNode(String viewId, String className, String text) {
        String all = n(viewId) + " " + n(className) + " " + n(text);
        return all.contains("clock") || all.contains("date") || all.contains("battery")
            || all.contains("charging") || all.contains("notification") || all.contains("weather")
            || all.contains("media") || all.contains("carrier") || all.contains("alarm")
            || all.contains("часы") || all.contains("заряд") || all.contains("уведомл");
    }
}
