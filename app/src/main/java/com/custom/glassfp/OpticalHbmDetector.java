package com.custom.glassfp;

/**
 * Pure state machine that detects optical under-display fingerprint High Brightness Mode (HBM)
 * illumination cues on non-root devices:
 *  - sharp upward jump in system screen brightness while locked & settled;
 *  - Android 14+ HDR/SDR ratio jump on the display;
 *  - in aggressive (FOD_HBM) mode: display refresh-rate switch while locked & settled.
 */
public final class OpticalHbmDetector {
    public static final long WAKE_SETTLE_MS = 500L;
    public static final long COOLDOWN_MS = 600L;

    private long screenOnMs = -1L;
    private long lastTriggerMs = -1L;
    private int lastBrightness = -1;
    private float lastRefreshRate = -1f;
    private float lastHdrSdrRatio = -1f;
    private String lastReason = "";

    public void reset() {
        screenOnMs = -1L;
        lastTriggerMs = -1L;
        lastBrightness = -1;
        lastRefreshRate = -1f;
        lastHdrSdrRatio = -1f;
        lastReason = "reset";
    }

    public void onScreenOn(long now) {
        screenOnMs = now;
        lastBrightness = -1;
        lastRefreshRate = -1f;
        lastHdrSdrRatio = -1f;
        lastReason = "screen-on";
    }

    private boolean isSettled(long now) {
        return screenOnMs < 0L || (now - screenOnMs) >= WAKE_SETTLE_MS;
    }

    private boolean inCooldown(long now) {
        return lastTriggerMs >= 0L && (now - lastTriggerMs) < COOLDOWN_MS;
    }

    /**
     * @param brightness 0..255 system brightness value
     * @param aggressive true in FOD_HBM mode (more sensitive)
     */
    public boolean onBrightnessChanged(int brightness, long now, boolean aggressive) {
        if (brightness < 0) return false;
        int prev = lastBrightness;
        lastBrightness = brightness;
        if (prev < 0 || !isSettled(now)) {
            lastReason = "brightness baseline=" + brightness;
            return false;
        }
        if (inCooldown(now)) {
            lastReason = "brightness cooldown";
            return false;
        }
        int delta = brightness - prev;
        int minDelta = aggressive ? 12 : 25;
        boolean sharpJump = delta >= minDelta;
        boolean hbmPeak = brightness >= 235 && prev < 215;
        if (sharpJump || hbmPeak) {
            lastTriggerMs = now;
            lastReason = "brightness jump " + prev + "->" + brightness + " (delta=" + delta + ")";
            return true;
        }
        lastReason = "brightness minor " + prev + "->" + brightness;
        return false;
    }

    /**
     * @param refreshRate current display refresh rate in Hz (<= 0 if unknown)
     * @param hdrSdrRatio API 34+ Display.getHdrSdrRatio() (<= 0 if unavailable)
     * @param aggressive true in FOD_HBM mode
     */
    public boolean onDisplayChanged(float refreshRate, float hdrSdrRatio, long now, boolean aggressive) {
        float prevRr = lastRefreshRate;
        float prevHdr = lastHdrSdrRatio;
        if (refreshRate > 0f) lastRefreshRate = refreshRate;
        if (hdrSdrRatio > 0f) lastHdrSdrRatio = hdrSdrRatio;

        if (!isSettled(now)) {
            lastReason = "display baseline rr=" + refreshRate + " hdr=" + hdrSdrRatio;
            return false;
        }
        if (inCooldown(now)) {
            lastReason = "display cooldown";
            return false;
        }
        if (prevHdr > 0f && hdrSdrRatio > 1.25f && prevHdr <= 1.05f) {
            lastTriggerMs = now;
            lastReason = "hdr-sdr boost " + prevHdr + "->" + hdrSdrRatio;
            return true;
        }
        if (aggressive && prevRr > 0f && refreshRate > 0f && Math.abs(refreshRate - prevRr) >= 15f) {
            lastTriggerMs = now;
            lastReason = "refresh-rate switch " + prevRr + "->" + refreshRate;
            return true;
        }
        lastReason = "display unchanged rr=" + refreshRate + " hdr=" + hdrSdrRatio;
        return false;
    }

    public String lastReason() {
        return lastReason;
    }
}
