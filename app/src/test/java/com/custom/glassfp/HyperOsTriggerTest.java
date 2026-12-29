package com.custom.glassfp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

public class HyperOsTriggerTest {

    private static Set<String> set(String... s) {
        return new HashSet<>(Arrays.asList(s));
    }

    // ---- FOD window / view matcher

    @Test public void fodMatcherRecognizesMiuiWindows() {
        assertEquals(FodWindowMatcher.Kind.ICON, FodWindowMatcher.classify("GxzwIcon", null, null, null));
        assertEquals(FodWindowMatcher.Kind.ANIM, FodWindowMatcher.classify("GxzwAnim", null, null, null));
        assertEquals(FodWindowMatcher.Kind.ANIM, FodWindowMatcher.classify("gxzw_anim", null, null, null));
        assertEquals(FodWindowMatcher.Kind.ICON, FodWindowMatcher.classify(null, "com.android.systemui:id/gxzw_icon", null, null));
        assertEquals(FodWindowMatcher.Kind.ICON, FodWindowMatcher.classify(null, null, "com.android.systemui.fod.MiuiFodView", null));
        assertEquals(FodWindowMatcher.Kind.ICON, FodWindowMatcher.classify(null, null, "android.widget.ImageView", "Fingerprint sensor"));
        assertEquals(FodWindowMatcher.Kind.ANIM, FodWindowMatcher.classify("GxzwLowlight", null, null, null));
    }

    @Test public void fodMatcherIgnoresOtherWindows() {
        assertEquals(FodWindowMatcher.Kind.NONE, FodWindowMatcher.classify("NotificationShade", null, "android.widget.FrameLayout", null));
        assertEquals(FodWindowMatcher.Kind.NONE, FodWindowMatcher.classify("Keyguard", "com.android.systemui:id/keyguard_clock", null, null));
        assertEquals(FodWindowMatcher.Kind.NONE, FodWindowMatcher.classify(null, null, null, null));
        assertEquals(FodWindowMatcher.Kind.NONE, FodWindowMatcher.classify("fodder", null, null, null));
        assertEquals(FodWindowMatcher.Kind.NONE, FodWindowMatcher.classify(null, null, "FingerprintSettings", null));
        assertTrue(FodWindowMatcher.isFodHostPackage("com.android.systemui"));
        assertTrue(FodWindowMatcher.isFodHostPackage("com.miui.aod"));
        assertTrue(FodWindowMatcher.isFodHostPackage(null));
        assertFalse(FodWindowMatcher.isFodHostPackage("com.whatsapp"));
    }

    // ---- FOD snapshot tracker

    @Test public void idleIconAloneNeverTriggers() {
        FodTouchTracker t = new FodTouchTracker();
        assertEquals(FodTouchTracker.Signal.NONE, t.onSnapshot(set("GxzwIcon@200x200"), set(), 1_000L, false));
        for (int i = 0; i < 5; i++) {
            assertEquals(FodTouchTracker.Signal.NONE, t.onSnapshot(set("GxzwIcon@200x200"), set(), 1_100L + i * 100, false));
        }
    }

    @Test public void animWindowAppearingTriggersOncePerPress() {
        FodTouchTracker t = new FodTouchTracker();
        t.onSnapshot(set("GxzwIcon@200x200"), set(), 1_000L, false);
        assertEquals(FodTouchTracker.Signal.FOD_ANIM_WINDOW,
            t.onSnapshot(set(), set("GxzwAnim@1080x2400"), 2_000L, false));
        // Same press reported by more window events: no second signal.
        assertEquals(FodTouchTracker.Signal.NONE,
            t.onSnapshot(set(), set("GxzwAnim@1080x2400"), 2_100L, true));
        // Finger up: back to idle.
        assertEquals(FodTouchTracker.Signal.NONE, t.onSnapshot(set("GxzwIcon@200x200"), set(), 2_600L, false));
        assertFalse(t.isActive());
        // Next press triggers again.
        assertEquals(FodTouchTracker.Signal.FOD_ANIM_WINDOW,
            t.onSnapshot(set(), set("GxzwAnim@1080x2400"), 4_000L, false));
    }

