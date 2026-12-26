package com.custom.glassfp;

import android.os.Build;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Lightweight Android version + ROM family detection so non-root UDFPS heuristics and
 * wallpaper extraction adapt automatically across ROMs.
 */
public final class DeviceCompatProfile {

    public static final String TAG = "GlassFP-RootTouch";

    public enum RomFamily {
        EVOLUTION_X,
        NOTHING_OS,
        PIXEL_AOSP,
        HYPEROS_MIUI,
        OXYGEN_COLOR_OS,
        ONE_UI,
        LINEAGE_CUSTOM,
        GENERIC
    }

    public final int sdkInt;
    public final RomFamily rom;
    public final String detail;

    private static volatile DeviceCompatProfile cached;

    DeviceCompatProfile(int sdkInt, RomFamily rom, String detail) {
        this.sdkInt = sdkInt;
        this.rom = rom;
        this.detail = detail;
    }

    public static DeviceCompatProfile get() {
        DeviceCompatProfile p = cached;
        if (p == null) {
            synchronized (DeviceCompatProfile.class) {
                p = cached;
                if (p == null) {
                    p = detect();
                    cached = p;
                }
            }
        }
        return p;
    }

    private static DeviceCompatProfile detect() {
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
        return new DeviceCompatProfile(Build.VERSION.SDK_INT, rom, detail);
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

    /** Android 14+ (SDK 34) AOSP/One UI UDFPS overlay tends to swallow touches on the sensor. */
    public boolean strictUdfpsTouchStealing() {
        return sdkInt >= 34 || rom == RomFamily.ONE_UI;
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
                k.addAll(Arrays.asList("gxzw", "miui_fod", "fod"));
                break;
            case NOTHING_OS:
                k.addAll(Arrays.asList("nt_udfps", "nothing", "fod"));
                break;
            case OXYGEN_COLOR_OS:
                k.addAll(Arrays.asList("oplus", "fod"));
                break;
            case ONE_UI:
                k.addAll(Arrays.asList("sec_biometric", "sem_fingerprint", "knox", "fod", "samsung"));
                break;
            case EVOLUTION_X:
            case PIXEL_AOSP:
            case LINEAGE_CUSTOM:
            case GENERIC:
            default:
                k.addAll(Arrays.asList("gxzw", "fod"));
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

    public String describe() {
        return "Android SDK " + sdkInt + " (" + Build.VERSION.RELEASE + "), ROM=" + rom
            + ", strictUdfps=" + strictUdfpsTouchStealing() + ", " + detail
            + ", device=" + Build.MANUFACTURER + "/" + Build.BRAND + "/" + Build.DEVICE;
    }

    public void log() {
        Log.i(TAG, "DeviceCompatProfile: " + describe());
    }
}
