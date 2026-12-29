package com.custom.glassfp;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * Pure state machine that turns snapshots of visible FOD / scanner-area windows into
 * "finger is on the scanner" signals.
 *
 *  - Idle icon windows (e.g. GxzwIcon) and idle scanner-area overlays are learned as baseline
 *    and never trigger by themselves.
 *  - A FOD animation window (GxzwAnim / HBM) that appears, any new FOD window, or any NEW
 *    overlay window overlapping the scanner zone (even unnamed / root==null) means a finger
 *    landed on the sensor.
 *  - Bounds changes (e.g. idle 160x160 icon expanding to 360x360 animation) produce a new key
 *    and therefore trigger immediately.
 */
public final class FodTouchTracker {
    public static final long RELEASE_TIMEOUT_MS = 1_500L;

    public enum Signal { NONE, FOD_WINDOW_APPEARED, FOD_ANIM_WINDOW, FOD_ICON_REAPPEARED, SCANNER_OVERLAY_APPEARED }

    private final Set<String> baseline = new HashSet<>();
    private boolean baselineKnown = false;
    private boolean iconSeenBefore = false;
    private boolean active = false;
    private long activeSinceMs = -1L;
    private boolean iconHiddenDuringActive = false;
    private String lastReason = "";

    public void reset() {
        baseline.clear();
        baselineKnown = false;
        iconSeenBefore = false;
        active = false;
        activeSinceMs = -1L;
        iconHiddenDuringActive = false;
    }

    /** Screen turned on / new lock session: relearn the baseline from the next snapshot. */
    public void onScreenOn() {
        baselineKnown = false;
        baseline.clear();
        active = false;
        activeSinceMs = -1L;
        iconHiddenDuringActive = false;
    }

    /** Backwards-compatible 4-arg overload (named FOD windows only). */
    public Signal onSnapshot(Set<String> iconKeys, Set<String> animKeys, long now, boolean fingerAlreadyDown) {
        return onSnapshot(iconKeys, animKeys, Collections.<String>emptySet(), now, fingerAlreadyDown);
    }

    /**
     * @param iconKeys keys of visible idle FOD icon windows
     * @param animKeys keys of visible FOD animation windows
     * @param scannerOverlayKeys keys of unnamed/generic overlay windows overlapping the scanner zone
     * @param fingerAlreadyDown true if another source already reported the finger on the scanner
     */
    public Signal onSnapshot(Set<String> iconKeys, Set<String> animKeys,
                             Set<String> scannerOverlayKeys, long now, boolean fingerAlreadyDown) {
        boolean iconVisible = !iconKeys.isEmpty();
        if (iconVisible) iconSeenBefore = true;

        if (active && activeSinceMs >= 0L && now - activeSinceMs > RELEASE_TIMEOUT_MS) {
            active = false;
        }

        if (!baselineKnown) {
            baselineKnown = true;
            baseline.clear();
            baseline.addAll(iconKeys);
            baseline.addAll(animKeys);
            baseline.addAll(scannerOverlayKeys);
            if (!animKeys.isEmpty() && !fingerAlreadyDown) {
                return start(Signal.FOD_ANIM_WINDOW, now, "anim window present at baseline " + animKeys);
            }
            lastReason = "baseline learned icons=" + iconKeys + " anims=" + animKeys + " overlays=" + scannerOverlayKeys;
            return Signal.NONE;
        }

        Set<String> newAnims = new HashSet<>(animKeys);
        newAnims.removeAll(baseline);
        Set<String> newIcons = new HashSet<>(iconKeys);
        newIcons.removeAll(baseline);
        Set<String> newOverlays = new HashSet<>(scannerOverlayKeys);
        newOverlays.removeAll(baseline);

        boolean atBaseline = newAnims.isEmpty() && newIcons.isEmpty() && newOverlays.isEmpty();
        if (active) {
            if (!iconVisible && iconSeenBefore) iconHiddenDuringActive = true;
            if (atBaseline && (iconVisible || !iconSeenBefore)) {
                active = false;
                iconHiddenDuringActive = false;
                baseline.addAll(iconKeys);
                baseline.addAll(scannerOverlayKeys);
            }
            lastReason = "fod press still active";
            return Signal.NONE;
        }

        if (!newAnims.isEmpty()) {
            return start(Signal.FOD_ANIM_WINDOW, now, "new anim window " + newAnims);
        }
        if (!newIcons.isEmpty()) {
            return start(Signal.FOD_WINDOW_APPEARED, now, "new fod window " + newIcons);
        }
        if (!newOverlays.isEmpty()) {
            return start(Signal.SCANNER_OVERLAY_APPEARED, now, "new scanner-zone overlay " + newOverlays);
        }
        lastReason = "no fod change";
        return Signal.NONE;
    }

    private Signal start(Signal s, long now, String why) {
        active = true;
        activeSinceMs = now;
        lastReason = why;
        return s;
    }

    public boolean isActive() { return active; }
    public String lastReason() { return lastReason; }
    public Set<String> baseline() { return new HashSet<>(baseline); }
}
