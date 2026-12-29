package com.custom.glassfp;

/**
 * How the non-root AccessibilityService renders its lockscreen icon and unlock animation overlays.
 *
 * On MIUI/HyperOS, SystemUI's FOD windows (MiuiGxzwIconView / MiuiGxzwAnimView / MiuiGxzwOverlayView)
 * typically use TYPE_SECURE_SYSTEM_OVERLAY (layer 33 in AOSP WindowManagerPolicy), which sits above
 * TYPE_ACCESSIBILITY_OVERLAY (layer 31). On Android 14+ (API 34+), AccessibilityService's
 * attachAccessibilityOverlayToDisplay() attaches a SurfaceControl to DisplayContent.mA11yOverlayLayer
 * (layer Integer.MAX_VALUE - 1), above mWindowingLayer and all standard/system window types.
 */
public final class OverlayRenderMode {

    /** Auto: on HyperOS/MIUI API 34+ tries DisplayOverlay (fallback ReElevate); on other ROMs uses Standard. */
    public static final int AUTO = 0;
    /** API 34+ AccessibilityService.attachAccessibilityOverlayToDisplay(SurfaceControl) above system windows. */
    public static final int DISPLAY_OVERLAY = 1;
    /** TYPE_ACCESSIBILITY_OVERLAY + re-add (removeView + addView) after FOD windows appear. */
    public static final int RE_ELEVATE = 2;
    /** Standard TYPE_ACCESSIBILITY_OVERLAY (v2.9.1 behaviour). */
    public static final int STANDARD = 3;
    /** Hide custom icon under stock FOD and radiate animation outward around the stock scanner circle. */
    public static final int AROUND_STOCK = 4;

    public static final int COUNT = 5;

    private OverlayRenderMode() {}

    public static int normalize(int raw) {
        if (raw < 0 || raw >= COUNT) return AUTO;
        return raw;
    }

    /**
     * Resolves AUTO (and API-level constraints) into the concrete rendering strategy.
     */
    public static int resolveEffective(int mode, boolean isHyperOs, int sdkInt) {
        int m = normalize(mode);
        switch (m) {
            case DISPLAY_OVERLAY:
                return sdkInt >= 34 ? DISPLAY_OVERLAY : STANDARD;
            case RE_ELEVATE:
                return RE_ELEVATE;
            case STANDARD:
                return STANDARD;
            case AROUND_STOCK:
                return AROUND_STOCK;
            case AUTO:
            default:
                if (isHyperOs) {
                    return sdkInt >= 34 ? DISPLAY_OVERLAY : RE_ELEVATE;
                }
                return STANDARD;
        }
    }

    public static boolean shouldUseDisplayOverlay(int mode, boolean isHyperOs, int sdkInt) {
        if (sdkInt < 34) return false;
        int eff = resolveEffective(mode, isHyperOs, sdkInt);
        return eff == DISPLAY_OVERLAY || eff == AROUND_STOCK;
    }

    public static boolean shouldReElevateOnFod(int mode, boolean isHyperOs, int sdkInt) {
        int eff = resolveEffective(mode, isHyperOs, sdkInt);
        return eff == RE_ELEVATE;
    }

    public static boolean shouldHideCustomIcon(int mode) {
        return normalize(mode) == AROUND_STOCK;
    }

    public static boolean shouldUseAroundStockHalo(int mode) {
        return normalize(mode) == AROUND_STOCK;
    }

    public static String pathLabel(int effectiveMode) {
        switch (effectiveMode) {
            case DISPLAY_OVERLAY: return "display-overlay-sc";
            case RE_ELEVATE:      return "a11y-re-elevate";
            case AROUND_STOCK:    return "around-stock";
            case STANDARD:
            default:              return "a11y-standard";
        }
    }

    public static String shortName(int mode, boolean ru) {
        switch (normalize(mode)) {
            case DISPLAY_OVERLAY:
                return ru ? "Наложение поверх системы (API 34+)" : "System-top overlay (API 34+)";
            case RE_ELEVATE:
                return ru ? "Переподнимать окна" : "Re-elevate windows";
            case STANDARD:
                return ru ? "Обычный" : "Standard";
            case AROUND_STOCK:
                return ru ? "Вокруг системной иконки" : "Around stock icon";
            case AUTO:
            default:
                return ru ? "Авто" : "Auto";
        }
    }

    public static String description(int mode, boolean ru) {
        switch (normalize(mode)) {
            case DISPLAY_OVERLAY:
                return ru
                    ? "Android 14+: SurfaceControl поверх системных окон (HyperOS FOD)"
                    : "Android 14+: SurfaceControl above system windows (HyperOS FOD)";
            case RE_ELEVATE:
                return ru
                    ? "Пересоздаёт окна приложения после появления окна сканера"
                    : "Re-adds app overlays after the system scanner window appears";
            case STANDARD:
                return ru
                    ? "Стандартное окно доступности (как на Pixel/Samsung/AOSP)"
                    : "Standard accessibility overlay (default for Pixel/Samsung/AOSP)";
            case AROUND_STOCK:
                return ru
                    ? "Скрывает свою иконку и выводит анимацию вокруг встроенной"
                    : "Hides custom icon and expands animation around the stock icon";
            case AUTO:
            default:
                return ru
                    ? "На HyperOS (Android 14+) пробует слой поверх системы; на остальных — обычный"
                    : "Uses system-top layer on HyperOS (Android 14+); standard on other ROMs";
        }
    }
}
