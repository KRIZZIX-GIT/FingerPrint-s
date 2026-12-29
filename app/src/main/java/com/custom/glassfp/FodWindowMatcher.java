package com.custom.glassfp;

import java.util.Locale;

/**
 * Pure matcher (unit-testable) for MIUI / HyperOS fingerprint-on-display (FOD) windows and views.
 *
 * HyperOS draws the under-display fingerprint icon and its touch animation in dedicated SystemUI /
 * AOD windows ("GxzwIcon", "GxzwAnim", "gxzw_anim", "MiuiFodView", ...). Those windows sit above
 * our 1x1 outside-touch watcher, so a finger on the sensor never produces ACTION_OUTSIDE for us.
 * Accessibility window / view names are the only non-root hint that the finger is on the sensor.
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

    /** Packages that host the MIUI/HyperOS keyguard and FOD windows. */
    public static boolean isFodHostPackage(String pkg) {
        String p = n(pkg);
        if (p.isEmpty()) return true; // TYPE_WINDOWS_CHANGED often has no package
        return p.contains("systemui") || p.contains("miui.aod") || p.contains("keyguard")
            || p.contains("miui.home") || p.equals("android");
    }

    private static boolean hasFodToken(String s) {
        return s.contains("gxzw") || hasFodWord(s) || s.contains("fingerprint")
            || s.contains("udfps") || s.contains("отпечат");
    }

    /** "fod" only as a token: fod, miui_fod, FodView, fod_anim; not "fodder". */
    private static boolean hasFodWord(String s) {
        int i = s.indexOf("fod");
        while (i >= 0) {
            boolean leftOk = i == 0 || !Character.isLetter(s.charAt(i - 1)) || endsWithMiui(s, i);
            int e = i + 3;
            boolean rightOk = e >= s.length() || !Character.isLetter(s.charAt(e))
                || s.startsWith("view", e) || s.startsWith("icon", e) || s.startsWith("anim", e);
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
            || s.contains("light") || s.contains("recogniz") || s.contains("unlock")
            || s.contains("effect") || s.contains("halo");
    }

    /**
     * Classifies one window title / view id / class name / content description.
     * "fod" alone is matched only as a word-ish token to avoid e.g. "fodder".
     */
    public static Kind classify(String title, String viewId, String className, String desc) {
        String id = n(viewId);
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        String all = n(title) + " " + id + " " + n(className) + " " + n(desc);
        if (!hasFodToken(all)) return Kind.NONE;
        // Exclude unrelated views that merely mention fingerprints in text (settings, prompts).
        if (all.contains("settings") && !all.contains("gxzw")) return Kind.NONE;
        if (hasAnimToken(all)) return Kind.ANIM;
        return Kind.ICON;
    }

    public static boolean isFod(String title, String viewId, String className, String desc) {
        return classify(title, viewId, className, desc) != Kind.NONE;
    }
}
