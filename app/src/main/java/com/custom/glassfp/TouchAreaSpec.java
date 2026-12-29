package com.custom.glassfp;

/**
 * Geometry of the user-positioned touch area ("Область нажатия" detection mode).
 * Pure Java so it is unit-testable.
 */
public final class TouchAreaSpec {
    public static final String PREF_X = "touch_area_x";
    public static final String PREF_Y = "touch_area_y";
    public static final String PREF_SIZE = "touch_area_size";
    public static final int MIN_SIZE = 120;
    public static final int MAX_SIZE = 700;

    public final int cx;
    public final int cy;
    public final int size;

    public TouchAreaSpec(int cx, int cy, int size) {
        this.cx = cx;
        this.cy = cy;
        this.size = clampSize(size);
    }

    public static int clampSize(int s) {
        return Math.max(MIN_SIZE, Math.min(MAX_SIZE, s));
    }

    /** Default: centred on the saved scanner position, a bit larger than the icon so the ring around it is covered. */
    public static int defaultSize(int iconSize) {
        int s = iconSize > 0 ? Math.round(iconSize * 1.35f) : 340;
        return clampSize(Math.max(s, 300));
    }

    public int left() { return cx - size / 2; }
    public int top() { return cy - size / 2; }

    public boolean contains(float x, float y) {
        return x >= left() && x <= left() + size && y >= top() && y <= top() + size;
    }

    /** Whether the touch area window should be mounted right now. */
    public static boolean shouldMount(int detectionMode, boolean locked, boolean screenOn,
                                      boolean bouncerShown, boolean shadeExpanded, boolean blockedByNonFp) {
        return DetectionMode.normalize(detectionMode) == DetectionMode.TOUCH_AREA
            && locked && screenOn && !bouncerShown && !shadeExpanded && !blockedByNonFp;
    }
}
