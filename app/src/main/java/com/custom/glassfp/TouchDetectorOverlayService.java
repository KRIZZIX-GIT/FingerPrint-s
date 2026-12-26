package com.custom.glassfp;

import android.accessibilityservice.AccessibilityService;
import android.app.KeyguardManager;
import android.app.WallpaperManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.hardware.camera2.CameraManager;
import android.hardware.display.DisplayManager;
import android.view.Display;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;

import java.io.File;
import java.io.FileOutputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class TouchDetectorOverlayService extends AccessibilityService {

    public static final int SCANNER_OPTICAL = 0;
    public static final int SCANNER_ULTRASONIC = 1;
    private static final String ROOT_TAG = "GlassFP-RootTouch";
    public static final String PREF_ROOT_MODE = "root_mode_enabled";
    public static final String PREF_UNLOCK_FALLBACK = "unlock_fallback_enabled";

    private static final long WALLPAPER_SYNC_MS = 60_000L;
    private static final long TOUCH_COOLDOWN_MS = 650L;
    private static final long TOUCH_VALID_WINDOW_MS = 3_000L;
    private static final long LOCKSCREEN_TIMEOUT_MS = 1_800L;

    private WindowManager wm;
    private KeyguardManager km;
    private PowerManager pm;
    private CameraManager camMgr;
    private DisplayManager displayManager;
    private int lastDisplayState = Display.STATE_UNKNOWN;

    private LiquidDropView dropView;
    private LiquidDropView iconOverlayView;
    private boolean iconOverlayAttached = false;
    private View touchWatcher;
    private RootTouchMonitor rootTouchMonitor;
    private DeviceCompatProfile compatProfile = null;

    private DeviceCompatProfile profile() {
        if (compatProfile == null) compatProfile = DeviceCompatProfile.resolve(this);
        return compatProfile;
    }
    private SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private WindowManager.LayoutParams dropParams;

    private boolean isAttached = false;
    private boolean prevLocked = true;
    private boolean animActive = false;
    private boolean unlockHandled = false;
    private boolean blockedByNonFp = false;
    private boolean scannerTouched = false;

    private long lastTouchMs = 0L;
    private long lastAnimMs = 0L;
    private long animGen = 0L;
    private long lastIconRecheckMs = 0L;

    private Bitmap wallpaperCache;
    private final Handler uiHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bgPool = Executors.newSingleThreadExecutor();

    private final Runnable lockscreenTimeoutRunnable = new Runnable() {
        @Override
        public void run() {
            if (!isLocked()) return;
            long elapsed = SystemClock.uptimeMillis() - lastAnimMs;
            if (dropView != null && dropView.isRunning() && elapsed < 3_500L) {
                uiHandler.postDelayed(this, 400L);
                return;
            }
            destroyOverlay("lockscreen-timeout");
        }
    };

    private final Runnable recheckIconOverlayRunnable = () -> {
        if (isLocked() && isScreenOn() && !blockedByNonFp && !animActive) {
            if (iconOverlayView == null || !iconOverlayAttached || !iconOverlayView.isAttachedToWindow()) {
                Log.i(ROOT_TAG, "iconOverlay watchdog: re-mounting missing lockscreen icon");
                unmountIconOverlay();
                syncIconOverlay();
            }
        }
    };

    private void scheduleIconOverlayWatchdog() {
        uiHandler.removeCallbacks(recheckIconOverlayRunnable);
        uiHandler.postDelayed(recheckIconOverlayRunnable, 350L);
        uiHandler.postDelayed(recheckIconOverlayRunnable, 950L);
    }

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int displayId) {}
        @Override public void onDisplayRemoved(int displayId) {}
        @Override
        public void onDisplayChanged(int displayId) {
            if (displayId != Display.DEFAULT_DISPLAY || displayManager == null) return;
            Display d = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            int state = d.getState();
            boolean wasOffOrDoze = (lastDisplayState == Display.STATE_OFF
                || lastDisplayState == Display.STATE_DOZE
                || lastDisplayState == Display.STATE_DOZE_SUSPEND);
            lastDisplayState = state;
            if (wasOffOrDoze && state == Display.STATE_ON) {
                if (prevLocked && !isLocked() && !unlockHandled && !blockedByNonFp) {
                    Log.i(ROOT_TAG, "DisplayListener: instant AOD/Doze -> STATE_ON unlock detected");
                    onUnlocked();
                } else if (isLocked() && !animActive) {
                    mountTouchWatcher();
                    syncIconOverlay();
                }
            } else if (state == Display.STATE_OFF || state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND) {
                unmountIconOverlay();
            }
        }
    };

    private final CameraManager.AvailabilityCallback cameraAvailabilityCallback =
        new CameraManager.AvailabilityCallback() {
            @Override
            public void onCameraAvailable(String cameraId) {
            }
        };

    private final Runnable wallpaperSyncRunnable = new Runnable() {
        @Override
        public void run() {
            syncWallpaper();
            uiHandler.postDelayed(this, WALLPAPER_SYNC_MS);
        }
    };

    private final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            switch (intent.getAction()) {
                case Intent.ACTION_WALLPAPER_CHANGED:
                    syncWallpaper();
                    break;
                case Intent.ACTION_SCREEN_ON: {
                    long now = SystemClock.uptimeMillis();
                    boolean wasLocked = prevLocked;
                    boolean wasUnlockHandled = unlockHandled;
                    boolean wasBlocked = blockedByNonFp;
                    boolean recentAodTouch = scannerTouched && lastTouchMs > 0L && (now - lastTouchMs) <= 1_500L;
                    long prevTouchTime = lastTouchMs;
                    boolean lockedNow = isLocked();

                    // Instant AOD / screen-off ultrasonic unlock (e.g. Samsung One UI):
                    // device is already unlocked by the time ACTION_SCREEN_ON arrives.
                    if (!lockedNow && wasLocked && !wasUnlockHandled && !wasBlocked) {
                        Log.i(ROOT_TAG, "ACTION_SCREEN_ON: instant AOD/ultrasonic unlock detected");
                        onUnlocked();
                        syncWallpaper();
                        break;
                    }

                    resetState(lockedNow);
                    if (prevLocked) {
                        mountTouchWatcher();
                        syncRootMonitor();
                        if (recentAodTouch) {
                            scannerTouched = true;
                            lastTouchMs = prevTouchTime;
                            onLockscreenTouch();
                        } else {
                            syncIconOverlay();
                            scheduleIconOverlayWatchdog();
                        }
                    } else {
                        unmountTouchWatcher();
                        unmountIconOverlay();
                        syncRootMonitor();
                        destroyOverlay("screen-on-unlocked");
                    }
                    syncWallpaper();
                    break;
                }
                case Intent.ACTION_SCREEN_OFF:
                    resetState(true);
                    uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
                    unmountTouchWatcher();
                    unmountIconOverlay();
                    destroyOverlay("screen-off");
                    // isKeyguardLocked() can still report false for a short time right after
                    // screen off, so don't gate the root monitor on it here. SCREEN_ON / unlock
                    // stops it again if the device turns out to be unlocked.
                    if (rootTouchMonitor != null) {
                        if (isRootModeEnabled()) {
                            rootTouchMonitor.start();
                        } else {
                            rootTouchMonitor.stop();
                        }
                    }
                    break;
                case Intent.ACTION_USER_PRESENT:
                    onUnlocked();
                    break;
                case Intent.ACTION_USER_UNLOCKED:
                    Log.i(ROOT_TAG, "ACTION_USER_UNLOCKED: reloading prefs, wallpaper & overlays");
                    registerPrefsListener();
                    loadWallpaperFromDisk();
                    syncWallpaper();
                    syncRootMonitor();
                    syncIconOverlay();
                    break;
            }
        }
    };

    private void resetState(boolean locked) {
        prevLocked = locked;
        animActive = false;
        unlockHandled = false;
        blockedByNonFp = false;
        scannerTouched = false;
        lastTouchMs = 0L;
        lastAnimMs = 0L;
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        wm = (WindowManager) getSystemService(WINDOW_SERVICE);
        km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
        pm = (PowerManager) getSystemService(POWER_SERVICE);
        camMgr = (CameraManager) getSystemService(Context.CAMERA_SERVICE);
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager != null) {
            try {
                Display d = displayManager.getDisplay(Display.DEFAULT_DISPLAY);
                if (d != null) lastDisplayState = d.getState();
                displayManager.registerDisplayListener(displayListener, uiHandler);
            } catch (Throwable ignored) {}
        }

        if (camMgr != null) {
            try {
                camMgr.registerAvailabilityCallback(cameraAvailabilityCallback, uiHandler);
            } catch (Throwable ignored) {}
        }

        loadWallpaperFromDisk();
        syncWallpaper();

        IntentFilter filter = new IntentFilter();
        filter.addAction(Intent.ACTION_SCREEN_ON);
        filter.addAction(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_PRESENT);
        filter.addAction(Intent.ACTION_USER_UNLOCKED);
        filter.addAction(Intent.ACTION_WALLPAPER_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        uiHandler.removeCallbacks(wallpaperSyncRunnable);
        uiHandler.postDelayed(wallpaperSyncRunnable, WALLPAPER_SYNC_MS);

        compatProfile = DeviceCompatProfile.resolve(this);
        compatProfile.log();
        Log.i(ROOT_TAG, "service connected: rootMode=" + isRootModeEnabled()
            + " unlockFallback=" + PrefsHelper.getPrefs(this).getBoolean(PREF_UNLOCK_FALLBACK, true));

        rootTouchMonitor = new RootTouchMonitor(this, wm, this::onRootTouchDown);
        registerPrefsListener();

        resetState(isLocked());
        if (prevLocked) {
            mountTouchWatcher();
        }
        syncRootMonitor();
        syncIconOverlay();
    }

    private void registerPrefsListener() {
        try {
            SharedPreferences sp = PrefsHelper.getPrefs(this);
            if (prefListener != null) {
                try { sp.unregisterOnSharedPreferenceChangeListener(prefListener); } catch (Throwable ignored) {}
            }
            prefListener = (sharedPreferences, key) -> {
                if (PREF_ROOT_MODE.equals(key)) {
                    uiHandler.post(this::syncRootMonitor);
                } else if (DeviceCompatProfile.PREF_ROM_OVERRIDE.equals(key)) {
                    uiHandler.post(() -> {
                        compatProfile = DeviceCompatProfile.resolve(TouchDetectorOverlayService.this);
                        compatProfile.log();
                    });
                } else if ("icon_type".equals(key) || "custom_symbol".equals(key)
                    || "pos_x".equals(key) || "pos_y".equals(key) || "icon_size".equals(key)
                    || "icon_crop_scale".equals(key) || "icon_crop_dx".equals(key)
                    || "icon_crop_dy".equals(key) || "icon_updated_ms".equals(key)) {
                    uiHandler.post(() -> {
                        unmountIconOverlay();
                        syncIconOverlay();
                    });
                }
            };
            sp.registerOnSharedPreferenceChangeListener(prefListener);
        } catch (Throwable ignored) {}
    }

    private boolean isScreenOn() {
        return pm == null || pm.isInteractive();
    }

    private boolean isLocked() {
        return km != null && km.isKeyguardLocked();
    }

    private boolean isRootModeEnabled() {
        return PrefsHelper.getPrefs(this).getBoolean(PREF_ROOT_MODE, false);
    }

    private void syncRootMonitor() {
        if (rootTouchMonitor == null) return;
        if (isRootModeEnabled() && isLocked()) {
            rootTouchMonitor.start();
        } else {
            rootTouchMonitor.stop();
        }
    }

    private void onRootTouchDown(float screenX, float screenY) {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int cx = sp.getInt("pos_x", 540);
        int cy = sp.getInt("pos_y", 1750);
        int legacySize = sp.getInt("size", 260);
        int iconSize = sp.getInt("icon_size", legacySize);
        float radius = Math.max(260f, iconSize * 1.45f);
        boolean near = Math.hypot(screenX - cx, screenY - cy) <= radius;
        Log.i(ROOT_TAG, "root touch (" + Math.round(screenX) + "," + Math.round(screenY) + ") zone center=("
            + cx + "," + cy + ") radius=" + Math.round(radius) + " near=" + near
            + " locked=" + isLocked() + " screenOn=" + isScreenOn() + " blockedByNonFp=" + blockedByNonFp);
        if (!near) return;
        uiHandler.post(() -> {
            if (!isLocked()) {
                Log.i(ROOT_TAG, "root touch ignored: keyguard not locked");
                return;
            }
            if (blockedByNonFp) {
                // A real finger landed inside the calibrated scanner zone, so stale
                // "face"/PIN status events must not suppress the fingerprint animation.
                Log.i(ROOT_TAG, "clearing blockedByNonFp for scanner-zone root touch");
                blockedByNonFp = false;
            }
            scannerTouched = true;
            lastTouchMs = SystemClock.uptimeMillis();
            if (isScreenOn()) {
                onLockscreenTouch();
            } else {
                Log.i(ROOT_TAG, "screen off/AOD: root touch remembered until SCREEN_ON");
            }
        });
    }

    private boolean isPointNearScanner(float x, float y) {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int cx = sp.getInt("pos_x", 540);
        int cy = sp.getInt("pos_y", 1750);
        int legacySize = sp.getInt("size", 260);
        int iconSize = sp.getInt("icon_size", legacySize);
        float radius = Math.max(260f, iconSize * 1.45f);
        return Math.hypot(x - cx, y - cy) <= radius;
    }

    /**
     * Android 14-16 / One UI often obfuscates ACTION_OUTSIDE coordinates to (0,0) or clamps
     * them to the 1x1 watcher window bounds (<= 1, <= 1).
     */
    static boolean isObfuscatedOutsideCoord(float x, float y) {
        return x <= 1f && y <= 1f;
    }

    private boolean isNearScanner(MotionEvent ev) {
        float x = (ev.getRawX() != 0f) ? ev.getRawX() : ev.getX();
        float y = (ev.getRawY() != 0f) ? ev.getRawY() : ev.getY();
        if (isObfuscatedOutsideCoord(x, y)) {
            return true;
        }
        return isPointNearScanner(x, y);
    }

    private int[] getScreenSize() {
        try {
            Rect b = wm.getMaximumWindowMetrics().getBounds();
            if (b.width() > 0 && b.height() > 0) {
                return new int[]{b.width(), b.height()};
            }
        } catch (Throwable ignored) {}
        DisplayMetrics dm = new DisplayMetrics();
        wm.getDefaultDisplay().getRealMetrics(dm);
        return new int[]{dm.widthPixels, dm.heightPixels};
    }

    private void mountTouchWatcher() {
        if (touchWatcher != null || !isLocked() || !isScreenOn()) return;
        try {
            touchWatcher = new View(this);
            touchWatcher.setOnTouchListener((v, ev) -> {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_OUTSIDE || action == MotionEvent.ACTION_DOWN) {
                    if (!isLocked() || !isScreenOn() || blockedByNonFp) return false;
                    if (!isNearScanner(ev)) return false;

                    scannerTouched = true;
                    lastTouchMs = SystemClock.uptimeMillis();
                    uiHandler.post(this::onLockscreenTouch);
                }
                return false;
            });

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                1, 1,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL |
                    WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH |
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = 0;
            params.y = 0;
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

            wm.addView(touchWatcher, params);
        } catch (Throwable t) {
            touchWatcher = null;
        }
    }

    private void unmountTouchWatcher() {
        if (touchWatcher != null) {
            try {
                wm.removeViewImmediate(touchWatcher);
            } catch (Throwable ignored) {}
            touchWatcher = null;
        }
    }

    private void syncIconOverlay() {
        if (!isLocked() || !isScreenOn() || blockedByNonFp || animActive) {
            unmountIconOverlay();
            return;
        }
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int iconType = sp.getInt("icon_type", LiquidDropView.ICON_NONE);
        if (iconType == LiquidDropView.ICON_NONE) {
            unmountIconOverlay();
            return;
        }
        if (iconOverlayAttached && iconOverlayView != null && iconOverlayView.isAttachedToWindow()) {
            iconOverlayView.setAlpha(1f);
            iconOverlayView.setVisibility(View.VISIBLE);
            return;
        }
        mountIconOverlay(sp, iconType);
    }

    private void mountIconOverlay(SharedPreferences sp, int iconType) {
        unmountIconOverlay();
        try {
            int cx = sp.getInt("pos_x", 540);
            int cy = sp.getInt("pos_y", 1750);
            int legacySize = sp.getInt("size", 260);
            int iconSize = sp.getInt("icon_size", legacySize);
            String symbol = sp.getString("custom_symbol", "FP");
            float cropScale = sp.getFloat("icon_crop_scale", 1f);
            float cropDx = sp.getFloat("icon_crop_dx", 0f);
            float cropDy = sp.getFloat("icon_crop_dy", 0f);

            int box = Math.max(64, Math.round(iconSize * 1.15f));
            int left = cx - box / 2;
            int top = cy - box / 2;

            LiquidDropView view = new LiquidDropView(this);
            view.setPreviewMode(false);
            view.setAlpha(1f);
            view.setVisibility(View.VISIBLE);
            view.setGeometry(box / 2f, box / 2f, iconSize, iconSize);
            view.setIconCrop(cropScale, cropDx, cropDy);
            File gifFile = PrefsHelper.isUserUnlocked(this) ? new File(getFilesDir(), "custom_fp_icon.gif") : null;
            boolean ok = view.setCustomIcon(iconType, symbol, gifFile);
            if (!ok) {
                return;
            }
            view.refreshThemeColors();

            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                box,
                box,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS |
                    WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = left;
            params.y = top;
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

            try {
                wm.addView(view, params);
                iconOverlayView = view;
                iconOverlayAttached = true;
                Log.i(ROOT_TAG, "iconOverlay attached (a11y) type=" + iconType + " at (" + cx + "," + cy + ") size=" + iconSize);
            } catch (Throwable firstErr) {
                if (Settings.canDrawOverlays(this)) {
                    params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    wm.addView(view, params);
                    iconOverlayView = view;
                    iconOverlayAttached = true;
                    Log.i(ROOT_TAG, "iconOverlay attached (app-overlay) type=" + iconType + " at (" + cx + "," + cy + ")");
                }
            }
        } catch (Throwable t) {
            Log.w(ROOT_TAG, "mountIconOverlay failed: " + t.getMessage());
            iconOverlayView = null;
            iconOverlayAttached = false;
        }
    }

    private void unmountIconOverlay() {
        if (iconOverlayView != null) {
            if (iconOverlayAttached) {
                try { wm.removeViewImmediate(iconOverlayView); } catch (Throwable ignored) {}
            }
            iconOverlayView = null;
            iconOverlayAttached = false;
        }
    }

    private void onLockscreenTouch() {
        long now = SystemClock.uptimeMillis();
        if (!isScreenOn() || !isLocked() || blockedByNonFp) {
            Log.i(ROOT_TAG, "onLockscreenTouch rejected: screenOn=" + isScreenOn() + " locked=" + isLocked()
                + " blockedByNonFp=" + blockedByNonFp);
            destroyOverlay("lockscreen-touch-rejected");
            return;
        }
        if (animActive && isAttached && dropView != null && dropView.isRunning()) {
            return;
        }
        if (lastAnimMs > 0L && (now - lastAnimMs) < TOUCH_COOLDOWN_MS) {
            return;
        }

        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
        uiHandler.postDelayed(lockscreenTimeoutRunnable, LOCKSCREEN_TIMEOUT_MS);
        playAnimation(true);
    }

    private void onUnlocked() {
        if (unlockHandled) return;
        Log.i(ROOT_TAG, "onUnlocked: animActive=" + animActive + " attached=" + isAttached
            + " scannerTouched=" + scannerTouched + " blockedByNonFp=" + blockedByNonFp
            + " sinceTouchMs=" + (lastTouchMs > 0L ? (SystemClock.uptimeMillis() - lastTouchMs) : -1L));
        unlockHandled = true;
        prevLocked = false;
        unmountTouchWatcher();
        unmountIconOverlay();
        if (rootTouchMonitor != null) {
            rootTouchMonitor.stop();
        }
        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);

        boolean recentScanner = scannerTouched
            || (lastTouchMs > 0L && (SystemClock.uptimeMillis() - lastTouchMs) <= 2_500L);
        if (blockedByNonFp && !recentScanner && !(animActive && isAttached)) {
            destroyOverlay("unlock-blocked-by-non-fp");
            return;
        }
        if (blockedByNonFp) {
            Log.i(ROOT_TAG, "onUnlocked: ignoring blockedByNonFp because scanner touch is recent/active");
            blockedByNonFp = false;
        }

        if (isAttached && dropView != null && dropView.isRunning()) {
            Log.i(ROOT_TAG, "onUnlocked: continuing animation onto home screen");
            dropView.onUnlockTransition();
            return;
        }

        long now = SystemClock.uptimeMillis();
        boolean recentTouch = scannerTouched || (lastTouchMs > 0L && (now - lastTouchMs) <= TOUCH_VALID_WINDOW_MS);
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        // Default true everywhere; on Android 14-16 strict UDFPS profiles the fallback is essential
        // for non-root users because the UDFPS overlay swallows the initial touch.
        boolean unlockFallback = sp.getBoolean(PREF_UNLOCK_FALLBACK, true)
            || (!isRootModeEnabled() && profile().strictUdfpsTouchStealing());

        if (recentTouch && !animActive) {
            playAnimation(false);
            return;
        }

        if (unlockFallback && !animActive && km != null && km.isKeyguardSecure()) {
            playAnimation(false);
            return;
        }

        destroyOverlay("unlock-no-recent-touch");
    }

    private static String eventText(AccessibilityEvent event) {
        StringBuilder sb = new StringBuilder();
        List<CharSequence> texts = event.getText();
        if (texts != null) {
            for (CharSequence cs : texts) {
                if (cs != null) sb.append(cs).append(' ');
            }
        }
        return sb.toString().toLowerCase(Locale.ROOT);
    }

    /**
     * Best-effort non-root detection of an active fingerprint scan from accessibility events.
     * Direct interaction events (click/select/focus/long-click/announce/hover) on a fingerprint view
     * count. Passive content/state changes count only for UDFPS overlay windows or when the text
     * indicates active illumination/scanning, so the idle lockscreen icon does not false-trigger.
     */
    private boolean isNonRootFingerprintSignal(AccessibilityEvent event, int type, String cls, String desc) {
        if (!isScreenOn() || !isLocked()) return false;
        String txt = eventText(event);
        DeviceCompatProfile p = profile();
        boolean fpView = p.matchesFingerprintKeyword(cls) || p.matchesFingerprintKeyword(desc)
            || p.matchesFingerprintKeyword(txt);
        if (!fpView) return false;

        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs != null ? pkgCs.toString().toLowerCase(Locale.ROOT) : "";
        boolean systemPkg = pkg.isEmpty() || pkg.contains("systemui") || pkg.contains("keyguard")
            || pkg.contains("oplus") || pkg.contains("miui") || pkg.contains("samsung") || pkg.contains("nothing");

        boolean interactive = type == AccessibilityEvent.TYPE_VIEW_CLICKED
            || type == AccessibilityEvent.TYPE_VIEW_SELECTED
            || type == AccessibilityEvent.TYPE_VIEW_FOCUSED
            || type == AccessibilityEvent.TYPE_VIEW_LONG_CLICKED
            || type == AccessibilityEvent.TYPE_ANNOUNCEMENT
            || type == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER;
        if (interactive) return true;

        if (!systemPkg) return false;
        boolean overlayWindow = type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            && (cls.contains("udfps") || cls.contains("fod") || cls.contains("gxzw"));
        boolean activeScan = (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)
            && (DeviceCompatProfile.indicatesActiveScan(desc) || DeviceCompatProfile.indicatesActiveScan(txt)
                || DeviceCompatProfile.indicatesActiveScan(cls));
        return overlayWindow || activeScan;
    }

    private boolean hasRecentScannerTouch() {
        return animActive || scannerTouched
            || (lastTouchMs > 0L && (SystemClock.uptimeMillis() - lastTouchMs) <= 2_500L);
    }

    /**
     * Pure testable check for whether a TYPE_VIEW_CLICKED event is an actual PIN/password/pattern key.
     * Explicitly excludes Keyguard/SecKeyguard and fingerprint/biometric views (prevents One UI false positives).
     */
    /**
     * Pure testable check: failed/partial fingerprint SystemUI messages must NEVER trigger
     * blockedByNonFp or remove the custom lockscreen icon overlay.
     */
    static boolean isFailedFingerprintMessage(String clsRaw, String descRaw, String txtRaw) {
        String all = ((clsRaw != null ? clsRaw : "") + " "
            + (descRaw != null ? descRaw : "") + " "
            + (txtRaw != null ? txtRaw : "")).toLowerCase(Locale.ROOT);
        return all.contains("not recognized") || all.contains("try again")
            || all.contains("too fast") || all.contains("moved too fast")
            || all.contains("dirty") || all.contains("partial")
            || all.contains("не распознан") || all.contains("попробуйте")
            || all.contains("приложите") || all.contains("слишком быстро")
            || all.contains("грязн");
    }

    static boolean isCredentialClick(String clsRaw, String descRaw) {
        String cls = clsRaw != null ? clsRaw.toLowerCase(Locale.ROOT) : "";
        String desc = descRaw != null ? descRaw.toLowerCase(Locale.ROOT) : "";
        if (cls.contains("fingerprint") || cls.contains("udfps") || cls.contains("gxzw")
            || cls.contains("biometric") || cls.contains("fod")
            || desc.contains("fingerprint") || desc.contains("отпечат") || desc.contains("biometric")) {
            return false;
        }
        return cls.contains("pin_button") || cls.contains("numpad") || cls.contains("sec_num_pad")
            || cls.contains("lockpattern") || cls.contains("password") || cls.contains("pin")
            || cls.contains("key_enter") || cls.contains("key_delete")
            || desc.contains("digit") || desc.contains("pin") || desc.contains("delete")
            || desc.contains("стереть") || desc.contains("password") || desc.contains("пароль")
            || desc.contains("пин");
    }

    private void detectNonFingerprintEvent(AccessibilityEvent event) {
        CharSequence pkgCs = event.getPackageName();
        String pkg = (pkgCs != null) ? pkgCs.toString().toLowerCase(Locale.ROOT) : "";
        int type = event.getEventType();
        String cls = event.getClassName() != null ? event.getClassName().toString().toLowerCase(Locale.ROOT) : "";
        String desc = event.getContentDescription() != null ? event.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";

        if (pkg.contains("camera") || pkg.contains("com.google.android.googlecamera")) {
            if (hasRecentScannerTouch()) {
                Log.i(ROOT_TAG, "camera event ignored during recent scanner touch: type=" + type + " pkg=" + pkg);
                return;
            }
            Log.i(ROOT_TAG, "blocked by camera: type=" + type + " pkg=" + pkg + " cls=" + cls);
            blockedByNonFp = true;
            unmountIconOverlay();
            if (animActive) destroyOverlay("camera");
            return;
        }

        // Only active interaction with PIN / password / pattern counts. Passive SystemUI events
        // (TYPE_WINDOW_CONTENT_CHANGED / TYPE_WINDOW_STATE_CHANGED mentioning AlternateBouncer,
        // securitycontainer, face unlock status, etc.) are emitted while unlocking with the
        // fingerprint on Evolution X / AOSP 16 and must NOT block or kill the animation.
        String txt = eventText(event);
        if (isFailedFingerprintMessage(cls, desc, txt)) {
            return;
        }

        boolean textChangedInField = type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED
            && (cls.contains("edittext") || cls.contains("password") || cls.contains("pin")
                || cls.contains("textview") || event.isPassword());

        boolean clickedCredentialKey = type == AccessibilityEvent.TYPE_VIEW_CLICKED
            && isCredentialClick(cls, desc);

        if (textChangedInField || clickedCredentialKey) {
            if (hasRecentScannerTouch()) {
                Log.i(ROOT_TAG, "credential event ignored during recent scanner touch: type=" + type
                    + " pkg=" + pkg + " cls=" + cls + " desc=" + desc);
                return;
            }
            Log.i(ROOT_TAG, "blocked by PIN/password/pattern input: type=" + type
                + " pkg=" + pkg + " cls=" + cls + " desc=" + desc);
            blockedByNonFp = true;
            unmountIconOverlay();
            if (animActive) destroyOverlay("credential-input");
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!isScreenOn()) {
            if (!animActive) destroyOverlay("a11y-screen-off");
            return;
        }
        if (event == null) return;

        boolean lockedNow = isLocked();
        if (lockedNow) {
            if (!prevLocked) {
                unlockHandled = false;
                blockedByNonFp = false;
            }
            if (isRootModeEnabled() && rootTouchMonitor != null && !rootTouchMonitor.isRunning()) {
                rootTouchMonitor.start();
            }
            detectNonFingerprintEvent(event);
            if (blockedByNonFp) {
                return;
            }
            if (touchWatcher == null && !animActive) {
                mountTouchWatcher();
            }
            if (!animActive) {
                boolean iconMissing = !iconOverlayAttached || iconOverlayView == null || !iconOverlayView.isAttachedToWindow();
                long nowMs = SystemClock.uptimeMillis();
                if (iconMissing && (nowMs - lastIconRecheckMs) >= 250L) {
                    lastIconRecheckMs = nowMs;
                    syncIconOverlay();
                }
            }

            int type = event.getEventType();
            String cls = event.getClassName() != null ? event.getClassName().toString().toLowerCase(Locale.ROOT) : "";
            String desc = event.getContentDescription() != null ? event.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
            if (isNonRootFingerprintSignal(event, type, cls, desc)) {
                Log.i(ROOT_TAG, "non-root fingerprint signal: type=" + type + " pkg=" + event.getPackageName()
                    + " cls=" + cls + " desc=" + desc);
                blockedByNonFp = false;
                scannerTouched = true;
                lastTouchMs = SystemClock.uptimeMillis();
                onLockscreenTouch();
            }
        }

        if (prevLocked && !lockedNow) {
            onUnlocked();
            return;
        }
        // Fast path: keyguard dismissal can be observed via window changes before ACTION_USER_PRESENT.
        if (prevLocked && lockedNow && !unlockHandled
            && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkgCs = event.getPackageName();
            String pkg = pkgCs != null ? pkgCs.toString() : "";
            if (!pkg.isEmpty() && !pkg.equals("com.android.systemui") && !isLocked()) {
                Log.i(ROOT_TAG, "unlock detected via window change to " + pkg);
                onUnlocked();
                return;
            }
        }
        prevLocked = lockedNow;

        if (lockedNow && isAttached && !animActive && dropView != null) {
            dropView.refreshThemeColors();
        }
    }

    private void playAnimation(boolean requireLocked) {
        if ((requireLocked && (!isScreenOn() || !isLocked())) || blockedByNonFp) {
            Log.i(ROOT_TAG, "playAnimation skipped: requireLocked=" + requireLocked + " screenOn=" + isScreenOn()
                + " locked=" + isLocked() + " blockedByNonFp=" + blockedByNonFp);
            return;
        }
        Log.i(ROOT_TAG, "playAnimation: requireLocked=" + requireLocked + " attached=" + isAttached);

        lastAnimMs = SystemClock.uptimeMillis();
        final long gen = ++animGen;
        animActive = true;
        unmountIconOverlay();

        if (isAttached && dropView != null) {
            dropView.triggerDrop(() -> onAnimationDone(gen));
            return;
        }

        SharedPreferences prefs = PrefsHelper.getPrefs(this);
        int scannerType = prefs.getInt("scanner_type", profile().defaultScannerType());
        int speedPct = Math.max(50, Math.min(200, prefs.getInt("anim_speed_pct", 100)));
        float baseSpeed = speedPct / 100f;
        float speed = (scannerType == SCANNER_OPTICAL)
            ? Math.max(0.5f, baseSpeed * 0.92f)
            : Math.min(2.5f, baseSpeed * 1.15f);

        int cx = prefs.getInt("pos_x", 540);
        int cy = prefs.getInt("pos_y", 1750);
        int legacySize = prefs.getInt("size", 260);
        int iconSize = prefs.getInt("icon_size", legacySize);
        int effectSize = prefs.getInt("effect_size", legacySize);
        int mode = prefs.getInt("anim_mode", LiquidDropView.MODE_EMOJI);
        int trail = prefs.getInt("emoji_trail", LiquidDropView.EMOJI_TRAIL_FAN);
        int iconType = prefs.getInt("icon_type", LiquidDropView.ICON_NONE);
        String symbol = prefs.getString("custom_symbol", "FP");
        String emojiSet = prefs.getString("emoji_burst_set", LiquidDropView.DEFAULT_EMOJI_SET);

        int[] screen = getScreenSize();
        int screenW = screen[0];
        int screenH = screen[1];

        int maxDia = Math.max(iconSize, effectSize);
        boolean fullscreen = (mode == LiquidDropView.MODE_FULLSCREEN);
        int boxW = fullscreen ? screenW : Math.round(maxDia * 3.7f);
        int boxH = fullscreen ? screenH : Math.round(maxDia * 3.7f);
        int left = fullscreen ? 0 : (cx - boxW / 2);
        int top = fullscreen ? 0 : (cy - boxH / 2);
        float localCx = fullscreen ? cx : (boxW / 2f);
        float localCy = fullscreen ? cy : (boxH / 2f);

        dropView = new LiquidDropView(this);
        dropView.setPreviewMode(false);
        dropView.setAnimMode(mode);
        dropView.setEmojiTrail(trail);
        dropView.setEmojiBurstSet(emojiSet);
        dropView.setAnimSpeedMultiplier(speed);
        dropView.setGeometry(localCx, localCy, iconSize, effectSize);

        dropView.setIconCrop(
            prefs.getFloat("icon_crop_scale", 1f),
            prefs.getFloat("icon_crop_dx", 0f),
            prefs.getFloat("icon_crop_dy", 0f)
        );
        File gifFile = PrefsHelper.isUserUnlocked(this) ? new File(getFilesDir(), "custom_fp_icon.gif") : null;
        dropView.setCustomIcon(iconType, symbol, gifFile);
        dropView.refreshThemeColors();

        if (wallpaperCache != null && !wallpaperCache.isRecycled()) {
            dropView.setBackground(wallpaperCache, screenW, screenH, left, top);
        }

        dropParams = new WindowManager.LayoutParams(
            boxW,
            boxH,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE |
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS |
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        );
        dropParams.gravity = Gravity.TOP | Gravity.START;
        dropParams.x = left;
        dropParams.y = top;
        dropParams.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;

        try {
            wm.addView(dropView, dropParams);
            isAttached = true;
            Log.i(ROOT_TAG, "playAnimation: overlay attached (a11y) " + boxW + "x" + boxH + " at (" + left + "," + top + ")");
            dropView.triggerDrop(() -> onAnimationDone(gen));
        } catch (Throwable t) {
            if (Settings.canDrawOverlays(this)) {
                try {
                    dropParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    wm.addView(dropView, dropParams);
                    isAttached = true;
                    Log.i(ROOT_TAG, "playAnimation: overlay attached (app-overlay fallback) " + boxW + "x" + boxH);
                    dropView.triggerDrop(() -> onAnimationDone(gen));
                    return;
                } catch (Throwable t2) {
                    Log.w(ROOT_TAG, "playAnimation: fallback addView failed", t2);
                }
            }
            animActive = false;
            Log.w(ROOT_TAG, "playAnimation: addView failed", t);
            scheduleIconOverlayWatchdog();
        }
    }

    private void onAnimationDone(long gen) {
        uiHandler.post(() -> {
            if (gen != animGen) return;
            destroyOverlay("animation-done");
        });
    }

    private void destroyOverlay() {
        destroyOverlay("unspecified");
    }

    private void destroyOverlay(String reason) {
        if (dropView != null || animActive) {
            Log.i(ROOT_TAG, "destroyOverlay: reason=" + reason + " attached=" + isAttached + " locked=" + isLocked());
        }
        animGen++;
        animActive = false;
        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
        if (!isLocked()) {
            unmountTouchWatcher();
            unmountIconOverlay();
        }
        if (dropView != null) {
            dropView.cancelRevealAnimation();
            dropView.setAlpha(0f);
            dropView.setVisibility(View.GONE);
            if (isAttached) {
                try { wm.removeViewImmediate(dropView); } catch (Throwable ignored) {}
            }
            dropView = null;
            dropParams = null;
            isAttached = false;
        }
        if (isLocked() && isScreenOn() && !blockedByNonFp) {
            syncIconOverlay();
            scheduleIconOverlayWatchdog();
        }
    }

    private void loadWallpaperFromDisk() {
        if (!PrefsHelper.isUserUnlocked(this)) return;
        bgPool.execute(() -> {
            try {
                File wpFile = new File(getFilesDir(), "wallpaper_source.png");
                if (!wpFile.exists()) return;
                DisplayMetrics dm = new DisplayMetrics();
                wm.getDefaultDisplay().getRealMetrics(dm);
                int maxW = dm.widthPixels;
                int maxH = dm.heightPixels;

                BitmapFactory.Options opts = new BitmapFactory.Options();
                opts.inJustDecodeBounds = true;
                BitmapFactory.decodeFile(wpFile.getAbsolutePath(), opts);
                if (opts.outWidth <= 0 || opts.outHeight <= 0) return;

                int sample = 1;
                while ((opts.outWidth / sample) > maxW * 1.25f || (opts.outHeight / sample) > maxH * 1.25f) {
                    sample *= 2;
                }
                opts.inSampleSize = Math.max(1, sample);
                opts.inJustDecodeBounds = false;
                opts.inPreferredConfig = Bitmap.Config.ARGB_8888;

                Bitmap decoded = BitmapFactory.decodeFile(wpFile.getAbsolutePath(), opts);
                if (decoded == null) return;

                float scale = Math.max((float) maxW / decoded.getWidth(), (float) maxH / decoded.getHeight());
                int tw = Math.max(1, Math.round(decoded.getWidth() * scale));
                int th = Math.max(1, Math.round(decoded.getHeight() * scale));
                if (tw != decoded.getWidth() || th != decoded.getHeight()) {
                    Bitmap scaled = Bitmap.createScaledBitmap(decoded, tw, th, true);
                    if (scaled != decoded) {
                        decoded.recycle();
                        decoded = scaled;
                    }
                }
                final Bitmap ready = decoded;
                uiHandler.post(() -> {
                    Bitmap old = wallpaperCache;
                    wallpaperCache = ready;
                    refreshWallpaperOnView();
                    if (old != null && old != ready && !old.isRecycled()) {
                        old.recycle();
                    }
                });
            } catch (Throwable ignored) {}
        });
    }

    private void syncWallpaper() {
        if (WallpaperExtractor.hasCustomWallpaper(this)) {
            loadWallpaperFromDisk();
            return;
        }
        bgPool.execute(() -> {
            try {
                Bitmap ready = WallpaperExtractor.extractAndSave(this, WallpaperExtractor.rootModeEnabled(this));
                if (ready == null) {
                    loadWallpaperFromDisk();
                    return;
                }
                uiHandler.post(() -> {
                    Bitmap old = wallpaperCache;
                    wallpaperCache = ready;
                    refreshWallpaperOnView();
                    if (old != null && old != ready && !old.isRecycled()) {
                        old.recycle();
                    }
                });
            } catch (Throwable t) {
                Log.i(ROOT_TAG, "syncWallpaper failed: " + t);
            }
        });
    }

    private void refreshWallpaperOnView() {
        if (isAttached && dropView != null && dropParams != null && wallpaperCache != null && !wallpaperCache.isRecycled()) {
            DisplayMetrics dm = new DisplayMetrics();
            wm.getDefaultDisplay().getRealMetrics(dm);
            dropView.setBackground(wallpaperCache, dm.widthPixels, dm.heightPixels, dropParams.x, dropParams.y);
            dropView.invalidate();
        }
    }

    @Override
    public void onInterrupt() {
        destroyOverlay("interrupt");
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        if (iconOverlayAttached) {
            unmountIconOverlay();
            syncIconOverlay();
        }
    }

    @Override
    public boolean onUnbind(Intent intent) {
        unmountTouchWatcher();
        unmountIconOverlay();
        if (rootTouchMonitor != null) {
            rootTouchMonitor.stop();
        }
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); } catch (Throwable ignored) {}
        }
        destroyOverlay("unbind");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        bgPool.shutdown();
        unmountTouchWatcher();
        unmountIconOverlay();
        if (rootTouchMonitor != null) {
            rootTouchMonitor.stop();
        }
        if (prefListener != null) {
            try {
                PrefsHelper.getPrefs(this)
                    .unregisterOnSharedPreferenceChangeListener(prefListener);
            } catch (Throwable ignored) {}
        }
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); } catch (Throwable ignored) {}
        }
        if (camMgr != null) {
            try {
                camMgr.unregisterAvailabilityCallback(cameraAvailabilityCallback);
            } catch (Throwable ignored) {}
        }
        try { unregisterReceiver(receiver); } catch (Throwable ignored) {}
        destroyOverlay("service-destroy");
    }
}