package com.custom.glassfp;

import android.content.Context;
import android.os.Build;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight Android version + ROM family detection (with optional user manual override)
 * so non-root UDFPS heuristics, scanner defaults, and OEM guidance adapt across ROMs.
 */
public final class DeviceCompatProfile {

    public static final String TAG = "GlassFP";
    public static final String PREF_ROM_OVERRIDE = "rom_override";
    public static final String PREF_SETUP_COMPLETED = "setup_completed";
    public static final String OVERRIDE_AUTO = "AUTO";

    public enum RomFamily {
        ONE_UI,
        PIXEL_AOSP,
        EVOLUTION_X,
        NOTHING_OS,
        HYPEROS_MIUI,
        OXYGEN_COLOR_OS,
        LINEAGE_CUSTOM,
        GENERIC
    }

    public final int sdkInt;
    public final RomFamily rom;
    public final String detail;
    public final boolean isManualOverride;

    private static volatile DeviceCompatProfile cachedAuto;

    DeviceCompatProfile(int sdkInt, RomFamily rom, String detail) {
        this(sdkInt, rom, detail, false);
    }

    DeviceCompatProfile(int sdkInt, RomFamily rom, String detail, boolean isManualOverride) {
        this.sdkInt = sdkInt;
        this.rom = rom;
        this.detail = detail;
        this.isManualOverride = isManualOverride;
    }

    /** Returns cached auto-detected profile (no manual override). */
    public static DeviceCompatProfile get() {
        DeviceCompatProfile p = cachedAuto;
        if (p == null) {
            synchronized (DeviceCompatProfile.class) {
                p = cachedAuto;
                if (p == null) {
                    p = detectAuto();
                    cachedAuto = p;
                }
            }
        }
        return p;
    }

    /** Always performs fresh hardware/property ROM auto-detection. */
    public static DeviceCompatProfile detectAuto() {
        String evo = sysProp("ro.evolution.version");
        String nothing = sysProp("ro.nothing.version");
        if (nothing.isEmpty()) nothing = sysProp("ro.nothing.build.version");
        String miui = sysProp("ro.miui.ui.version.name");
        String hyper = sysProp("ro.mi.os.version.name");
        String oplus = sysProp("ro.build.version.oplusrom");
        if (oplus.isEmpty()) oplus = sysProp("ro.build.version.opporom");
        String lineage = sysProp("ro.lineage.version");
        String crdroid = sysProp("ro.crdroid.version");
        String pixelos = sysProp("ro.pixelos.version");
        String oneui = sysProp("ro.build.version.oneui");
        String sep = sysProp("ro.build.version.sep");

        String detail = "evo=" + evo + " nothing=" + nothing + " miui=" + miui + " hyper=" + hyper
            + " oplus=" + oplus + " lineage=" + lineage + " crdroid=" + crdroid + " pixelos=" + pixelos
            + " oneui=" + oneui + " sep=" + sep;
        RomFamily rom = classify(Build.VERSION.SDK_INT, Build.MANUFACTURER, Build.BRAND, Build.DISPLAY,
            Build.FINGERPRINT, evo, nothing, miui, hyper, oplus, lineage, crdroid, pixelos, oneui, sep);
        DeviceCompatProfile p = new DeviceCompatProfile(Build.VERSION.SDK_INT, rom, detail, false);
        cachedAuto = p;
        return p;
    }

    /** Resolves active profile respecting user's `rom_override` preference (Direct-Boot safe). */
    public static DeviceCompatProfile resolve(Context ctx) {
        DeviceCompatProfile auto = get();
        if (ctx == null) return auto;
        try {
            String override = PrefsHelper.getPrefs(ctx).getString(PREF_ROM_OVERRIDE, OVERRIDE_AUTO);
            return resolve(override, auto);
        } catch (Throwable ignored) {
            return auto;
        }
    }

