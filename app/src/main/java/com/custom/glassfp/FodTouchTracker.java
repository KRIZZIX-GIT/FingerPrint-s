package com.custom.glassfp;

import java.util.HashSet;
import java.util.Set;

/**
 * Pure state machine that turns snapshots of the visible MIUI/HyperOS FOD windows into
 * "finger is on the scanner" signals.
 *
 *  - The idle icon window (GxzwIcon) may be visible all the time: it is learned as baseline and
 *    never triggers by itself.
 *  - A FOD animation window (GxzwAnim / gxzw_anim / HBM) that appears, or any FOD window that was
 *    not part of the baseline, means a finger landed on the sensor.
 *  - The idle icon becoming visible again after it was hidden (HyperOS hides it while scanning)
 *    is treated as a weak signal.
 *  - After a signal, nothing new fires until the FOD windows return to the baseline (finger up)
 *    or {@link #RELEASE_TIMEOUT_MS} passes.
 */
public final class FodTouchTracker {
    public static final long RELEASE_TIMEOUT_MS = 1_500L;

    public enum Signal { NONE, FOD_WINDOW_APPEARED, FOD_ANIM_WINDOW, FOD_ICON_REAPPEARED }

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

    /**
     * @param iconKeys keys of visible idle FOD icon windows
     * @param animKeys keys of visible FOD animation windows
     * @param fingerAlreadyDown true if another source already reported the finger on the scanner
     */
    public Signal onSnapshot(Set<String> iconKeys, Set<String> animKeys, long now, boolean fingerAlreadyDown) {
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
            if (!animKeys.isEmpty() && !fingerAlreadyDown) {
                // The animation window is already up on the first snapshot: finger on the sensor.
                return start(Signal.FOD_ANIM_WINDOW, now, "anim window present at baseline " + animKeys);
            }
            lastReason = "baseline learned icons=" + iconKeys + " anims=" + animKeys;
            return Signal.NONE;
        }

        Set<String> newAnims = new HashSet<>(animKeys);
        newAnims.removeAll(baseline);
        Set<String> newIcons = new HashSet<>(iconKeys);
        newIcons.removeAll(baseline);

        boolean atBaseline = newAnims.isEmpty() && newIcons.isEmpty();
        if (active) {
            if (!iconVisible && iconSeenBefore) iconHiddenDuringActive = true;
            if (atBaseline && (iconVisible || !iconSeenBefore)) {
                // Back to idle: finger lifted.
                active = false;
                iconHiddenDuringActive = false;
                // Learn windows that stayed (e.g. icon shown after first touch on AOD).
                baseline.addAll(iconKeys);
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
        // The idle icon hiding / reappearing is NOT a trigger: HyperOS also hides it for AOD,
        // notifications and the bouncer, which would cause false animations.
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
