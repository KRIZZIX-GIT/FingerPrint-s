package com.custom.glassfp;

/**
 * Best-effort filter for obfuscated ACTION_OUTSIDE (0,0) watcher touches on HyperOS / MIUI.
 *
 * HyperOS delivers every lockscreen touch to our 1x1 watcher as ACTION_OUTSIDE with zeroed
 * coordinates, so a scanner press and a tap / swipe elsewhere look identical. This class keeps a
 * tiny bounded history of recent SystemUI accessibility events and decides:
 *  - before the animation: reject touches while the shade / QS / control centre is expanded, while
 *    the bouncer is shown, while the display is not fully on (AOD / doze), and a second (0,0) that
 *    follows a swipe-like burst of SystemUI events after the first one;
 *  - after the animation started: within {@link #CANCEL_WINDOW_MS} cancel it when a gesture /
 *    click / shade / camera-or-affordance launch signal arrives.
 *
 * Pure Java (no Android dependencies) so it is unit-testable. Not thread safe: call on the main thread.
 */
public final class HyperOsObfTouchFilter {
    public static final long CANCEL_WINDOW_MS = 250L;
    public static final long CANCEL_FADE_MS = 120L;
    /** Second (0,0) within this time after a swipe-like first one is treated as part of the gesture. */
    public static final long SWIPE_FOLLOWUP_MS = 700L;
    /** SystemUI events this soon after a (0,0) count as caused by that touch. */
    public static final long BURST_WINDOW_MS = 450L;
    public static final long SHADE_STICKY_MS = 4_000L;

    // android.view.accessibility.AccessibilityEvent constants (kept literal: pure Java)
    static final int TYPE_VIEW_CLICKED = 0x00000001;
    static final int TYPE_VIEW_SCROLLED = 0x00001000;
    static final int TYPE_WINDOW_STATE_CHANGED = 0x00000020;
    static final int TYPE_WINDOW_CONTENT_CHANGED = 0x00000800;
    static final int TYPE_WINDOWS_CHANGED = 0x00400000;

    public static final class Verdict {
        public final boolean accept;
        public final String reason;
        Verdict(boolean accept, String reason) { this.accept = accept; this.reason = reason; }
    }

    private boolean shadeExpanded = false;
    private long shadeExpandedMs = -1L;

    private long lastAcceptedObfMs = -1L;
    private int burstStateChanges = 0;
    private int burstScrolls = 0;
    private boolean burstShade = false;

    private long pendingStartMs = -1L;
    private boolean pendingStartedNew = false;

    public static boolean isSystemUiPackage(String pkg) {
        if (pkg == null || pkg.isEmpty()) return true; // window titles without a package: trust the title match
        
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        return p.contains("systemui") || p.contains("keyguard");
    }

    static boolean looksLikeShade(String cls, String desc, String text) {
        String s = ((cls == null ? "" : cls) + " " + (desc == null ? "" : desc) + " "
            + (text == null ? "" : text)).toLowerCase(java.util.Locale.ROOT);
        return s.contains("notificationshade") || s.contains("notification_panel")
            || s.contains("notificationpanel") || s.contains("qspanel")
            || s.contains("controlcenter") || s.contains("control_center")
            || s.contains("центр управления") || s.contains("control center")
            || s.contains("шторка") || s.contains("notification shade");
    }

    /** Packages that legitimately own windows while the keyguard is showing. */
    static boolean isKeyguardPackage(String pkg, String ownPackage) {
        if (pkg == null || pkg.isEmpty()) return true;
        String p = pkg.toLowerCase(java.util.Locale.ROOT);
        if (ownPackage != null && p.equals(ownPackage.toLowerCase(java.util.Locale.ROOT))) return true;
        return p.equals("android") || p.contains("systemui") || p.contains("keyguard")
            || p.contains("screenrecorder") || p.contains("aod") || p.contains("miui.home.launcher")
            || p.contains("inputmethod") || p.contains("wallpaper");
    }

    public void onShadeExpanded(long now) {
        shadeExpanded = true;
        shadeExpandedMs = now;
        if (lastAcceptedObfMs >= 0L && now - lastAcceptedObfMs <= BURST_WINDOW_MS) burstShade = true;
    }

    public void onShadeCollapsed() {
        shadeExpanded = false;
        shadeExpandedMs = -1L;
    }

