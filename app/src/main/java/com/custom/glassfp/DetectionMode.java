package com.custom.glassfp;

/**
 * User-selectable scanner press detection mode for the Non-Root edition.
 * Pure Java so every ROM/mode policy is unit-testable.
 */
public final class DetectionMode {
    private DetectionMode() {}

    /** Smart ROM-aware combination of all available non-root detectors. */
    public static final int AUTO = 0;
    /** Exact coordinates near scanner + FOD/A11y signals (never accepts obfuscated 0,0). */
    public static final int TOUCH_STRICT = 1;
    /** Accepts all watcher touches including obfuscated (0,0) on any ROM + FOD/A11y. */
    public static final int TOUCH_ANY = 2;
    /** Aggressive FOD/scanner-area window + A11y + Optical HBM/display detector (HyperOS/optical). */
    public static final int FOD_HBM = 3;
    /** Plays animation only on biometric unlock completion (zero lockscreen false triggers). */
    public static final int UNLOCK_ONLY = 4;
    /** Last resort: a small touchable a11y overlay window over a user-positioned area receives real ACTION_DOWN. */
    public static final int TOUCH_AREA = 5;

    public static final int COUNT = 6;

    public static int normalize(int raw) {
        return (raw >= 0 && raw < COUNT) ? raw : AUTO;
    }

    public static String shortName(int mode, boolean ru) {
        switch (normalize(mode)) {
            case TOUCH_STRICT:
                return ru ? "Зона сканера (точные касания)" : "Scanner zone (exact touch)";
            case TOUCH_ANY:
                return ru ? "Любое касание экрана блокировки" : "Any lockscreen touch";
            case FOD_HBM:
                return ru ? "Окно сканера + подсветка (HyperOS / оптика)" : "Scanner window + HBM (HyperOS / optical)";
            case UNLOCK_ONLY:
                return ru ? "Только при разблокировке" : "On unlock only";
            case TOUCH_AREA:
                return ru ? "Область нажатия" : "Touch area";
            case AUTO:
            default:
                return ru ? "Авто (все датчики)" : "Auto (all sensors)";
        }
    }

    public static String description(int mode, boolean ru) {
        switch (normalize(mode)) {
            case TOUCH_STRICT:
                return ru
                    ? "Срабатывает только при точных координатах в зоне сканера и сигналах системы. Исключает ложные запуски. На HyperOS / MIUI не работает: система скрывает координаты касания (0,0) — используйте «Авто»."
                    : "Triggers only on exact scanner-zone coordinates and system signals. Avoids false triggers. Does not work on HyperOS / MIUI: the system hides touch coordinates as (0,0) — use Auto.";
            case TOUCH_ANY:
                return ru
                    ? "Мгновенная анимация при касании экрана даже если прошивка скрывает координаты (0,0). Возможен запуск при касании мимо сканера."
                    : "Instant animation on touch even when the ROM hides coordinates as (0,0). Touching outside the scanner may also animate.";
            case FOD_HBM:
                return ru
                    ? "Усиленный поиск окна сканера (FOD), изменений области сканера и оптической подсветки (HBM/дисплей). Рекомендуется для HyperOS / MIUI."
                    : "Aggressive FOD window, scanner-area changes, and optical HBM/display detection. Recommended for HyperOS / MIUI.";
            case UNLOCK_ONLY:
                return ru
                    ? "Анимация запускается только в момент биометрической разблокировки (без реакции на касания экрана блокировки)."
                    : "Plays only when biometric unlock completes (no pre-unlock touch triggers).";
            case TOUCH_AREA:
                return ru
                    ? "Крайний вариант: срабатывает по нажатию в выбранной области; область перехватывает касания. Позиция и размер задаются в «Позиция и размер». На HyperOS системное окно сканера лежит выше нашего, поэтому нажатие точно в центр системного круга может уйти системе, а нажатие рядом в области — к нам. Если окно сканера не перекрывает область, касание до сканера может не дойти и разблокировка отпечатком может не сработать — тогда уменьшите область или верните «Авто»."
                    : "Last resort: triggers on a press inside the chosen area; the area intercepts touches. Position and size are set in 'Position & size'. On HyperOS the system scanner window is above ours, so a press exactly on the stock circle may go to the system while a press nearby in the area reaches us. If no system scanner window covers the area, the touch may not reach the scanner and fingerprint unlock may fail — shrink the area or go back to Auto.";
            case AUTO:
            default:
                return ru
                    ? "Автоматически сочетает зону касания, окна сканера, события спецвозможностей, оптическую подсветку и переход при разблокировке."
                    : "Automatically combines touch zone, scanner windows, accessibility signals, optical HBM, and unlock transition.";
        }
    }

    public static boolean acceptExactOutsideTouch(int mode) {
        int m = normalize(mode);
        return m != UNLOCK_ONLY && m != TOUCH_AREA;
    }

    /**
     * v2.9.4 runtime policy for obfuscated (0,0) ACTION_OUTSIDE.
     * Auto now accepts them on HyperOS / MIUI as well (diagnostics showed scanner presses arrive
     * exactly like this); false positives are reduced by {@link HyperOsObfTouchFilter}.
     */
    public static boolean acceptObfuscatedOutsideTouchV294(int mode) {
        int m = normalize(mode);
        return m == AUTO || m == TOUCH_ANY;
    }

    public static boolean usesTouchArea(int mode) {
        return normalize(mode) == TOUCH_AREA;
    }

    public static boolean acceptObfuscatedOutsideTouch(int mode, boolean hyperOs) {
        switch (normalize(mode)) {
            case TOUCH_ANY:
                return true;
            case AUTO:
                return !hyperOs;
            case TOUCH_STRICT:
            case FOD_HBM:
            case UNLOCK_ONLY:
            default:
                return false;
        }
    }

    public static boolean enableFodWindowDetection(int mode) {
        return normalize(mode) != UNLOCK_ONLY;
    }

    public static boolean enableA11yScannerSignals(int mode) {
        return normalize(mode) != UNLOCK_ONLY;
    }

    public static boolean enableOpticalHbmDetection(int mode, boolean opticalScanner) {
        int m = normalize(mode);
        if (m == FOD_HBM) return true;
        if (m == AUTO) return opticalScanner;
        return false;
    }

    public static boolean isAggressiveHbm(int mode) {
        return normalize(mode) == FOD_HBM;
    }

    public static boolean enableBiometricUnlockFallback(int mode, boolean prefUnlockFallback) {
        return prefUnlockFallback;
    }
}