    /** Pure testable resolution given an override string and an auto-detected profile. */
    static DeviceCompatProfile resolve(String romOverride, DeviceCompatProfile autoDetected) {
        if (romOverride == null) return autoDetected;
        String trimmed = romOverride.trim().toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty() || OVERRIDE_AUTO.equals(trimmed)) {
            return autoDetected;
        }
        try {
            RomFamily parsed = RomFamily.valueOf(trimmed);
            return new DeviceCompatProfile(autoDetected.sdkInt, parsed, autoDetected.detail, true);
        } catch (IllegalArgumentException ignored) {
            return autoDetected;
        }
    }

    /** Pure classification, unit-testable (14-arg compatibility overload). */
    static RomFamily classify(
        int sdk, String manufacturer, String brand, String display, String fingerprint,
        String evo, String nothing, String miui, String hyper, String oplus,
        String lineage, String crdroid, String pixelos, String oneui
    ) {
        return classify(sdk, manufacturer, brand, display, fingerprint,
            evo, nothing, miui, hyper, oplus, lineage, crdroid, pixelos, oneui, "");
    }

    /** Pure classification, unit-testable. */
    static RomFamily classify(
        int sdk, String manufacturer, String brand, String display, String fingerprint,
        String evo, String nothing, String miui, String hyper, String oplus,
        String lineage, String crdroid, String pixelos, String oneui, String sep
    ) {
        String all = (nz(manufacturer) + " " + nz(brand) + " " + nz(display) + " " + nz(fingerprint))
            .toLowerCase(Locale.ROOT);
        if (!nz(evo).isEmpty() || all.contains("evolution")) return RomFamily.EVOLUTION_X;
        if (!nz(nothing).isEmpty() || nz(manufacturer).toLowerCase(Locale.ROOT).contains("nothing")
            || all.contains("nothing")) return RomFamily.NOTHING_OS;
        if (!nz(oneui).isEmpty() || !nz(sep).isEmpty()
            || nz(manufacturer).toLowerCase(Locale.ROOT).contains("samsung")
            || nz(brand).toLowerCase(Locale.ROOT).contains("samsung")) return RomFamily.ONE_UI;
        if (!nz(miui).isEmpty() || !nz(hyper).isEmpty()
            || nz(manufacturer).toLowerCase(Locale.ROOT).matches(".*(xiaomi|redmi|poco).*")) return RomFamily.HYPEROS_MIUI;
        if (!nz(oplus).isEmpty()
            || nz(manufacturer).toLowerCase(Locale.ROOT).matches(".*(oppo|oneplus|realme).*")) return RomFamily.OXYGEN_COLOR_OS;
        if (!nz(lineage).isEmpty() || !nz(crdroid).isEmpty() || !nz(pixelos).isEmpty()
            || all.contains("lineage") || all.contains("crdroid")) return RomFamily.LINEAGE_CUSTOM;
        if (nz(manufacturer).toLowerCase(Locale.ROOT).contains("google")
            || nz(brand).toLowerCase(Locale.ROOT).contains("google")) return RomFamily.PIXEL_AOSP;
        return RomFamily.GENERIC;
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    static String sysProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method m = c.getMethod("get", String.class, String.class);
            Object v = m.invoke(null, key, "");
            return v == null ? "" : v.toString().trim();
        } catch (Throwable t) {
            return "";
        }
    }

    /** Android 14+ or OEM ROMs whose UDFPS overlay swallows touches on the sensor. */
    public boolean strictUdfpsTouchStealing() {
        return sdkInt >= 34
            || rom == RomFamily.ONE_UI
            || rom == RomFamily.HYPEROS_MIUI
            || rom == RomFamily.OXYGEN_COLOR_OS
            || rom == RomFamily.NOTHING_OS;
    }

    /**
     * HyperOS / MIUI: the 1x1 outside-touch watcher cannot see touches on the FOD window and
     * ACTION_OUTSIDE coordinates are zeroed for SystemUI touches, so special handling applies.
     */
    public boolean hyperOsFodHandling() {
        return rom == RomFamily.HYPEROS_MIUI;
    }

    /** Smart default scanner type when the user has not explicitly chosen one yet. */
    public int defaultScannerType() {
        switch (rom) {
            case ONE_UI:
                return TouchDetectorOverlayService.SCANNER_ULTRASONIC;
            case PIXEL_AOSP:
            case EVOLUTION_X:
            case NOTHING_OS:
            case OXYGEN_COLOR_OS:
            case HYPEROS_MIUI:
                return TouchDetectorOverlayService.SCANNER_OPTICAL;
            default:
                return TouchDetectorOverlayService.SCANNER_ULTRASONIC;
        }
    }

    /** Keywords that identify fingerprint/UDFPS views in accessibility events, ROM-aware. */
    public List<String> fingerprintKeywords() {
        List<String> k = new ArrayList<>(Arrays.asList(
            "fingerprint", "udfps", "отпечат", "biometric", "biometrics"));
        switch (rom) {
            case HYPEROS_MIUI:
                k.addAll(Arrays.asList("gxzw", "miui_fod", "miui_keyguard", "fp_icon", "fod"));
                break;
            case NOTHING_OS:
                k.addAll(Arrays.asList("nt_udfps", "nothing_udfps", "nothing", "fod"));
                break;
            case OXYGEN_COLOR_OS:
                k.addAll(Arrays.asList("onscreenfingerprint", "oplus_fp", "oplus", "coloros", "fod"));
                break;
            case ONE_UI:
                k.addAll(Arrays.asList("sec_biometric", "sem_fingerprint", "biometricprompt", "knox", "fod", "samsung"));
                break;
            case EVOLUTION_X:
            case PIXEL_AOSP:
            case LINEAGE_CUSTOM:
                k.addAll(Arrays.asList("gxzw", "fod"));
                break;
            case GENERIC:
            default:
                k.addAll(Arrays.asList("gxzw", "fod", "onscreenfingerprint", "sec_biometric"));
                break;
        }
        return k;
    }

    public boolean matchesFingerprintKeyword(String haystack) {
        if (haystack == null || haystack.isEmpty()) return false;
        String low = haystack.toLowerCase(Locale.ROOT);
        for (String kw : fingerprintKeywords()) {
            if (low.contains(kw)) return true;
        }
        return false;
    }

    /** Keywords that indicate the sensor is actively illuminated / scanning (not idle icon draw). */
    public static boolean indicatesActiveScan(String haystack) {
        if (haystack == null || haystack.isEmpty()) return false;
        String low = haystack.toLowerCase(Locale.ROOT);
        return low.contains("illuminat") || low.contains("hbm") || low.contains("scanning")
            || low.contains("acquired") || low.contains("authenticat") || low.contains("touch the fingerprint")
            || low.contains("сканир") || low.contains("прилож");
    }

    public static String displayName(RomFamily rf, boolean isRu) {
        switch (rf) {
            case ONE_UI: return "Samsung One UI";
            case PIXEL_AOSP: return "Google Pixel / Stock AOSP";
            case EVOLUTION_X: return "Evolution X";
            case NOTHING_OS: return "Nothing OS";
            case HYPEROS_MIUI: return "Xiaomi HyperOS / MIUI";
            case OXYGEN_COLOR_OS: return "OxygenOS / ColorOS / Realme UI";
            case LINEAGE_CUSTOM: return "LineageOS / crDroid / Custom AOSP";
            case GENERIC:
            default:
                return isRu ? "Другая прошивка (Generic Android)" : "Other ROM (Generic Android)";
        }
    }

    public static String shortName(RomFamily rf, boolean isRu) {
        switch (rf) {
            case ONE_UI: return "One UI";
            case PIXEL_AOSP: return "Pixel / AOSP";
            case EVOLUTION_X: return "Evolution X";
            case NOTHING_OS: return "Nothing OS";
            case HYPEROS_MIUI: return "HyperOS / MIUI";
            case OXYGEN_COLOR_OS: return "Oxygen / ColorOS";
            case LINEAGE_CUSTOM: return "Lineage / Custom";
            case GENERIC:
            default:
                return isRu ? "Generic" : "Generic";
        }
    }

    public String displayName(boolean isRu) {
        return displayName(this.rom, isRu);
    }

    public String shortName(boolean isRu) {
        return shortName(this.rom, isRu);
    }

    public String shortSummary(boolean isRu) {
        boolean ultra = defaultScannerType() == TouchDetectorOverlayService.SCANNER_ULTRASONIC;
        if (isRu) {
            return (ultra ? "Сканер по умолчанию: Ультразвук" : "Сканер по умолчанию: Оптика")
                + (strictUdfpsTouchStealing() ? " • Усиленный перехват разблокировки" : " • Стандартный режим");
        }
        return (ultra ? "Default scanner: Ultrasonic" : "Default scanner: Optical")
            + (strictUdfpsTouchStealing() ? " • Enhanced unlock transition" : " • Standard mode");
    }

    public String describe() {
        return "Android SDK " + sdkInt + " (" + Build.VERSION.RELEASE + "), ROM=" + rom
            + (isManualOverride ? " [MANUAL]" : " [AUTO]")
            + ", strictUdfps=" + strictUdfpsTouchStealing() + ", " + detail
            + ", device=" + Build.MANUFACTURER + "/" + Build.BRAND + "/" + Build.DEVICE;
    }

    public void log() {
        Log.i(TAG, "DeviceCompatProfile: " + describe());
    }
}