    @Test public void newFodIconWindowTriggers() {
        FodTouchTracker t = new FodTouchTracker();
        t.onSnapshot(set(), set(), 1_000L, false);
        assertEquals(FodTouchTracker.Signal.FOD_WINDOW_APPEARED,
            t.onSnapshot(set("GxzwIcon@200x200"), set(), 1_500L, false));
    }

    @Test public void animWindowAtFirstSnapshotTriggersUnlessAlreadyHandled() {
        FodTouchTracker t = new FodTouchTracker();
        assertEquals(FodTouchTracker.Signal.FOD_ANIM_WINDOW,
            t.onSnapshot(set(), set("GxzwAnim@1080x2400"), 1_000L, false));
        FodTouchTracker t2 = new FodTouchTracker();
        assertEquals(FodTouchTracker.Signal.NONE,
            t2.onSnapshot(set(), set("GxzwAnim@1080x2400"), 1_000L, true));
    }

    @Test public void iconHidingAndReappearingIsNotATrigger() {
        FodTouchTracker t = new FodTouchTracker();
        t.onSnapshot(set("GxzwIcon@200x200"), set(), 1_000L, false);
        assertEquals(FodTouchTracker.Signal.NONE, t.onSnapshot(set(), set(), 1_500L, false));
        assertEquals(FodTouchTracker.Signal.NONE, t.onSnapshot(set("GxzwIcon@200x200"), set(), 2_000L, false));
    }

    // ---- Unknown ACTION_OUTSIDE coordinates

    @Test public void unknownOutsideCoordsIgnoredOnlyOnHyperOs() {
        // (0,0): legacy ROMs still accept, HyperOS ignores.
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScanner(0f, 0f, false, false));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(0f, 0f, false, true));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(1f, 0.5f, true, true));
        // Real coordinates: hit test decides on every ROM.
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScanner(540f, 2000f, true, true));
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScanner(540f, 1750f, true, false));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(100f, 300f, false, true));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(100f, 300f, false, false));
    }

    @Test public void hyperOsProfileFlags() {
        DeviceCompatProfile hyper = new DeviceCompatProfile(34, DeviceCompatProfile.RomFamily.HYPEROS_MIUI, "");
        DeviceCompatProfile evo = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.EVOLUTION_X, "");
        assertTrue(hyper.hyperOsFodHandling());
        assertFalse(evo.hyperOsFodHandling());
    }

    // ---- Biometric unlock fallback

    @Test public void fallbackAcceptsSecureUnlockWithoutBouncer() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onLockSessionStart();
        assertTrue(t.isBiometricUnlockFallbackNonRoot(true, false));
    }

    @Test public void fallbackRejectsSwipeOnlyAndBouncer() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onLockSessionStart();
        assertFalse(t.isBiometricUnlockFallbackNonRoot(false, false));
        assertFalse(t.isBiometricUnlockFallbackNonRoot(true, true));
    }

    @Test public void fallbackRejectsPinAfterFailedFingerprint() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onLockSessionStart();
        t.onAuthFailed(1_000L);
        t.onBouncerShown(1_800L);
        // Bouncer dismissed? Even if it is not visible at the unlock moment, it was seen.
        assertFalse(t.isBiometricUnlockFallbackNonRoot(true, false));
    }

    @Test public void fallbackRejectsCredentialInput() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onLockSessionStart();
        t.onCredentialInput(2_000L);
        assertFalse(t.isBiometricUnlockFallbackNonRoot(true, false));
    }

    @Test public void fallbackResetsOnNewLockSession() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onBouncerShown(1_000L);
        t.onCredentialInput(1_200L);
        assertFalse(t.isBiometricUnlockFallbackNonRoot(true, false));
        t.onLockSessionStart();
        assertTrue(t.isBiometricUnlockFallbackNonRoot(true, false));
    }

    @Test public void fallbackRejectsFailureAfterLastTouch() {
        UnlockSourceTracker t = new UnlockSourceTracker();
        t.onLockSessionStart();
        t.onScannerTouch(1_000L);
        t.onAuthFailed(1_300L);
        assertFalse(t.isBiometricUnlockFallbackNonRoot(true, false));
    }
}
