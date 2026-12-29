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
    private static final String LOG_TAG = "GlassFP";
    public static final String PREF_UNLOCK_FALLBACK = "unlock_fallback_enabled";
    /** HyperOS (0,0) false-positive heuristics (default on). */
    public static final String PREF_HYPEROS_HEURISTICS = "hyperos_touch_heuristics";
    public static final String ACTION_REFRESH_STATE = "com.custom.glassfp.ACTION_REFRESH_STATE";

    private static final long WALLPAPER_SYNC_MS = 60_000L;
    private static final long TOUCH_COOLDOWN_MS = AnimationInstances.DEBOUNCE_MS;
    private static final long TOUCH_VALID_WINDOW_MS = 3_000L;
    private static final long LOCKSCREEN_TIMEOUT_MS = 1_800L;

    private WindowManager wm;
    private KeyguardManager km;
    private PowerManager pm;
    private CameraManager camMgr;
    private DisplayManager displayManager;
    private int lastDisplayState = Display.STATE_UNKNOWN;
    private boolean lastDisplayStateWasOff = false;

    /** Screen off while locked: keep the icon overlay mounted, visible and fully opaque. */
    private void keepIconWhileScreenOff() {
        if (!isLocked() || blockedByNonFp) return;
        iconCtl.onScreenOffWhileLocked(SystemClock.uptimeMillis());
        if (iconOverlayView == null || !iconOverlayAttached || !iconOverlayView.isAttachedToWindow()) {
            syncIconOverlay();
        }
        if (iconOverlayView != null && iconOverlayAttached) {
            iconOverlayView.animate().cancel();
            iconOverlayView.resetIdleIcon();
            iconOverlayView.setAlpha(1f);
            iconOverlayView.setVisibility(View.VISIBLE);
            iconOverlayView.prepareForWake();
            iconHiddenByTouch = false;
        }
    }

    private void preShowIconOnWake() {
        if (!isLocked() || blockedByNonFp) return;
        if (!bouncerShown) {
            // The finger that touched the scanner before/while the screen was off is gone by wake.
            iconCtl.onScreenOffWhileLocked(SystemClock.uptimeMillis());
        }
        if (iconOverlayView == null || !iconOverlayAttached || !iconOverlayView.isAttachedToWindow()) {
            syncIconOverlay();
        }
        if (iconOverlayView != null && iconOverlayAttached && !bouncerShown) {
            iconOverlayView.animate().cancel();
            if (iconHiddenByTouch || iconOverlayView.getVisibility() != View.VISIBLE
                || iconOverlayView.getAlpha() < 1f) {
                iconOverlayView.resetIdleIcon();
                iconHiddenByTouch = false;
            }
            iconOverlayView.setVisibility(View.VISIBLE);
            iconOverlayView.setAlpha(1f);
            iconOverlayView.prepareForWake();
            if (iconSurface != null) {
                iconSurface.setAlpha(1f);
                iconSurface.setVisible(true);
                iconSurface.requestRender();
            }
        }
    }

    private LiquidDropView dropView;
    private DisplayOverlaySurface animSurface;
    private LiquidDropView iconOverlayView;
    private WindowManager.LayoutParams iconOverlayParams;
    private DisplayOverlaySurface iconSurface;
    private boolean iconOverlayAttached = false;
    private boolean displayOverlayFallbackActive = false;
    private long lastReElevateMs = 0L;
    private static final long RE_ELEVATE_COOLDOWN_MS = 400L;
    private final LockscreenDiagnosticsBuffer diagBuffer = new LockscreenDiagnosticsBuffer();
    private View touchWatcher;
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
    private long lastUnlockUptimeMs = -1L;
    private long animAttachedUptimeMs = 0L;
    private long animHardTimeoutMs = 4_000L;
    private long watchdogLastFrameCount = -1L;
    private long watchdogLastAdvanceMs = 0L;
    private long lastNodeDumpMs = 0L;
    private int lastDiagBrightness = Integer.MIN_VALUE;
    private float lastDiagRr = -1f;
    private float lastDiagHdr = -1f;
    private final IconVisibilityController iconCtl =
        new IconVisibilityController(IconVisibilityController.NONROOT_FALLBACK_MS);
    private boolean bouncerShown = false;
    private long lastBouncerScanMs = 0L;
    private boolean iconHiddenByTouch = false;
    private final HyperOsObfTouchFilter hyperObfFilter = new HyperOsObfTouchFilter();
    private boolean lastWatcherTouchWasHyperObf = false;
    private boolean hyperObfAnimPending = false;
    private boolean hyperObfArmAfterStart = false;
    private long hyperObfAnimGen = -1L;
    private View touchAreaView;
    private boolean touchAreaAttached = false;
    private final UnlockSourceTracker unlockSrc = new UnlockSourceTracker();
    /** One press = one animation: every trigger source goes through this gate. */
    private final TriggerGate triggerGate = new TriggerGate();
    private final OpticalHbmDetector opticalHbm = new OpticalHbmDetector();
    private android.database.ContentObserver brightnessObserver;

    private int currentDetectionMode() {
        return PrefsHelper.detectionMode(PrefsHelper.getPrefs(this));
    }

    private int currentRenderMode() {
        return PrefsHelper.renderMode(PrefsHelper.getPrefs(this));
    }

    private boolean isHyperOs() {
        return profile().hyperOsFodHandling();
    }

    private boolean shouldReElevateNow() {
        int rm = currentRenderMode();
        if (OverlayRenderMode.shouldReElevateOnFod(rm, isHyperOs(), Build.VERSION.SDK_INT)) return true;
        return displayOverlayFallbackActive && isHyperOs();
    }

    private boolean shouldUseDisplayOverlayNow(int renderMode, boolean locked) {
        return OverlayRenderMode.shouldUseDisplayOverlayNow(
            renderMode, isHyperOs(), Build.VERSION.SDK_INT, locked, displayOverlayFallbackActive);
    }

    private String readSysProp(String key) {
        try {
            Class<?> sp = Class.forName("android.os.SystemProperties");
            Object val = sp.getMethod("get", String.class, String.class).invoke(null, key, "");
            return val == null ? "" : val.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private String buildDiagnosticsHeader() {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int dm = currentDetectionMode();
        int rm = currentRenderMode();
        int effRm = OverlayRenderMode.resolveEffective(rm, isHyperOs(), Build.VERSION.SDK_INT);
        String miuiVer = readSysProp("ro.miui.ui.version.name");
        String osVer = readSysProp("ro.mi.os.version.name");
        StringBuilder sb = new StringBuilder();
        sb.append("App: 2.9.4-nonroot (API ").append(Build.VERSION.SDK_INT)
          .append(", Android ").append(Build.VERSION.RELEASE).append(")\n");
        sb.append("Device: ").append(Build.MANUFACTURER).append(" / ").append(Build.BRAND)
          .append(" / ").append(Build.MODEL).append("\n");
        if (!osVer.isEmpty() || !miuiVer.isEmpty()) {
            sb.append("HyperOS/MIUI: os=").append(osVer).append(" miui=").append(miuiVer).append("\n");
        }
        sb.append("ROM profile: ").append(profile().rom)
          .append(" (hyperOsFod=").append(isHyperOs()).append(")\n");
        sb.append("Detection: ").append(DetectionMode.shortName(dm, false))
          .append(" | Render: ").append(OverlayRenderMode.shortName(rm, false))
          .append(" -> ").append(OverlayRenderMode.pathLabel(effRm)).append("\n");
        sb.append("Scanner: type=").append(isOpticalScanner() ? "optical" : "ultrasonic")
          .append(" pos=(").append(sp.getInt("pos_x", 540)).append(",").append(sp.getInt("pos_y", 1750)).append(")")
          .append(" iconSize=").append(sp.getInt("icon_size", sp.getInt("size", 260)))
          .append(" effectSize=").append(sp.getInt("effect_size", sp.getInt("size", 260)));
        List<String> warnings = LockscreenDiagnosticsBuffer.buildConfigWarnings(
            isHyperOs(), isOpticalScanner(), dm, false);
        for (String w : warnings) {
            sb.append("\n").append(w);
        }
        return sb.toString();
    }

    private void flushDiagnostics() {
        try {
            PrefsHelper.saveDiagnosticsReport(this, diagBuffer.formatReport(buildDiagnosticsHeader()));
        } catch (Throwable ignored) {}
    }

    private void reElevateOverlaysIfNeeded(long now, String reason) {
        if (!shouldReElevateNow() || !isLocked() || bouncerShown || blockedByNonFp) return;
        if (now - lastReElevateMs < RE_ELEVATE_COOLDOWN_MS) return;
        lastReElevateMs = now;
        boolean reAdded = false;
        if (iconSurface == null && iconOverlayAttached && iconOverlayView != null && iconOverlayParams != null) {
            try {
                wm.removeViewImmediate(iconOverlayView);
                wm.addView(iconOverlayView, iconOverlayParams);
                reAdded = true;
            } catch (Throwable t) {
                Log.w(LOG_TAG, "reElevate iconOverlay failed: " + t.getMessage());
            }
        }
        if (animSurface == null && isAttached && dropView != null && dropParams != null) {
            try {
                wm.removeViewImmediate(dropView);
                wm.addView(dropView, dropParams);
                reAdded = true;
            } catch (Throwable t) {
                Log.w(LOG_TAG, "reElevate dropView failed: " + t.getMessage());
            }
        }
        if (reAdded) {
            Log.i(TriggerGate.TAG, "nonroot re-elevated overlays (" + reason + ")");
            diagBuffer.recordEvent(now, "RE_ELEVATE", "re-added WM overlays (" + reason + ")");
        }
    }

    private boolean isOpticalScanner() {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        return sp.getInt("scanner_type", profile().defaultScannerType()) == SCANNER_OPTICAL;
    }

    private void registerBrightnessObserver() {
        if (brightnessObserver != null) return;
        try {
            brightnessObserver = new android.database.ContentObserver(uiHandler) {
                @Override public void onChange(boolean selfChange) {
                    onSystemBrightnessChanged();
                }
            };
            getContentResolver().registerContentObserver(
                Settings.System.getUriFor(Settings.System.SCREEN_BRIGHTNESS),
                false, brightnessObserver
            );
        } catch (Throwable t) {
            brightnessObserver = null;
            Log.w(TriggerGate.TAG, "nonroot brightness observer unavailable: " + t);
        }
    }

    private void unregisterBrightnessObserver() {
        if (brightnessObserver != null) {
            try { getContentResolver().unregisterContentObserver(brightnessObserver); } catch (Throwable ignored) {}
            brightnessObserver = null;
        }
    }

    private void onSystemBrightnessChanged() {
        if (!isLocked() || !isScreenOn() || bouncerShown || blockedByNonFp) return;
        int mode = currentDetectionMode();
        if (DetectionMode.enableFodWindowDetection(mode)) {
            long now = SystemClock.uptimeMillis();
            if (now - lastFodScanMs >= 70L) {
                lastFodScanMs = now;
                scanFodWindows("brightness-changed");
            }
        }
        try {
            int br = Settings.System.getInt(getContentResolver(), Settings.System.SCREEN_BRIGHTNESS, -1);
            long now = SystemClock.uptimeMillis();
            boolean hbmEnabled = DetectionMode.enableOpticalHbmDetection(mode, isOpticalScanner());
            boolean hit = hbmEnabled && opticalHbm.onBrightnessChanged(br, now, DetectionMode.isAggressiveHbm(mode));
            if (br != lastDiagBrightness || hit) {
                lastDiagBrightness = br;
                diagBuffer.recordHbmReading(now, "brightness",
                    "val=" + br + " enabled=" + hbmEnabled + " (" + opticalHbm.lastReason() + ")", hit);
            }
            if (hit) {
                onOpticalHbmSignal("optical-hbm-brightness");
            }
        } catch (Throwable ignored) {}
    }

    private void onOpticalHbmSignal(String source) {
        long now = SystemClock.uptimeMillis();
        Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " mode=" + currentDetectionMode()
            + " " + source + " : " + opticalHbm.lastReason()
            + " locked=" + isLocked() + " bouncer=" + bouncerShown);
        if (!isLocked() || !isScreenOn() || bouncerShown || blockedByNonFp) return;
        blockedByNonFp = false;
        scannerTouched = true;
        lastTouchMs = now;
        unlockSrc.onScannerTouch(now);
        onScannerFingerDown();
        onLockscreenTouch(source);
    }

    private void logGate(String source, boolean start) {
        String msg = source + " decision=" + (start ? "START" : "CONTINUE")
            + " | " + triggerGate.lastDecision() + " running=" + (dropView != null && dropView.isRunning());
        Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " " + msg);
        diagBuffer.recordEvent(SystemClock.uptimeMillis(), "GATE", msg);
    }

    private final Runnable iconVisibilityTick = new Runnable() {
        @Override public void run() {
            applyIconVisibility();
        }
    };

    private void scheduleIconVisibilityTick() {
        uiHandler.removeCallbacks(iconVisibilityTick);
        long d = iconCtl.nextCheckDelay(SystemClock.uptimeMillis());
        if (d >= 0L) uiHandler.postDelayed(iconVisibilityTick, Math.max(16L, d + 5L));
    }

    /** Shows or hides (without unmounting) the icon according to the visibility state machine. */
    private void applyIconVisibility() {
        long now = SystemClock.uptimeMillis();
        iconCtl.onKeyguardLocked(isLocked(), now);
        boolean visible = iconCtl.isVisible(now);
        if (iconOverlayView != null && iconOverlayAttached) {
            if (visible) {
                if (iconHiddenByTouch || iconOverlayView.getVisibility() != View.VISIBLE) {
                    iconHiddenByTouch = false;
                    iconOverlayView.resetIdleIcon();
                    iconOverlayView.animate().cancel();
                    iconOverlayView.setVisibility(View.VISIBLE);
                    iconOverlayView.setAlpha(1f);
                    if (iconSurface != null) {
                        iconSurface.setAlpha(1f);
                        iconSurface.setVisible(true);
                        iconSurface.requestRender();
                    }
                }
            } else if (!iconHiddenByTouch) {
                iconHiddenByTouch = true;
                iconOverlayView.animate().cancel();
                iconOverlayView.setAlpha(0f);
                iconOverlayView.setVisibility(View.INVISIBLE);
                if (iconSurface != null) {
                    iconSurface.setAlpha(0f);
                    iconSurface.setVisible(false);
                }
            }
        } else if (visible && isLocked() && isScreenOn() && !blockedByNonFp) {
            syncIconOverlay();
        }
        scheduleIconVisibilityTick();
    }

    private void onScannerFingerDown() {
        iconCtl.onFingerDown(SystemClock.uptimeMillis());
        applyIconVisibility();
    }

    /** Non-root has no finger-up event: treat the failed-attempt message / timeout as release. */
    private void onScannerAttemptFailed() {
        triggerGate.onFingerUp("a11y-failed-attempt", SystemClock.uptimeMillis());
        iconCtl.onAuthFailed(SystemClock.uptimeMillis());
        unlockSrc.onAuthFailed(SystemClock.uptimeMillis());
        // Check shortly after: restore only if still locked and the bouncer is not shown.
        uiHandler.postDelayed(() -> {
            if (!isLocked()) iconCtl.onAuthSucceeded(SystemClock.uptimeMillis());
            applyIconVisibility();
        }, 220L);
        applyIconVisibility();
    }

    private boolean scanBouncerTree(android.view.accessibility.AccessibilityNodeInfo node, int depth, int[] budget) {
        if (node == null || depth > 14 || budget[0]-- <= 0) return false;
        try {
            String id = node.getViewIdResourceName();
            String cls = node.getClassName() == null ? null : node.getClassName().toString();
            String txt = node.getText() == null ? null : node.getText().toString();
            String desc = node.getContentDescription() == null ? null : node.getContentDescription().toString();
            if (node.isVisibleToUser() && BouncerDetector.matchesBouncer(id, cls, txt, desc)) return true;
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                android.view.accessibility.AccessibilityNodeInfo ch = node.getChild(i);
                if (ch == null) continue;
                boolean found = scanBouncerTree(ch, depth + 1, budget);
                try { ch.recycle(); } catch (Throwable ignored) {}
                if (found) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private boolean detectBouncerInWindows() {
        int[] budget = new int[]{400};
        try {
            java.util.List<android.view.accessibility.AccessibilityWindowInfo> wins = getWindows();
            if (wins != null) {
                for (android.view.accessibility.AccessibilityWindowInfo w : wins) {
                    if (w == null) continue;
                    android.view.accessibility.AccessibilityNodeInfo root = w.getRoot();
                    if (root == null) continue;
                    CharSequence pkg = root.getPackageName();
                    boolean sys = BouncerDetector.isSystemUiPackage(pkg == null ? "" : pkg.toString());
                    boolean found = sys && scanBouncerTree(root, 0, budget);
                    try { root.recycle(); } catch (Throwable ignored) {}
                    if (found) return true;
                }
                if (wins.size() > 0) return false;
            }
        } catch (Throwable ignored) {}
        try {
            return scanBouncerTree(getRootInActiveWindow(), 0, budget);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private void updateBouncerState(AccessibilityEvent event) {
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) return;
        String pkg = event.getPackageName() == null ? "" : event.getPackageName().toString();
        if (!BouncerDetector.isSystemUiPackage(pkg)) return;
        if (!isLocked()) {
            setBouncerShown(false);
            return;
        }
        long now = SystemClock.uptimeMillis();
        String cls = event.getClassName() == null ? null : event.getClassName().toString();
        String desc = event.getContentDescription() == null ? null : event.getContentDescription().toString();
        String txt = eventText(event);
        if (BouncerDetector.matchesBouncer(null, cls, txt, desc)) {
            setBouncerShown(true);
            lastBouncerScanMs = now;
            return;
        }
        if (now - lastBouncerScanMs < 120L) return;
        lastBouncerScanMs = now;
        setBouncerShown(detectBouncerInWindows());
    }

    private void setBouncerShown(boolean shown) {
        if (shown == bouncerShown) return;
        bouncerShown = shown;
        Log.i(LOG_TAG, "bouncer " + (shown ? "shown" : "hidden"));
        iconCtl.onBouncerShown(shown, SystemClock.uptimeMillis());
        if (shown) unlockSrc.onBouncerShown(SystemClock.uptimeMillis());
        applyIconVisibility();
    }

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

    private final Runnable animWatchdogRunnable = new Runnable() {
        @Override
        public void run() {
            if (!animActive || dropView == null) return;
            long now = SystemClock.uptimeMillis();
            long frames = dropView.getFrameCount();
            if (animSurface != null) {
                frames = Math.max(frames, animSurface.getRenderedFrames());
            }
            if (frames > watchdogLastFrameCount) {
                watchdogLastFrameCount = frames;
                watchdogLastAdvanceMs = now;
            }
            boolean stalled = OverlayRenderMode.isFrameStalled(watchdogLastAdvanceMs, now);
            boolean timedOut = animAttachedUptimeMs > 0L && (now - animAttachedUptimeMs) > animHardTimeoutMs;
            if (stalled || timedOut) {
                String why = stalled ? "watchdog-stalled" : "watchdog-timeout";
                boolean wasDisplayOverlay = (animSurface != null);
                if (wasDisplayOverlay && stalled) {
                    displayOverlayFallbackActive = true;
                }
                String detail = why + " frames=" + frames
                    + " stallMs=" + (now - watchdogLastAdvanceMs)
                    + " elapsedMs=" + (now - animAttachedUptimeMs)
                    + " displayOverlay=" + wasDisplayOverlay;
                Log.w(LOG_TAG, "animWatchdog removing overlay: " + detail);
                diagBuffer.recordEvent(now, "WATCHDOG", detail);
                flushDiagnostics();
                destroyOverlay(why);
                return;
            }
            uiHandler.postDelayed(this, 200L);
        }
    };

    private void startAnimWatchdog(long estimatedAnimMs) {
        long now = SystemClock.uptimeMillis();
        animAttachedUptimeMs = now;
        animHardTimeoutMs = OverlayRenderMode.computeHardTimeoutMs(estimatedAnimMs);
        watchdogLastFrameCount = dropView != null ? dropView.getFrameCount() : 0L;
        watchdogLastAdvanceMs = now;
        uiHandler.removeCallbacks(animWatchdogRunnable);
        uiHandler.postDelayed(animWatchdogRunnable, 200L);
    }

    private final Runnable recheckIconOverlayRunnable = () -> {
        if (isLocked() && !blockedByNonFp) {
            if (iconOverlayView == null || !iconOverlayAttached || !iconOverlayView.isAttachedToWindow()) {
                Log.i(LOG_TAG, "iconOverlay watchdog: re-mounting missing lockscreen icon");
                syncIconOverlay();
            }
        }
    };

    private void scheduleIconOverlayWatchdog() {
        uiHandler.removeCallbacks(recheckIconOverlayRunnable);
        uiHandler.postDelayed(recheckIconOverlayRunnable, 250L);
        uiHandler.postDelayed(recheckIconOverlayRunnable, 500L);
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
            boolean awake = state == Display.STATE_ON || state == Display.STATE_ON_SUSPEND;
            boolean doze = state == Display.STATE_DOZE || state == Display.STATE_DOZE_SUSPEND;
            if ((wasOffOrDoze && awake) || (lastDisplayStateWasOff && doze)) {
                if (prevLocked && !isLocked() && !unlockHandled && !blockedByNonFp) {
                    Log.i(LOG_TAG, "DisplayListener: instant AOD/Doze -> STATE_ON unlock detected");
                    onUnlocked();
                } else if (isLocked()) {
                    // Earliest wake signal: make sure the custom icon is attached and fully visible
                    // before the panel lights up, without any fade-in.
                    preShowIconOnWake();
                    if (awake && !animActive) mountTouchWatcher();
                }
            } else if (awake && isLocked() && !bouncerShown && !blockedByNonFp) {
                int mode = currentDetectionMode();
                long now = SystemClock.uptimeMillis();
                if (DetectionMode.enableFodWindowDetection(mode) && now - lastFodScanMs >= 70L) {
                    lastFodScanMs = now;
                    scanFodWindows("display-changed");
                }
                {
                    float rr = 0f;
                    float hdr = 0f;
                    try { rr = d.getRefreshRate(); } catch (Throwable ignored) {}
                    if (Build.VERSION.SDK_INT >= 34) {
                        try { hdr = d.getHdrSdrRatio(); } catch (Throwable ignored) {}
                    }
                    boolean hbmEnabled = DetectionMode.enableOpticalHbmDetection(mode, isOpticalScanner());
                    boolean hit = hbmEnabled && opticalHbm.onDisplayChanged(rr, hdr, now, DetectionMode.isAggressiveHbm(mode));
                    boolean changed = Math.abs(rr - lastDiagRr) > 0.5f || Math.abs(hdr - lastDiagHdr) > 0.05f;
                    if (changed || hit) {
                        lastDiagRr = rr;
                        lastDiagHdr = hdr;
                        diagBuffer.recordHbmReading(now, "display",
                            String.format(Locale.US, "rr=%.1f hdr=%.2f enabled=%s", rr, hdr, hbmEnabled), hit);
                    }
                    if (hit) {
                        onOpticalHbmSignal("optical-hbm-display");
                    }
                }
            } else if (state == Display.STATE_OFF || doze) {
                // Keep the custom icon attached and visible while locked, so it is already on
                // screen when the display wakes (no stock-icon flash).
                keepIconWhileScreenOff();
            }
            lastDisplayStateWasOff = state == Display.STATE_OFF || state == Display.STATE_DOZE_SUSPEND;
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
                        Log.i(LOG_TAG, "ACTION_SCREEN_ON: instant AOD/ultrasonic unlock detected");
                        onUnlocked();
                        syncWallpaper();
                        break;
                    }

                    resetState(lockedNow);
                    fodTracker.onScreenOn();
                    opticalHbm.onScreenOn(now);
                    if (lockedNow) {
                        diagBuffer.onSessionStart(now);
                        lastNodeDumpMs = 0L;
                        lastDiagBrightness = Integer.MIN_VALUE;
                        lastDiagRr = -1f;
                        lastDiagHdr = -1f;
                    }
                    if (prevLocked) {
                        preShowIconOnWake();
                        mountTouchWatcher();
                        if (recentAodTouch) {
                            scannerTouched = true;
                            lastTouchMs = prevTouchTime;
                            onLockscreenTouch("screen-on-replay");
                        } else {
                            syncIconOverlay();
                            scheduleIconOverlayWatchdog();
                        }
                    } else {
                        unmountTouchWatcher();
                        unmountIconOverlay();
                        destroyOverlay("screen-on-unlocked");
                    }
                    syncWallpaper();
                    break;
                }
                case Intent.ACTION_SCREEN_OFF:
                    flushDiagnostics();
                    triggerGate.reset();
                    unlockSrc.onLockSessionStart();
                    fodTracker.onScreenOn();
                    opticalHbm.reset();
                    resetState(true);
                    uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
                    unmountTouchWatcher();
                    unmountTouchArea("screen-off");
                    destroyOverlay("screen-off");
                    keepIconWhileScreenOff();
                    break;
                case Intent.ACTION_USER_PRESENT:
                    onUnlocked();
                    break;
                case ACTION_REFRESH_STATE:
                    displayOverlayFallbackActive = false;
                    registerPrefsListener();
        registerBrightnessObserver();
                    loadWallpaperFromDisk();
                    syncWallpaper();
                    if (isLocked()) {
                        mountTouchWatcher();
                        syncIconOverlay();
                        scheduleIconOverlayWatchdog();
                    }
                    break;
                case Intent.ACTION_USER_UNLOCKED:
                    Log.i(LOG_TAG, "ACTION_USER_UNLOCKED: reloading prefs, wallpaper & overlays");
                    registerPrefsListener();
                    loadWallpaperFromDisk();
                    syncWallpaper();
                    syncIconOverlay();
                    break;
            }
        }
    };

    private void resetState(boolean locked) {
        hyperObfFilter.reset();
        hyperObfAnimPending = false;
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
        filter.addAction(ACTION_REFRESH_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            registerReceiver(receiver, filter);
        }

        uiHandler.removeCallbacks(wallpaperSyncRunnable);
        uiHandler.postDelayed(wallpaperSyncRunnable, WALLPAPER_SYNC_MS);

        compatProfile = DeviceCompatProfile.resolve(this);
        compatProfile.log();
        Log.i(LOG_TAG, "service connected: non-root edition"
            + " unlockFallback=" + PrefsHelper.getPrefs(this).getBoolean(PREF_UNLOCK_FALLBACK, true));

        registerPrefsListener();

        resetState(isLocked());
        if (prevLocked) {
            mountTouchWatcher();
        }
        syncIconOverlay();
    }

    private void registerPrefsListener() {
        try {
            SharedPreferences sp = PrefsHelper.getPrefs(this);
            if (prefListener != null) {
                try { sp.unregisterOnSharedPreferenceChangeListener(prefListener); } catch (Throwable ignored) {}
            }
            prefListener = (sharedPreferences, key) -> {
                if (DeviceCompatProfile.PREF_ROM_OVERRIDE.equals(key)) {
                    uiHandler.post(() -> {
                        compatProfile = DeviceCompatProfile.resolve(TouchDetectorOverlayService.this);
                        compatProfile.log();
                    });
                } else if ("icon_type".equals(key) || "icon_preset_id".equals(key) || "custom_symbol".equals(key)
                    || "pos_x".equals(key) || "pos_y".equals(key) || "icon_size".equals(key)
                    || "icon_crop_scale".equals(key) || "icon_crop_dx".equals(key)
                    || "icon_crop_dy".equals(key) || "icon_updated_ms".equals(key)
                    || PrefsHelper.PREF_RENDER_MODE.equals(key)) {
                    uiHandler.post(() -> {
                        unmountIconOverlay();
                        syncIconOverlay();
                    });
                }
                if (PrefsHelper.PREF_DETECTION_MODE.equals(key) || TouchAreaSpec.PREF_X.equals(key)
                    || TouchAreaSpec.PREF_Y.equals(key) || TouchAreaSpec.PREF_SIZE.equals(key)
                    || "pos_x".equals(key) || "pos_y".equals(key)) {
                    uiHandler.post(() -> {
                        unmountTouchArea("prefs-changed");
                        syncTouchArea();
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

    /** Fixed physical scanner radius; independent of animation and custom icon sizes. */
    static float computeScannerHitRadiusPx(float density) {
        if (!(density > 0f)) density = 2.625f;
        return Math.max(72f, Math.min(145f, 34f * density));
    }

    private boolean isPointNearScanner(float x, float y) {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int cx = sp.getInt("pos_x", 540);
        int cy = sp.getInt("pos_y", 1750);
        float radius = computeScannerHitRadiusPx(getResources().getDisplayMetrics().density);
        return Math.hypot(x - cx, y - cy) <= radius;
    }

    /**
     * Android 14-16 / One UI often obfuscates ACTION_OUTSIDE coordinates to (0,0) or clamps
     * them to the 1x1 watcher window bounds (<= 1, <= 1).
     */
    static boolean isObfuscatedOutsideCoord(float x, float y) {
        return x <= 1f && y <= 1f;
    }

    /**
     * Pure decision for an outside / watcher touch.
     * Obfuscated (0,0) coordinates carry no position. On most ROMs they are still accepted as a
     * scanner touch (legacy behaviour). On HyperOS / MIUI they are ignored: there they are produced
     * by every touch on the SystemUI lockscreen, while touches on the scanner itself are swallowed
     * by the MIUI FOD window, so accepting them made "touch anywhere" start the animation.
     */
    static boolean outsideTouchCountsAsScanner(float x, float y, boolean nearScanner, boolean hyperOs) {
        return outsideTouchCountsAsScanner(x, y, nearScanner, hyperOs, DetectionMode.AUTO);
    }

    static boolean outsideTouchCountsAsScanner(float x, float y, boolean nearScanner, boolean hyperOs, int detectionMode) {
        if (isObfuscatedOutsideCoord(x, y)) {
            return DetectionMode.acceptObfuscatedOutsideTouch(detectionMode, hyperOs);
        }
        return DetectionMode.acceptExactOutsideTouch(detectionMode) && nearScanner;
    }

    private static String motionActionName(int action) {
        switch (action) {
            case MotionEvent.ACTION_DOWN: return "DOWN";
            case MotionEvent.ACTION_UP: return "UP";
            case MotionEvent.ACTION_OUTSIDE: return "OUTSIDE";
            case MotionEvent.ACTION_CANCEL: return "CANCEL";
            default: return "ACT_" + action;
        }
    }

    /** v2.9.4: mode-aware decision; on HyperOS Auto accepts obfuscated (0,0). */
    static boolean outsideTouchCountsAsScannerV294(float x, float y, boolean nearScanner, boolean hyperOs, int detectionMode) {
        if (isObfuscatedOutsideCoord(x, y)) {
            return DetectionMode.acceptObfuscatedOutsideTouchV294(detectionMode);
        }
        return DetectionMode.acceptExactOutsideTouch(detectionMode) && nearScanner;
    }

    private boolean heuristicsEnabled() {
        try {
            return PrefsHelper.getPrefs(this).getBoolean(PREF_HYPEROS_HEURISTICS, true);
        } catch (Throwable t) {
            return true;
        }
    }

    private boolean isDisplayFullyOn() {
        try {
            Display d = displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
            if (d == null) return isScreenOn();
            int st = d.getState();
            return st == Display.STATE_ON || st == Display.STATE_ON_SUSPEND;
        } catch (Throwable t) {
            return isScreenOn();
        }
    }

    private boolean displayOverlayPathActiveForDetection() {
        return Build.VERSION.SDK_INT >= 34 && !displayOverlayFallbackActive
            && OverlayRenderMode.shouldUseDisplayOverlay(currentRenderMode(), isHyperOs(), Build.VERSION.SDK_INT);
    }

    private boolean isNearScanner(MotionEvent ev) {
        float x = (ev.getRawX() != 0f) ? ev.getRawX() : ev.getX();
        float y = (ev.getRawY() != 0f) ? ev.getRawY() : ev.getY();
        boolean obf = isObfuscatedOutsideCoord(x, y);
        boolean near = !obf && isPointNearScanner(x, y);
        boolean hyper = profile().hyperOsFodHandling();
        int mode = currentDetectionMode();
        boolean counts = outsideTouchCountsAsScannerV294(x, y, near, hyper, mode);
        long now = SystemClock.uptimeMillis();
        String reason;
        lastWatcherTouchWasHyperObf = false;
        if (mode == DetectionMode.UNLOCK_ONLY) {
            reason = "mode=unlock-only";
        } else if (mode == DetectionMode.TOUCH_AREA) {
            counts = false;
            reason = "mode=touch-area(watcher-ignored)";
        } else if (obf) {
            if (hyper && counts) {
                // HyperOS Auto / Any: (0,0) is how scanner presses arrive. Apply best-effort filters in Auto.
                boolean heur = mode == DetectionMode.AUTO && heuristicsEnabled();
                HyperOsObfTouchFilter.Verdict v = hyperObfFilter.evaluate(now, heur, isLocked(),
                    isScreenOn() && isDisplayFullyOn(), bouncerShown);
                counts = v.accept;
                reason = v.reason;
                if (counts) {
                    lastWatcherTouchWasHyperObf = true;
                    if (mode != DetectionMode.AUTO) reason = "obf-hyperos-accepted(mode=any)";
                    else if (!heur) reason = "obf-hyperos-accepted-heuristics-off";
                    reason += displayOverlayPathActiveForDetection()
                        ? " render=display-overlay" : " render=no-display-overlay(accepted-anyway)";
                }
            } else if (counts) {
                reason = "obf-accepted";
            } else {
                reason = hyper ? "obf-hyperos-ignored(mode=" + DetectionMode.shortName(mode, false) + ")" : "obf-strict-ignored";
            }
        } else {
            reason = near ? (counts ? "near-scanner" : "mode-ignores-touch") : "outside-scanner-zone";
        }
        diagBuffer.recordWatcherTouch(now, motionActionName(ev.getActionMasked()), x, y, counts, reason);
        Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " mode=" + mode
            + " watcher-touch at (" + x + "," + y + ")"
            + " obfuscated=" + obf + " nearScanner=" + near + " -> " + (counts ? "ACCEPT" : "IGNORE")
            + " (" + reason + ")");
        return counts;
    }


    private static String safeCs(CharSequence cs) { return cs == null ? "" : cs.toString(); }

    private String eventTextSafe(AccessibilityEvent event) {
        try {
            StringBuilder sb = new StringBuilder();
            if (event.getText() != null) for (CharSequence c : event.getText()) if (c != null) sb.append(c).append(' ');
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private void handleHyperOsHeuristicEvent(AccessibilityEvent event) {
        long now = SystemClock.uptimeMillis();
        String pkg = safeCs(event.getPackageName());
        String cancel = hyperObfFilter.onA11yEvent(now, pkg, event.getEventType(), safeCs(event.getClassName()),
            safeCs(event.getContentDescription()), eventTextSafe(event), isLocked(), getPackageName());
        if (cancel != null) cancelHyperObfAnimation(cancel);
    }

    private void cancelHyperObfAnimation(String reason) {
        boolean startedNew = hyperObfFilter.pendingStartedNewAnimation();
        hyperObfFilter.disarmCancelWatch();
        long now = SystemClock.uptimeMillis();
        if (!isLocked()) return;
        if (!hyperObfAnimPending || !animActive || hyperObfAnimGen != animGen) {
            diagBuffer.recordEvent(now, "CANCEL", "skip reason=" + reason + " (touch did not start a new animation)");
            flushDiagnostics();
            return;
        }
        hyperObfAnimPending = false;
        diagBuffer.recordCancel(now, reason);
        Log.i(TriggerGate.TAG, "nonroot hyperos obf-touch cancel reason=" + reason);
        final long gen = animGen;
        final LiquidDropView v = dropView;
        final DisplayOverlaySurface surf = animSurface;
        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
        final int steps = 6;
        for (int i = 1; i <= steps; i++) {
            final float a = 1f - (float) i / steps;
            final boolean last = i == steps;
            uiHandler.postDelayed(() -> {
                if (gen != animGen) return;
                if (surf != null) surf.setAlpha(a);
                if (v != null && surf == null) v.setAlpha(a);
                if (last && gen == animGen) {
                    destroyOverlay("hyperos-obf-cancel:" + reason);
                    scannerTouched = false;
                    triggerGate.onFingerUp("hyperos-obf-cancel", SystemClock.uptimeMillis());
                    iconCtl.onAuthFailed(SystemClock.uptimeMillis());
                    applyIconVisibility();
                }
            }, HyperOsObfTouchFilter.CANCEL_FADE_MS * i / steps);
        }
        flushDiagnostics();
    }

    // ------------------------------------------------------------------ Touch area mode

    private void maybeDumpScannerZoneNodes(String why) {
        if (!isLocked() || !isScreenOn()) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastNodeDumpMs < 450L) return;
        lastNodeDumpMs = now;
        try {
            List<android.view.accessibility.AccessibilityWindowInfo> windows = getWindows();
            if (windows == null || windows.isEmpty()) return;
            SharedPreferences sp = PrefsHelper.getPrefs(this);
            int cx = sp.getInt("pos_x", 540);
            int cy = sp.getInt("pos_y", 1750);
            int[] screen = getScreenSize();
            List<String> matches = new java.util.ArrayList<>();
            int[] budget = new int[]{120};
            for (android.view.accessibility.AccessibilityWindowInfo w : windows) {
                if (w == null) continue;
                android.view.accessibility.AccessibilityNodeInfo root = null;
                try {
                    root = w.getRoot();
                    if (root == null) continue;
                    CharSequence pkgCs = root.getPackageName();
                    String pkg = pkgCs != null ? pkgCs.toString() : "";
                    if (!FodWindowMatcher.isFodHostPackage(pkg)) continue;
                    collectScannerBandNodes(root, 0, budget, cx, cy, screen[0], screen[1], matches);
                } catch (Throwable ignored) {
                } finally {
                    if (root != null) {
                        try { root.recycle(); } catch (Throwable ignored) {}
                    }
                }
                if (matches.size() >= LockscreenDiagnosticsBuffer.MAX_NODES_PER_DUMP || budget[0] <= 0) break;
            }
            diagBuffer.recordScannerNodeDump(now, why, matches);
        } catch (Throwable ignored) {}
    }

    private void collectScannerBandNodes(android.view.accessibility.AccessibilityNodeInfo node,
                                         int depth, int[] budget, int cx, int cy,
                                         int screenW, int screenH, List<String> out) {
        if (node == null || depth > 10 || budget[0] <= 0 || out.size() >= LockscreenDiagnosticsBuffer.MAX_NODES_PER_DUMP) {
            return;
        }
        budget[0]--;
        Rect b = new Rect();
        node.getBoundsInScreen(b);
        String id = node.getViewIdResourceName();
        boolean fpId = FodWindowMatcher.isKeyguardFingerprintNodeId(id);
        boolean inBand = FodWindowMatcher.overlapsScannerBandForDiag(b.left, b.top, b.right, b.bottom, cx, cy, screenW, screenH);
        if (fpId || inBand) {
            String cls = node.getClassName() != null ? node.getClassName().toString() : "";
            int dot = cls.lastIndexOf('.');
            if (dot >= 0 && dot + 1 < cls.length()) cls = cls.substring(dot + 1);
            String txt = node.getText() != null ? node.getText().toString().replace('\n', ' ') : "";
            if (txt.length() > 36) txt = txt.substring(0, 36) + "...";
            String desc = node.getContentDescription() != null ? node.getContentDescription().toString().replace('\n', ' ') : "";
            if (desc.length() > 36) desc = desc.substring(0, 36) + "...";
            StringBuilder line = new StringBuilder();
            line.append(cls);
            if (id != null && !id.isEmpty()) line.append(" id=").append(id);
            if (!txt.isEmpty()) line.append(" txt=\"").append(txt).append("\"");
            if (!desc.isEmpty()) line.append(" desc=\"").append(desc).append("\"");
            line.append(" [").append(b.left).append(",").append(b.top)
                .append("-").append(b.right).append(",").append(b.bottom).append("]")
                .append(" vis=").append(node.isVisibleToUser());
            out.add(line.toString());
        }
        int childCount = node.getChildCount();
        for (int i = 0; i < childCount && budget[0] > 0 && out.size() < LockscreenDiagnosticsBuffer.MAX_NODES_PER_DUMP; i++) {
            android.view.accessibility.AccessibilityNodeInfo child = null;
            try {
                child = node.getChild(i);
                if (child != null) {
                    collectScannerBandNodes(child, depth + 1, budget, cx, cy, screenW, screenH, out);
                }
            } catch (Throwable ignored) {
            } finally {
                if (child != null) {
                    try { child.recycle(); } catch (Throwable ignored) {}
                }
            }
        }
    }

    // ---------------------------------------------------------------- HyperOS FOD window detection

    private final FodTouchTracker fodTracker = new FodTouchTracker();
    private long lastFodScanMs = 0L;
    private long lastFodLogMs = 0L;
    private String lastFodWindowsLog = "";

    private static String windowKey(android.view.accessibility.AccessibilityWindowInfo w, String title) {
        Rect b = new Rect();
        try { w.getBoundsInScreen(b); } catch (Throwable ignored) {}
        return (title == null ? "" : title) + "@" + b.width() + "x" + b.height();
    }

    /** Cheap scan of interactive windows for FOD/UDFPS windows AND unnamed overlays over the scanner. */
    private void scanFodWindows(String why) {
        java.util.Set<String> icons = new java.util.HashSet<>();
        java.util.Set<String> anims = new java.util.HashSet<>();
        java.util.Set<String> overlays = new java.util.HashSet<>();
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int cx = sp.getInt("pos_x", 540);
        int cy = sp.getInt("pos_y", 1750);
        float hitRadius = computeScannerHitRadiusPx(getResources().getDisplayMetrics().density);
        int[] screen = getScreenSize();
        int sw = screen[0];
        int sh = screen[1];
        StringBuilder dbg = new StringBuilder();
        StringBuilder aboveDbg = new StringBuilder();
        java.util.List<LockscreenDiagnosticsBuffer.WindowSnap> diagSnaps = new java.util.ArrayList<>();
        int ourMaxLayer = -1;
        boolean hasAboveOurs = false;
        try {
            java.util.List<android.view.accessibility.AccessibilityWindowInfo> wins = getWindows();
            if (wins == null) return;
            for (android.view.accessibility.AccessibilityWindowInfo w : wins) {
                if (w == null) continue;
                android.view.accessibility.AccessibilityNodeInfo r = null;
                try {
                    r = w.getRoot();
                    if (r != null && getPackageName().equals(
                        r.getPackageName() == null ? "" : r.getPackageName().toString())) {
                        int l = w.getLayer();
                        if (l > ourMaxLayer) ourMaxLayer = l;
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (r != null) { try { r.recycle(); } catch (Throwable ignored) {} }
                }
            }
            int[] budget = new int[]{60};
            Rect wb = new Rect();
            for (android.view.accessibility.AccessibilityWindowInfo w : wins) {
                if (w == null) continue;
                String title = null;
                try {
                    CharSequence t = w.getTitle();
                    title = t == null ? null : t.toString();
                } catch (Throwable ignored) {}
                int winLayer = -1;
                int winType = -1;
                try { winLayer = w.getLayer(); } catch (Throwable ignored) {}
                try { winType = w.getType(); } catch (Throwable ignored) {}
                String pkg = "";
                String rootCls = null;
                String rootId = null;
                android.view.accessibility.AccessibilityNodeInfo root = null;
                try { root = w.getRoot(); } catch (Throwable ignored) {}
                if (root != null) {
                    pkg = root.getPackageName() == null ? "" : root.getPackageName().toString();
                    rootCls = root.getClassName() == null ? null : root.getClassName().toString();
                    rootId = root.getViewIdResourceName();
                }
                wb.setEmpty();
                try { w.getBoundsInScreen(wb); } catch (Throwable ignored) {}
                boolean own = getPackageName().equals(pkg);
                boolean aboveOurs = LockscreenDiagnosticsBuffer.isWindowAboveOurs(winLayer, ourMaxLayer, own);
                if (own) {
                    diagSnaps.add(new LockscreenDiagnosticsBuffer.WindowSnap(
                        title, pkg, winType, winLayer, wb.left, wb.top, wb.right, wb.bottom,
                        true, false, "OURS"));
                    if (root != null) { try { root.recycle(); } catch (Throwable ignored) {} }
                    continue;
                }
                FodWindowMatcher.Kind kind = FodWindowMatcher.Kind.NONE;
                boolean scannerOverlay = false;
                if (FodWindowMatcher.isFodHostPackage(pkg)) {
                    kind = FodWindowMatcher.classify(title, rootId, rootCls, null);
                    if (kind == FodWindowMatcher.Kind.NONE && root != null) {
                        kind = scanFodChildren(root, 0, budget);
                    }
                    if (kind == FodWindowMatcher.Kind.NONE
                        && !FodWindowMatcher.isExcludedOverlayTitle(title)
                        && FodWindowMatcher.overlapsScannerZone(wb.left, wb.top, wb.right, wb.bottom,
                            cx, cy, hitRadius, sw, sh)) {
                        scannerOverlay = true;
                    }
                }
                if (kind == FodWindowMatcher.Kind.NONE && !scannerOverlay && aboveOurs
                    && winType == android.view.accessibility.AccessibilityWindowInfo.TYPE_SYSTEM
                    && !FodWindowMatcher.isExcludedOverlayTitle(title)
                    && FodWindowMatcher.overlapsScannerZone(wb.left, wb.top, wb.right, wb.bottom,
                        cx, cy, hitRadius, sw, sh)) {
                    scannerOverlay = true;
                }
                String tag = scannerOverlay ? "SCAN_OVL" : kind.name();
                diagSnaps.add(new LockscreenDiagnosticsBuffer.WindowSnap(
                    title, pkg, winType, winLayer, wb.left, wb.top, wb.right, wb.bottom,
                    false, aboveOurs, tag));
                if (aboveOurs) {
                    hasAboveOurs = true;
                    if (aboveDbg.length() < 400) {
                        aboveDbg.append("[L").append(winLayer).append('|')
                            .append(LockscreenDiagnosticsBuffer.windowTypeName(winType)).append('|')
                            .append(title).append('|').append(pkg).append('|')
                            .append(wb.width()).append('x').append(wb.height()).append(']');
                    }
                }
                if (dbg.length() < 600) {
                    dbg.append("[L").append(winLayer).append('|').append(title).append('|').append(pkg)
                        .append('|').append(wb.width()).append('x').append(wb.height()).append('|')
                        .append(tag).append(']');
                }
                if (kind != FodWindowMatcher.Kind.NONE) {
                    String key = windowKey(w, title != null ? title : (rootId != null ? rootId : rootCls));
                    if (kind == FodWindowMatcher.Kind.ANIM) anims.add(key); else icons.add(key);
                } else if (scannerOverlay) {
                    String key = windowKey(w, title != null ? title : (pkg.isEmpty() ? "overlay" : pkg));
                    overlays.add(key);
                }
                if (root != null) {
                    try { root.recycle(); } catch (Throwable ignored) {}
                }
            }
        } catch (Throwable t) {
            Log.w(TriggerGate.TAG, "nonroot fod-scan failed: " + t);
            return;
        }
        long now = SystemClock.uptimeMillis();
        String snapshot = dbg.toString();
        boolean snapshotChanged = !snapshot.equals(lastFodWindowsLog);
        if (snapshotChanged || now - lastFodLogMs > 5_000L) {
            lastFodWindowsLog = snapshot;
            lastFodLogMs = now;
            Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " mode=" + currentDetectionMode()
                + " render=" + diagBuffer.activeRenderPath() + " ourLayer=" + ourMaxLayer
                + " fod-scan(" + why + ") windows=" + snapshot);
            if (hasAboveOurs) {
                Log.i(TriggerGate.TAG, "nonroot windows-above-ours(" + why + "): " + aboveDbg);
            }
            diagBuffer.recordWindowSnapshot(now, why, ourMaxLayer, diagSnaps);
        }
        boolean fingerAlreadyDown = iconCtl.isFingerDown();
        FodTouchTracker.Signal sig = fodTracker.onSnapshot(icons, anims, overlays, now, fingerAlreadyDown);
        if (sig != FodTouchTracker.Signal.NONE) {
            reElevateOverlaysIfNeeded(now, "fod-" + sig);
            onFodFingerSignal(sig);
            flushDiagnostics();
        } else if (hasAboveOurs && snapshotChanged) {
            reElevateOverlaysIfNeeded(now, "above-ours");
            flushDiagnostics();
        }
    }

    private FodWindowMatcher.Kind scanFodChildren(android.view.accessibility.AccessibilityNodeInfo node,
                                                  int depth, int[] budget) {
        if (node == null || depth > 4 || budget[0]-- <= 0) return FodWindowMatcher.Kind.NONE;
        FodWindowMatcher.Kind best = FodWindowMatcher.Kind.NONE;
        try {
            int n = node.getChildCount();
            for (int i = 0; i < n; i++) {
                android.view.accessibility.AccessibilityNodeInfo ch = node.getChild(i);
                if (ch == null) continue;
                FodWindowMatcher.Kind k = FodWindowMatcher.classify(null, ch.getViewIdResourceName(),
                    ch.getClassName() == null ? null : ch.getClassName().toString(),
                    ch.getContentDescription() == null ? null : ch.getContentDescription().toString());
                if (k == FodWindowMatcher.Kind.NONE) k = scanFodChildren(ch, depth + 1, budget);
                try { ch.recycle(); } catch (Throwable ignored) {}
                if (k == FodWindowMatcher.Kind.ANIM) return k;
                if (k == FodWindowMatcher.Kind.ICON) best = k;
            }
        } catch (Throwable ignored) {}
        return best;
    }

    private void maybeScanFodWindows(AccessibilityEvent event) {
        if (!DetectionMode.enableFodWindowDetection(currentDetectionMode())) return;
        int type = event.getEventType();
        if (type != AccessibilityEvent.TYPE_WINDOWS_CHANGED
            && type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            && type != AccessibilityEvent.TYPE_VIEW_HOVER_ENTER
            && type != AccessibilityEvent.TYPE_ANNOUNCEMENT) return;
        String pkg = event.getPackageName() == null ? "" : event.getPackageName().toString();
        if (!FodWindowMatcher.isFodHostPackage(pkg)) return;
        if (!isLocked() || !isScreenOn() || bouncerShown || blockedByNonFp) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastFodScanMs < 70L) return;
        lastFodScanMs = now;
        scanFodWindows(AccessibilityEvent.eventTypeToString(type) + "/" + pkg);
    }

    /** A MIUI/HyperOS FOD window appeared: the finger is on the scanner. */
    private void onFodFingerSignal(FodTouchTracker.Signal sig) {
        long now = SystemClock.uptimeMillis();
        Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " fod-signal " + sig + " : " + fodTracker.lastReason()
            + " locked=" + isLocked() + " bouncer=" + bouncerShown);
        if (!isLocked() || !isScreenOn() || bouncerShown) return;
        blockedByNonFp = false;
        scannerTouched = true;
        lastTouchMs = now;
        unlockSrc.onScannerTouch(now);
        // Hide the custom icon so it does not cover the optical sensor illumination.
        onScannerFingerDown();
        onLockscreenTouch("fod-window");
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

    private TouchAreaSpec currentTouchArea() {
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int cx = sp.contains(TouchAreaSpec.PREF_X) ? sp.getInt(TouchAreaSpec.PREF_X, 540)
            : sp.getInt("pos_x", 540);
        int cy = sp.contains(TouchAreaSpec.PREF_Y) ? sp.getInt(TouchAreaSpec.PREF_Y, 1750)
            : sp.getInt("pos_y", 1750);
        int def = TouchAreaSpec.defaultSize(sp.getInt("icon_size", sp.getInt("size", 260)));
        return new TouchAreaSpec(cx, cy, sp.getInt(TouchAreaSpec.PREF_SIZE, def));
    }

    private void syncTouchArea() {
        long now = SystemClock.uptimeMillis();
        boolean shade = hyperObfFilter.isShadeExpanded(now);
        boolean want = TouchAreaSpec.shouldMount(currentDetectionMode(), isLocked(), isScreenOn(),
            bouncerShown, shade, blockedByNonFp);
        if (!want) {
            unmountTouchArea("not-needed");
            return;
        }
        if (touchAreaAttached && touchAreaView != null) return;
        mountTouchArea();
    }

    private void mountTouchArea() {
        unmountTouchArea("remount");
        final TouchAreaSpec area = currentTouchArea();
        try {
            View v = new View(this);
            v.setOnTouchListener((view, ev) -> {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_DOWN) {
                    float rx = ev.getRawX();
                    float ry = ev.getRawY();
                    long now = SystemClock.uptimeMillis();
                    boolean ok = isLocked() && isScreenOn() && !bouncerShown && !blockedByNonFp;
                    diagBuffer.recordTouchArea(now, rx, ry, area, ok,
                        ok ? "area-down" : "area-down-rejected(locked=" + isLocked() + ",bouncer=" + bouncerShown + ")");
                    if (ok) {
                        scannerTouched = true;
                        lastTouchMs = now;
                        unlockSrc.onScannerTouch(now);
                        uiHandler.post(this::onScannerFingerDown);
                        uiHandler.post(() -> onLockscreenTouch("touch-area"));
                    }
                }
                // Consume the whole gesture so nothing leaks to whatever is underneath.
                return true;
            });
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                area.size, area.size,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE |
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN |
                    WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                PixelFormat.TRANSLUCENT
            );
            params.gravity = Gravity.TOP | Gravity.START;
            params.x = area.left();
            params.y = area.top();
            params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            wm.addView(v, params);
            touchAreaView = v;
            touchAreaAttached = true;
            diagBuffer.recordEvent(SystemClock.uptimeMillis(), "AREA",
                "touch-area mounted at (" + area.cx + "," + area.cy + ") size=" + area.size);
        } catch (Throwable t) {
            touchAreaView = null;
            touchAreaAttached = false;
            diagBuffer.recordEvent(SystemClock.uptimeMillis(), "AREA", "touch-area mount failed: " + t.getMessage());
        }
    }

    private void unmountTouchArea(String why) {
        if (touchAreaView != null) {
            try { wm.removeViewImmediate(touchAreaView); } catch (Throwable ignored) {}
            if (touchAreaAttached) {
                diagBuffer.recordEvent(SystemClock.uptimeMillis(), "AREA", "touch-area unmounted (" + why + ")");
            }
        }
        touchAreaView = null;
        touchAreaAttached = false;
    }

    private void mountTouchWatcher() {
        if (touchWatcher != null || !isLocked() || !isScreenOn()) return;
        try {
            touchWatcher = new View(this);
            touchWatcher.setOnTouchListener((v, ev) -> {
                int action = ev.getActionMasked();
                if (action == MotionEvent.ACTION_OUTSIDE || action == MotionEvent.ACTION_DOWN) {
                    if (!isLocked() || !isScreenOn() || blockedByNonFp) return false;
                    boolean nearOk = isNearScanner(ev);
                    uiHandler.post(() -> maybeDumpScannerZoneNodes("watcher-touch"));
                    if (!nearOk) return false;

                    scannerTouched = true;
                    lastTouchMs = SystemClock.uptimeMillis();
                    unlockSrc.onScannerTouch(lastTouchMs);
                    if (bouncerShown) return false;
                    uiHandler.post(this::onScannerFingerDown);
                    uiHandler.post(() -> onLockscreenTouch(action == MotionEvent.ACTION_OUTSIDE
                        ? "outside-touch" : "watcher-down"));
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

            try {
                wm.addView(touchWatcher, params);
            } catch (Throwable first) {
                if (!Settings.canDrawOverlays(this)) throw first;
                params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                wm.addView(touchWatcher, params);
            }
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
        Display display = displayManager != null ? displayManager.getDisplay(Display.DEFAULT_DISPLAY) : null;
        int displayState = display != null ? display.getState() : Display.STATE_ON;
        boolean displayOff = displayState == Display.STATE_OFF || displayState == Display.STATE_DOZE
            || displayState == Display.STATE_DOZE_SUSPEND;
        if (!isLocked() || blockedByNonFp) {
            unmountIconOverlay();
            return;
        }
        SharedPreferences sp = PrefsHelper.getPrefs(this);
        int renderMode = PrefsHelper.renderMode(sp);
        if (OverlayRenderMode.shouldHideCustomIcon(renderMode)) {
            unmountIconOverlay();
            return;
        }
        int iconType = sp.getInt("icon_type", LiquidDropView.ICON_NONE);
        if (iconType == LiquidDropView.ICON_NONE) {
            unmountIconOverlay();
            return;
        }
        boolean attachedNow = iconOverlayAttached && iconOverlayView != null
            && ((iconSurface != null && iconSurface.isValid()) || iconOverlayView.isAttachedToWindow());
        if (attachedNow) {
            boolean visible = iconCtl.isVisible(SystemClock.uptimeMillis());
            if (visible) {
                iconOverlayView.setAlpha(1f);
                iconOverlayView.setVisibility(View.VISIBLE);
                if (iconSurface != null) {
                    iconSurface.setAlpha(1f);
                    iconSurface.setVisible(true);
                }
                iconHiddenByTouch = false;
            } else {
                iconOverlayView.setAlpha(0f);
                iconOverlayView.setVisibility(View.INVISIBLE);
                if (iconSurface != null) {
                    iconSurface.setAlpha(0f);
                    iconSurface.setVisible(false);
                }
                iconHiddenByTouch = true;
            }
            return;
        }
        mountIconOverlay(sp, iconType);
        if (!iconCtl.isVisible(SystemClock.uptimeMillis()) && iconOverlayView != null) {
            iconOverlayView.setAlpha(0f);
            iconOverlayView.setVisibility(View.INVISIBLE);
            if (iconSurface != null) {
                iconSurface.setAlpha(0f);
                iconSurface.setVisible(false);
            }
            iconHiddenByTouch = true;
        }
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
            view.setLayerType(View.LAYER_TYPE_HARDWARE, null);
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

            int renderMode = PrefsHelper.renderMode(sp);
            long now = SystemClock.uptimeMillis();
            if (Build.VERSION.SDK_INT >= 34 && shouldUseDisplayOverlayNow(renderMode, true)) {
                try {
                    DisplayOverlaySurface surf = DisplayOverlaySurface.attach(
                        this, "GlassFP-Icon", view, left, top, box, box, 1, view.isAnimatedCustomIcon());
                    iconSurface = surf;
                    iconOverlayView = view;
                    iconOverlayParams = null;
                    iconOverlayAttached = true;
                    displayOverlayFallbackActive = false;
                    diagBuffer.setActiveRenderPath("display-overlay-sc", now);
                    Log.i(LOG_TAG, "iconOverlay attached (display-overlay-sc) type=" + iconType
                        + " at (" + cx + "," + cy + ") size=" + iconSize);
                    return;
                } catch (Throwable surfErr) {
                    displayOverlayFallbackActive = true;
                    Log.w(LOG_TAG, "iconOverlay display-overlay-sc failed, falling back to a11y: " + surfErr.getMessage());
                    diagBuffer.recordEvent(now, "RENDER", "icon display-overlay failed: " + surfErr.getMessage());
                }
            }

            try {
                wm.addView(view, params);
                iconOverlayView = view;
                iconOverlayParams = params;
                iconOverlayAttached = true;
                String path = shouldReElevateNow() ? "a11y-re-elevate" : "a11y-standard";
                diagBuffer.setActiveRenderPath(path, now);
                Log.i(LOG_TAG, "iconOverlay attached (" + path + ") type=" + iconType + " at (" + cx + "," + cy + ") size=" + iconSize);
            } catch (Throwable firstErr) {
                if (Settings.canDrawOverlays(this)) {
                    params.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    wm.addView(view, params);
                    iconOverlayView = view;
                    iconOverlayParams = params;
                    iconOverlayAttached = true;
                    diagBuffer.setActiveRenderPath("app-overlay-fallback", now);
                    Log.i(LOG_TAG, "iconOverlay attached (app-overlay) type=" + iconType + " at (" + cx + "," + cy + ")");
                }
            }
        } catch (Throwable t) {
            Log.w(LOG_TAG, "mountIconOverlay failed: " + t.getMessage());
            iconOverlayView = null;
            iconOverlayParams = null;
            iconOverlayAttached = false;
        }
    }

    private void unmountIconOverlay() {
        if (iconSurface != null) {
            try { iconSurface.release(); } catch (Throwable ignored) {}
            iconSurface = null;
        }
        if (iconOverlayView != null) {
            if (iconOverlayAttached && iconOverlayParams != null) {
                try { wm.removeViewImmediate(iconOverlayView); } catch (Throwable ignored) {}
            }
            iconOverlayView = null;
            iconOverlayParams = null;
            iconOverlayAttached = false;
        }
    }

    private void onLockscreenTouch(String source) {
        long now = SystemClock.uptimeMillis();
        boolean hyperObfTouch = lastWatcherTouchWasHyperObf && source != null
            && (source.equals("outside-touch") || source.equals("watcher-down"));
        lastWatcherTouchWasHyperObf = false;
        hyperObfArmAfterStart = false;
        if (bouncerShown) {
            Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " " + source + " ignored: bouncer shown");
            return;
        }
        if (isLocked() && isScreenOn()) onScannerFingerDown();
        if (!isScreenOn() || !isLocked() || blockedByNonFp) {
            Log.i(LOG_TAG, "onLockscreenTouch rejected: screenOn=" + isScreenOn() + " locked=" + isLocked()
                + " blockedByNonFp=" + blockedByNonFp);
            destroyOverlay("lockscreen-touch-rejected");
            return;
        }
        // One press = one animation. Non-root sources have no finger-up, so a new press is a
        // trigger after a quiet gap since the last trigger event of any source.
        boolean start = triggerGate.onSignal(source, now);
        logGate(source, start);
        hyperObfArmAfterStart = hyperObfTouch && start && heuristicsEnabled()
            && currentDetectionMode() == DetectionMode.AUTO;
        if (!start) {
            // Same press reported again by this or another source: keep the current instance.
            if (isAttached && dropView != null) {
                uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
                uiHandler.postDelayed(lockscreenTimeoutRunnable, LOCKSCREEN_TIMEOUT_MS);
            }
            return;
        }

        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
        uiHandler.postDelayed(lockscreenTimeoutRunnable, LOCKSCREEN_TIMEOUT_MS);
        playAnimation(true);
        if (hyperObfArmAfterStart) {
            hyperObfArmAfterStart = false;
            if (animActive) {
                hyperObfFilter.armCancelWatch(now, true);
                hyperObfAnimPending = true;
                hyperObfAnimGen = animGen;
            }
        }
    }

    private void onUnlocked() {
        long unlockNow = SystemClock.uptimeMillis();
        hyperObfFilter.disarmCancelWatch();
        hyperObfAnimPending = false;
        unmountTouchArea("unlock");
        if (unlockHandled) return;
        if (lastUnlockUptimeMs > 0L && (unlockNow - lastUnlockUptimeMs) < TriggerGate.UNLOCK_DEDUPE_MS) {
            diagBuffer.recordEvent(unlockNow, "UNLOCK",
                "deduped duplicate unlock (" + (unlockNow - lastUnlockUptimeMs) + "ms)");
            flushDiagnostics();
            unlockHandled = true;
            prevLocked = false;
            return;
        }
        lastUnlockUptimeMs = unlockNow;
        diagBuffer.recordUnlock(unlockNow,
            "unlocked; scannerTouched=" + scannerTouched + " animActive=" + animActive + " bouncer=" + bouncerShown);
        flushDiagnostics();
        Log.i(LOG_TAG, "onUnlocked: animActive=" + animActive + " attached=" + isAttached
            + " scannerTouched=" + scannerTouched + " blockedByNonFp=" + blockedByNonFp
            + " sinceTouchMs=" + (lastTouchMs > 0L ? (unlockNow - lastTouchMs) : -1L));
        unlockHandled = true;
        prevLocked = false;
        unmountTouchWatcher();
        unmountIconOverlay();
        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);

        long now = SystemClock.uptimeMillis();
        boolean fingerprintUnlock = unlockSrc.isFingerprintUnlockNonRoot(now);
        boolean biometricFallback = false;
        boolean prefFallback = PrefsHelper.getPrefs(this).getBoolean(PREF_UNLOCK_FALLBACK, true);
        if (!fingerprintUnlock && !bouncerShown
            && DetectionMode.enableBiometricUnlockFallback(currentDetectionMode(), prefFallback)) {
            boolean secure = false;
            try { secure = km != null && km.isDeviceSecure(); } catch (Throwable ignored) {}
            biometricFallback = unlockSrc.isBiometricUnlockFallbackNonRoot(secure, bouncerShown);
            Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " biometric-unlock-fallback deviceSecure=" + secure
                + " -> " + (biometricFallback ? "ACCEPT" : "REJECT") + " " + unlockSrc.fallbackDebug());
        }
        Log.i(LOG_TAG, "onUnlocked: fingerprintUnlock=" + fingerprintUnlock + " biometricFallback=" + biometricFallback
            + " bouncerShown=" + bouncerShown);
        Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " unlock fingerprintUnlock=" + fingerprintUnlock
            + " biometricFallback=" + biometricFallback + " bouncerShown=" + bouncerShown
            + " running=" + (isAttached && dropView != null && dropView.isRunning()));
        unlockSrc.reset();
        fingerprintUnlock = fingerprintUnlock || biometricFallback;
        if (!fingerprintUnlock || bouncerShown) {
            // Unlocked with PIN / password / pattern (possibly after a failed fingerprint):
            // never play or continue the fingerprint animation.
            destroyOverlay("unlock-not-fingerprint");
            return;
        }
        blockedByNonFp = false;

        boolean running = isAttached && dropView != null && dropView.isRunning();
        boolean startNew = triggerGate.onUnlockTransition("unlock-transition", now, running);
        logGate("unlock-transition", startNew);
        if (running) {
            if (animSurface != null) {
                Log.i(LOG_TAG, "onUnlocked: handing off display-overlay animation to standard a11y window");
                handoffDisplayOverlayToWindow();
            } else {
                Log.i(LOG_TAG, "onUnlocked: continuing animation onto home screen");
                dropView.onUnlockTransition();
            }
            return;
        }

        if (startNew && !animActive) {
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
        String message = (desc + " " + txt).toLowerCase(Locale.ROOT);
        if (message.contains("not recognized") || message.contains("try again")
            || message.contains("не распознан") || message.contains("попробуйте")
            || message.contains("too fast") || message.contains("слишком быстро")) {
            return false;
        }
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

    /**
     * Secondary non-root A11y detector for ROMs where the FOD view has no "fingerprint" keyword:
     *  - active-scan indication / announcement hints ("Hold a little longer", "Удерживайте палец");
     *  - SystemUI/keyguard node whose screen bounds overlap the scanner zone changing on touch.
     */
    private String detectKeyguardScannerNodeOrHint(AccessibilityEvent event, int type, String cls, String desc) {
        if (!isScreenOn() || !isLocked() || bouncerShown) return null;
        CharSequence pkgCs = event.getPackageName();
        String pkg = pkgCs != null ? pkgCs.toString() : "";
        if (!FodWindowMatcher.isFodHostPackage(pkg)) return null;
        String txt = eventText(event);
        if (isFailedFingerprintMessage(cls, desc, txt)) return null;

        if ((type == AccessibilityEvent.TYPE_ANNOUNCEMENT
            || type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            || type == AccessibilityEvent.TYPE_VIEW_TEXT_CHANGED)
            && (FodWindowMatcher.isActiveScanHint(desc) || FodWindowMatcher.isActiveScanHint(txt))) {
            return "a11y-indication";
        }

        if (type == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            || type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
            || type == AccessibilityEvent.TYPE_VIEW_CLICKED
            || type == AccessibilityEvent.TYPE_VIEW_SELECTED
            || type == AccessibilityEvent.TYPE_VIEW_FOCUSED
            || type == AccessibilityEvent.TYPE_VIEW_ACCESSIBILITY_FOCUSED
            || type == AccessibilityEvent.TYPE_VIEW_HOVER_ENTER) {
            android.view.accessibility.AccessibilityNodeInfo src = null;
            try {
                src = event.getSource();
                if (src != null) {
                    String id = src.getViewIdResourceName();
                    if (!FodWindowMatcher.isNoisyLockscreenNode(id, cls, txt)) {
                        if (FodWindowMatcher.isKeyguardFingerprintNodeId(id)) {
                            return "a11y-fp-node-id";
                        }
                        Rect b = new Rect();
                        src.getBoundsInScreen(b);
                        SharedPreferences sp = PrefsHelper.getPrefs(this);
                        int cx = sp.getInt("pos_x", 540);
                        int cy = sp.getInt("pos_y", 1750);
                        float hitR = computeScannerHitRadiusPx(getResources().getDisplayMetrics().density);
                        int[] screen = getScreenSize();
                        if (FodWindowMatcher.overlapsScannerZone(b.left, b.top, b.right, b.bottom,
                            cx, cy, hitR, screen[0], screen[1])) {
                            return "a11y-scanner-node";
                        }
                    }
                }
            } catch (Throwable ignored) {
            } finally {
                if (src != null) {
                    try { src.recycle(); } catch (Throwable ignored) {}
                }
            }
        }
        return null;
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
                Log.i(LOG_TAG, "camera event ignored during recent scanner touch: type=" + type + " pkg=" + pkg);
                return;
            }
            Log.i(LOG_TAG, "blocked by camera: type=" + type + " pkg=" + pkg + " cls=" + cls);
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
            unlockSrc.onCredentialInput(SystemClock.uptimeMillis());
            if (hasRecentScannerTouch()) {
                Log.i(LOG_TAG, "credential event ignored during recent scanner touch: type=" + type
                    + " pkg=" + pkg + " cls=" + cls + " desc=" + desc);
                return;
            }
            Log.i(LOG_TAG, "blocked by PIN/password/pattern input: type=" + type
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
            unmountTouchArea("screen-off");
            return;
        }
        if (event == null) return;

        boolean lockedNow = isLocked();
        updateBouncerState(event);
        if (lockedNow && (profile().hyperOsFodHandling() || DetectionMode.usesTouchArea(currentDetectionMode()))) {
            handleHyperOsHeuristicEvent(event);
        }
        syncTouchArea();
        maybeScanFodWindows(event);
        if (lockedNow) {
            long evNow = SystemClock.uptimeMillis();
            CharSequence evPkgCs = event.getPackageName();
            String evPkg = evPkgCs != null ? evPkgCs.toString() : "";
            String evClsRaw = event.getClassName() != null ? event.getClassName().toString() : "";
            diagBuffer.recordA11yEvent(evNow, evPkg, event.getEventType(), evClsRaw, event.getContentChangeTypes());
            if ("com.android.systemui".equals(evPkg)
                && (event.getEventType() == AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    || event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED)) {
                maybeDumpScannerZoneNodes("a11y-" + LockscreenDiagnosticsBuffer.a11yEventTypeName(event.getEventType()));
            }
            if (!prevLocked) {
                unlockHandled = false;
                blockedByNonFp = false;
                iconCtl.onKeyguardLocked(true, evNow);
            }
            detectNonFingerprintEvent(event);
            {
                String fcls = event.getClassName() != null ? event.getClassName().toString() : "";
                String fdesc = event.getContentDescription() != null ? event.getContentDescription().toString() : "";
                if (iconCtl.isSuppressed() && isFailedFingerprintMessage(fcls, fdesc, eventText(event))) {
                    onScannerAttemptFailed();
                }
            }
            if (blockedByNonFp) {
                prevLocked = true;
                return;
            }
            if (touchWatcher == null && !animActive) {
                mountTouchWatcher();
            }
            if (!animActive) {
                boolean iconMissing = !iconOverlayAttached || iconOverlayView == null
                    || ((iconSurface == null || !iconSurface.isValid()) && !iconOverlayView.isAttachedToWindow());
                long nowMs = SystemClock.uptimeMillis();
                if (iconMissing && (nowMs - lastIconRecheckMs) >= 250L) {
                    lastIconRecheckMs = nowMs;
                    syncIconOverlay();
                }
            }

            int detMode = currentDetectionMode();
            if (DetectionMode.enableA11yScannerSignals(detMode)) {
                int type = event.getEventType();
                String cls = event.getClassName() != null ? event.getClassName().toString().toLowerCase(Locale.ROOT) : "";
                String desc = event.getContentDescription() != null ? event.getContentDescription().toString().toLowerCase(Locale.ROOT) : "";
                String a11ySource = null;
                if (isNonRootFingerprintSignal(event, type, cls, desc)) {
                    a11ySource = "a11y-fingerprint";
                } else {
                    a11ySource = detectKeyguardScannerNodeOrHint(event, type, cls, desc);
                }
                if (a11ySource != null) {
                    Log.i(TriggerGate.TAG, "nonroot rom=" + profile().rom + " mode=" + detMode
                        + " " + a11ySource + " type=" + type + " pkg=" + event.getPackageName()
                        + " cls=" + cls + " desc=" + desc);
                    blockedByNonFp = false;
                    scannerTouched = true;
                    lastTouchMs = SystemClock.uptimeMillis();
                    unlockSrc.onScannerTouch(lastTouchMs);
                    onLockscreenTouch(a11ySource);
                }
            }
        }

        if (prevLocked && !lockedNow) {
            iconCtl.onAuthSucceeded(SystemClock.uptimeMillis());
            setBouncerShown(false);
            onUnlocked();
            return;
        }
        // Fast path: keyguard dismissal can be observed via window changes before ACTION_USER_PRESENT.
        if (prevLocked && lockedNow && !unlockHandled
            && event.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            CharSequence pkgCs = event.getPackageName();
            String pkg = pkgCs != null ? pkgCs.toString() : "";
            if (!pkg.isEmpty() && !pkg.equals("com.android.systemui") && !isLocked()) {
                Log.i(LOG_TAG, "unlock detected via window change to " + pkg);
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
        if (requireLocked && bouncerShown) {
            Log.i(LOG_TAG, "playAnimation skipped: bouncer shown");
            return;
        }
        if ((requireLocked && (!isScreenOn() || !isLocked())) || blockedByNonFp) {
            Log.i(LOG_TAG, "playAnimation skipped: requireLocked=" + requireLocked + " screenOn=" + isScreenOn()
                + " locked=" + isLocked() + " blockedByNonFp=" + blockedByNonFp);
            return;
        }
        Log.i(LOG_TAG, "playAnimation: requireLocked=" + requireLocked + " attached=" + isAttached);

        lastAnimMs = SystemClock.uptimeMillis();
        final long gen = ++animGen;
        animActive = true;

        if (isAttached && dropView != null) {
            dropView.triggerDrop(() -> onAnimationDone(gen));
            if (animSurface != null) animSurface.startFrameLoop();
            startAnimWatchdog(dropView.estimateMaxDurationMs());
            return;
        }

        SharedPreferences prefs = PrefsHelper.getPrefs(this);
        int scannerType = prefs.getInt("scanner_type", profile().defaultScannerType());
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

        // Always a full-screen window: a box sized from the effect size used to clip particles
        // and shader effects along the straight edge of the window (the "invisible wall").
        int boxW = WindowManager.LayoutParams.MATCH_PARENT;
        int boxH = WindowManager.LayoutParams.MATCH_PARENT;
        int left = 0;
        int top = 0;
        float localCx = cx;
        float localCy = cy;

        int renderMode = PrefsHelper.renderMode(prefs);
        boolean aroundStock = OverlayRenderMode.shouldUseAroundStockHalo(renderMode);
        dropView = new LiquidDropView(this);
        dropView.setPreviewMode(false);
        dropView.setAroundStockFod(aroundStock);
        dropView.setAnimMode(mode);
        dropView.setEmojiTrail(trail);
        dropView.setEmojiBurstSet(emojiSet);
        PrefsHelper.applyTiming(this, dropView);
        dropView.setGeometry(localCx, localCy, iconSize, effectSize);

        dropView.setIconCrop(
            prefs.getFloat("icon_crop_scale", 1f),
            prefs.getFloat("icon_crop_dx", 0f),
            prefs.getFloat("icon_crop_dy", 0f)
        );
        File gifFile = PrefsHelper.isUserUnlocked(this) ? new File(getFilesDir(), "custom_fp_icon.gif") : null;
        dropView.setIconPreset(prefs.getInt("icon_preset_id", 0));
        dropView.setCustomIcon(iconType, symbol, gifFile);
        dropView.refreshThemeColors();

        if (wallpaperCache != null && !wallpaperCache.isRecycled()) {
            dropView.setBackground(wallpaperCache, screenW, screenH, left, top);
        }

        dropParams = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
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

        long attachNow = SystemClock.uptimeMillis();
        boolean lockedNow = isLocked();
        if (Build.VERSION.SDK_INT >= 34 && shouldUseDisplayOverlayNow(renderMode, lockedNow)) {
            try {
                // Start the animation state BEFORE attaching so the initial probe frame is frame 0
                // and we never double-render synchronously onto BLASTBufferQueue.
                dropView.triggerDrop(() -> onAnimationDone(gen));
                DisplayOverlaySurface surf = DisplayOverlaySurface.attach(
                    this, "GlassFP-Anim", dropView, 0, 0, screenW, screenH, 2, true,
                    (reason, err) -> uiHandler.post(() -> {
                        displayOverlayFallbackActive = true;
                        diagBuffer.recordEvent(SystemClock.uptimeMillis(), "RENDER",
                            "display-overlay runtime error -> fallback STANDARD: " + reason);
                        flushDiagnostics();
                        if (gen == animGen) {
                            destroyOverlay("display-overlay-error");
                        }
                    }));
                animSurface = surf;
                dropParams = null;
                isAttached = true;
                String path = aroundStock ? "around-stock+display-overlay-sc" : "display-overlay-sc";
                diagBuffer.setActiveRenderPath(path, attachNow);
                Log.i(LOG_TAG, "playAnimation: overlay attached (" + path + ") " + screenW + "x" + screenH);
                startAnimWatchdog(dropView.estimateMaxDurationMs());
                return;
            } catch (Throwable surfErr) {
                displayOverlayFallbackActive = true;
                Log.w(LOG_TAG, "playAnimation: display-overlay-sc failed, falling back to a11y: " + surfErr.getMessage());
                diagBuffer.recordEvent(attachNow, "RENDER", "anim display-overlay failed: " + surfErr.getMessage());
            }
        }

        try {
            wm.addView(dropView, dropParams);
            isAttached = true;
            String path = aroundStock ? "around-stock+a11y"
                : (!lockedNow ? "a11y-post-unlock"
                    : (shouldReElevateNow() ? "a11y-re-elevate" : "a11y-standard"));
            diagBuffer.setActiveRenderPath(path, attachNow);
            Log.i(LOG_TAG, "playAnimation: overlay attached (" + path + ") " + boxW + "x" + boxH + " at (" + left + "," + top + ")");
            if (!dropView.isRunning()) {
                dropView.triggerDrop(() -> onAnimationDone(gen));
            }
            startAnimWatchdog(dropView.estimateMaxDurationMs());
        } catch (Throwable t) {
            if (Settings.canDrawOverlays(this)) {
                try {
                    dropParams.type = WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY;
                    wm.addView(dropView, dropParams);
                    isAttached = true;
                    diagBuffer.setActiveRenderPath("app-overlay-fallback", attachNow);
                    Log.i(LOG_TAG, "playAnimation: overlay attached (app-overlay fallback) " + boxW + "x" + boxH);
                    if (!dropView.isRunning()) {
                        dropView.triggerDrop(() -> onAnimationDone(gen));
                    }
                    startAnimWatchdog(dropView.estimateMaxDurationMs());
                    return;
                } catch (Throwable t2) {
                    Log.w(LOG_TAG, "playAnimation: fallback addView failed", t2);
                }
            }
            animActive = false;
            Log.w(LOG_TAG, "playAnimation: addView failed", t);
            diagBuffer.recordEvent(attachNow, "RENDER", "anim addView failed: " + t.getMessage());
            scheduleIconOverlayWatchdog();
        }
    }

    /**
     * Hands off a running lockscreen DisplayOverlaySurface animation to a normal WindowManager
     * TYPE_ACCESSIBILITY_OVERLAY window upon unlock, preserving exact instance timing.
     */
    private void handoffDisplayOverlayToWindow() {
        if (dropView == null || animSurface == null) return;
        long[] runningStarts = dropView.exportRunningInstanceStarts();
        LiquidDropView view = dropView;
        try { animSurface.release(); } catch (Throwable ignored) {}
        animSurface = null;
        if (runningStarts.length == 0) {
            destroyOverlay("handoff-empty");
            return;
        }
        view.setExternalFrameTimeNs(-1L);
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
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
        params.x = 0;
        params.y = 0;
        params.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
        final long gen = ++animGen;
        try {
            wm.addView(view, params);
            dropParams = params;
            isAttached = true;
            view.importRunningInstanceStarts(runningStarts, () -> onAnimationDone(gen));
            view.onUnlockTransition();
            long now = SystemClock.uptimeMillis();
            diagBuffer.setActiveRenderPath("a11y-handoff-post-unlock", now);
            startAnimWatchdog(view.estimateMaxDurationMs());
        } catch (Throwable t) {
            Log.w(LOG_TAG, "handoffDisplayOverlayToWindow failed: " + t.getMessage());
            diagBuffer.recordEvent(SystemClock.uptimeMillis(), "RENDER", "handoff failed: " + t.getMessage());
            destroyOverlay("handoff-failed");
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
            Log.i(LOG_TAG, "destroyOverlay: reason=" + reason + " attached=" + isAttached + " locked=" + isLocked());
        }
        animGen++;
        animActive = false;
        uiHandler.removeCallbacks(lockscreenTimeoutRunnable);
        uiHandler.removeCallbacks(animWatchdogRunnable);
        if (!isLocked()) {
            unmountTouchWatcher();
            unmountIconOverlay();
        }
        if (animSurface != null) {
            try { animSurface.release(); } catch (Throwable ignored) {}
            animSurface = null;
        }
        if (dropView != null) {
            dropView.cancelRevealAnimation();
            dropView.setAlpha(0f);
            dropView.setVisibility(View.GONE);
            if (isAttached && dropParams != null) {
                try { wm.removeViewImmediate(dropView); } catch (Throwable ignored) {}
            }
            dropView = null;
            dropParams = null;
            isAttached = false;
        }
        if (isLocked() && isScreenOn() && !blockedByNonFp) {
            syncIconOverlay();
            applyIconVisibility();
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
                Bitmap ready = WallpaperExtractor.extractAndSave(this);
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
                Log.i(LOG_TAG, "syncWallpaper failed: " + t);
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
        if (displayManager != null) {
            try { displayManager.unregisterDisplayListener(displayListener); } catch (Throwable ignored) {}
        }
        unregisterBrightnessObserver();
        destroyOverlay("unbind");
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        super.onDestroy();
        uiHandler.removeCallbacksAndMessages(null);
        bgPool.shutdown();
        unmountTouchWatcher();
        unmountTouchArea("destroy");
        unmountIconOverlay();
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
        unregisterBrightnessObserver();
        try { unregisterReceiver(receiver); } catch (Throwable ignored) {}
        destroyOverlay("service-destroy");
    }
}