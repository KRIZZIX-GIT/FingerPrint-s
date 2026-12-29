package com.custom.glassfp;

/**
 * User-selectable lockscreen press detection mode ("Распознавание нажатия").
 * Pure Java (no Android dependencies) so it is unit-testable.
 */
public final class DetectionMode {

    /** Automatic 1x1 ACTION_OUTSIDE watcher with scanner-zone hit test (Pixel/AOSP/Samsung/etc.). */
    public static final int AUTO = 0;
    /** User-positioned touchable overlay area that intercepts touches in its bounds. */
    public static final int TOUCH_AREA = 1;

    /** Legacy v2.9.4 value for TOUCH_AREA, normalized to {@link #TOUCH_AREA} on upgrade. */
    private static final int LEGACY_TOUCH_AREA = 4;

    public static final int[] ALL_MODES = {
        AUTO,
        TOUCH_AREA
    };

    private DetectionMode() {}

    public static int normalize(int mode) {
        if (mode == TOUCH_AREA || mode == LEGACY_TOUCH_AREA) {
            return TOUCH_AREA;
        }
        return AUTO;
    }

    public static boolean usesWatcher(int mode) {
        return normalize(mode) == AUTO;
    }

    public static boolean usesTouchArea(int mode) {
        return normalize(mode) == TOUCH_AREA;
    }

    public static String shortName(int mode, boolean ru) {
        switch (normalize(mode)) {
            case TOUCH_AREA:
                return ru ? "Область нажатия" : "Touch area";
            case AUTO:
            default:
                return ru ? "Автоматически" : "Automatic";
        }
    }

    public static String title(int mode, boolean ru) {
        return shortName(mode, ru);
    }

    public static String description(int mode, boolean ru) {
        switch (normalize(mode)) {
            case TOUCH_AREA:
                return ru
                    ? "Невидимая область на экране блокировки, позицию и размер которой вы задаёте сами. Область перехватывает касания в своих границах (скрывается на экране PIN, шторке и после разблокировки)."
                    : "An invisible area on the lock screen that you position and size yourself. The area intercepts touches inside its bounds (hidden on PIN/bouncer, notification shade, and after unlock).";
            case AUTO:
            default:
                return ru
                    ? "Автоматическое определение касания сканера отпечатка на экране блокировки (рекомендуется для Pixel, AOSP, Samsung One UI, Nothing OS и др.)."
                    : "Automatic fingerprint scanner touch detection on the lock screen (recommended for Pixel, AOSP, Samsung One UI, Nothing OS, etc.).";
        }
    }
}
