package com.custom.glassfp;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.UserManager;

/**
 * Direct-Boot-safe SharedPreferences helper.
 *
 * When the device is locked before the very first unlock after reboot (Direct Boot),
 * accessing credential-encrypted (CE) storage throws IllegalStateException.
 * Critical settings are mirrored into device-protected (DE) storage so the service
 * and BootReceiver never crash during Direct Boot.
 */
public final class PrefsHelper {

    public static final String PREFS_NAME = "fp_prefs";
    public static final String DE_PREFS_NAME = "fp_prefs_boot";
    public static final String PREF_DETECTION_MODE = "detection_mode";

    private PrefsHelper() {}

    public static int detectionMode(SharedPreferences sp) {
        return DetectionMode.normalize(sp.getInt(PREF_DETECTION_MODE, DetectionMode.AUTO));
    }

    public static float animSpeed(SharedPreferences sp) {
        if (sp.contains("anim_speed")) {
            return AnimationTiming.clampSpeed(sp.getFloat("anim_speed", 1.0f));
        }
        return AnimationTiming.clampSpeed(sp.getInt("anim_speed_pct", 100) / 100f);
    }

    public static int tailMode(SharedPreferences sp) {
        return AnimationTiming.normalizeMode(sp.getInt("tail_mode", AnimationTiming.TAIL_NORMAL));
    }

    public static int tailDelay(SharedPreferences sp) {
        return AnimationTiming.normalizeDelay(sp.getInt("tail_delay_ms", AnimationTiming.DEFAULT_DELAY_MS));
    }

    public static void applyTiming(Context ctx, LiquidDropView view) {
        SharedPreferences sp = getPrefs(ctx);
        view.setAnimSpeedMultiplier(animSpeed(sp));
        view.setTail(tailMode(sp), tailDelay(sp));
    }

    private static void mirrorTimingAndIcons(SharedPreferences src, SharedPreferences.Editor ed) {
        ed.putFloat("anim_speed", animSpeed(src));
        ed.putInt("tail_mode", tailMode(src));
        ed.putInt("tail_delay_ms", tailDelay(src));
        ed.putInt("icon_type", src.getInt("icon_type", 0));
        ed.putInt("icon_preset_id", src.getInt("icon_preset_id", 0));
        ed.putInt("icon_size", src.getInt("icon_size", src.getInt("size", 260)));
        ed.putString("custom_symbol", src.getString("custom_symbol", "👻"));
        ed.putFloat("icon_crop_scale", src.getFloat("icon_crop_scale", 1f));
        ed.putFloat("icon_crop_dx", src.getFloat("icon_crop_dx", 0f));
        ed.putFloat("icon_crop_dy", src.getFloat("icon_crop_dy", 0f));
        ed.putLong("icon_updated_ms", src.getLong("icon_updated_ms", 0L));
    }

    public static boolean isUserUnlocked(Context ctx) {
        if (ctx == null) return true;
        try {
            UserManager um = (UserManager) ctx.getSystemService(Context.USER_SERVICE);
            return um == null || um.isUserUnlocked();
        } catch (Throwable ignored) {
            return true;
        }
    }

    public static SharedPreferences getPrefs(Context ctx) {
        if (isUserUnlocked(ctx)) {
            try {
                return ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            } catch (IllegalStateException ignored) {
                // Fall back to device-protected storage if CE storage is not yet available
            }
        }
        return ctx.createDeviceProtectedStorageContext()
            .getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE);
    }

    /** Copies essential service/boot preferences from CE storage to DE storage. */
    public static void mirrorCriticalToDeviceProtected(Context ctx) {
        if (!isUserUnlocked(ctx)) return;
        try {
            SharedPreferences src = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences dst = ctx.createDeviceProtectedStorageContext()
                .getSharedPreferences(DE_PREFS_NAME, Context.MODE_PRIVATE);
            SharedPreferences.Editor ed = dst.edit();
            ed.putBoolean(TouchDetectorOverlayService.PREF_UNLOCK_FALLBACK,
                src.getBoolean(TouchDetectorOverlayService.PREF_UNLOCK_FALLBACK, true));
            ed.putInt(PREF_DETECTION_MODE, detectionMode(src));
            if (src.contains(TouchAreaSpec.PREF_X)) ed.putInt(TouchAreaSpec.PREF_X, src.getInt(TouchAreaSpec.PREF_X, 540));
            if (src.contains(TouchAreaSpec.PREF_Y)) ed.putInt(TouchAreaSpec.PREF_Y, src.getInt(TouchAreaSpec.PREF_Y, 1750));
            if (src.contains(TouchAreaSpec.PREF_SIZE)) ed.putInt(TouchAreaSpec.PREF_SIZE, src.getInt(TouchAreaSpec.PREF_SIZE, 340));
            ed.putInt("pos_x", src.getInt("pos_x", 540));
            ed.putInt("pos_y", src.getInt("pos_y", 1750));
            ed.putInt("size", src.getInt("size", 260));
            ed.putInt("icon_size", src.getInt("icon_size", src.getInt("size", 260)));
            ed.putInt("effect_size", src.getInt("effect_size", src.getInt("size", 260)));
            ed.putInt("anim_mode", src.getInt("anim_mode", LiquidDropView.MODE_EMOJI));
            ed.putInt("emoji_trail", src.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN));
            ed.putInt("icon_type", src.getInt("icon_type", LiquidDropView.ICON_NONE));
            ed.putString("custom_symbol", src.getString("custom_symbol", "FP"));
            ed.putString("emoji_burst_set", src.getString("emoji_burst_set", LiquidDropView.DEFAULT_EMOJI_SET));
            ed.putFloat("icon_crop_scale", src.getFloat("icon_crop_scale", 1f));
            ed.putFloat("icon_crop_dx", src.getFloat("icon_crop_dx", 0f));
            ed.putFloat("icon_crop_dy", src.getFloat("icon_crop_dy", 0f));
            ed.putInt("anim_speed_pct", src.getInt("anim_speed_pct", 100));
            ed.putString(DeviceCompatProfile.PREF_ROM_OVERRIDE,
                src.getString(DeviceCompatProfile.PREF_ROM_OVERRIDE, DeviceCompatProfile.OVERRIDE_AUTO));
            ed.putBoolean(DeviceCompatProfile.PREF_SETUP_COMPLETED,
                src.getBoolean(DeviceCompatProfile.PREF_SETUP_COMPLETED, false));
            if (src.contains("scanner_type")) {
                ed.putInt("scanner_type", src.getInt("scanner_type", TouchDetectorOverlayService.SCANNER_ULTRASONIC));
            }
            mirrorTimingAndIcons(src, ed);
            ed.apply();
        } catch (Throwable ignored) {}
    }
}