    public boolean isShadeExpanded(long now) {
        return shadeExpanded && shadeExpandedMs >= 0L && now - shadeExpandedMs <= SHADE_STICKY_MS;
    }

    /** Feed every accessibility event while locked. Returns a cancel reason or null. */
    public String onA11yEvent(long now, String pkg, int type, String cls, String desc, String text,
                              boolean locked, String ownPackage) {
        boolean sys = isSystemUiPackage(pkg);
        if (sys && looksLikeShade(cls, desc, text)
            && (type == TYPE_WINDOW_STATE_CHANGED || type == TYPE_WINDOWS_CHANGED)) {
            onShadeExpanded(now);
        }
        if (lastAcceptedObfMs >= 0L && now >= lastAcceptedObfMs && now - lastAcceptedObfMs <= BURST_WINDOW_MS && sys) {
            if (type == TYPE_WINDOW_STATE_CHANGED) burstStateChanges++;
            if (type == TYPE_VIEW_SCROLLED) burstScrolls++;
        }
        if (pendingStartMs < 0L) return null;
        if (now < pendingStartMs || now - pendingStartMs > CANCEL_WINDOW_MS) {
            pendingStartMs = -1L;
            return null;
        }
        String reason = null;
        if (sys && type == TYPE_VIEW_CLICKED) reason = "systemui-view-clicked";
        else if (type == TYPE_VIEW_SCROLLED) reason = "view-scrolled";
        else if (sys && looksLikeShade(cls, desc, text)) reason = "shade-expanded";
        else if (type == TYPE_WINDOW_STATE_CHANGED && locked && !isKeyguardPackage(pkg, ownPackage)) {
            String p = pkg == null ? "" : pkg.toLowerCase(java.util.Locale.ROOT);
            reason = p.contains("camera") ? "camera-launch:" + pkg : "affordance-launch:" + pkg;
        }
        if (reason != null) pendingStartMs = -1L;
        return reason;
    }

    /** Window snapshot hint: a SystemUI window whose title looks like the shade / control centre. */
    public void onWindowTitle(long now, String pkg, String title) {
        if (isSystemUiPackage(pkg) && looksLikeShade(title, null, null)) onShadeExpanded(now);
    }

    public Verdict evaluate(long now, boolean heuristicsEnabled, boolean locked, boolean screenFullyOn,
                            boolean bouncerShown) {
        if (!locked) return new Verdict(false, "obf-rejected-not-locked");
        if (!screenFullyOn) return new Verdict(false, heuristicsEnabled ? "obf-rejected-screen-not-fully-on" : "obf-rejected-screen-off");
        if (bouncerShown) return new Verdict(false, "obf-rejected-bouncer");
        if (!heuristicsEnabled) {
            noteAccepted(now);
            return new Verdict(true, "obf-hyperos-accepted-heuristics-off");
        }
        if (isShadeExpanded(now)) return new Verdict(false, "obf-rejected-shade-expanded");
        if (lastAcceptedObfMs >= 0L && now >= lastAcceptedObfMs && now - lastAcceptedObfMs <= SWIPE_FOLLOWUP_MS
            && (burstScrolls > 0 || burstStateChanges >= 2 || burstShade)) {
            return new Verdict(false, "obf-rejected-swipe-followup(state=" + burstStateChanges
                + ",scroll=" + burstScrolls + (burstShade ? ",shade" : "") + ")");
        }
        noteAccepted(now);
        return new Verdict(true, "obf-hyperos-accepted");
    }

    private void noteAccepted(long now) {
        lastAcceptedObfMs = now;
        burstStateChanges = 0;
        burstScrolls = 0;
        burstShade = false;
    }

    /** Called after the accepted touch went through the trigger gate. */
    public void armCancelWatch(long now, boolean startedNewAnimation) {
        pendingStartMs = now;
        pendingStartedNew = startedNewAnimation;
    }

    public boolean pendingStartedNewAnimation() { return pendingStartedNew; }

    public boolean isCancelWatchArmed(long now) {
        return pendingStartMs >= 0L && now - pendingStartMs <= CANCEL_WINDOW_MS;
    }

    public void disarmCancelWatch() { pendingStartMs = -1L; }

    public void reset() {
        shadeExpanded = false;
        shadeExpandedMs = -1L;
        lastAcceptedObfMs = -1L;
        burstStateChanges = 0;
        burstScrolls = 0;
        burstShade = false;
        pendingStartMs = -1L;
    }
}
