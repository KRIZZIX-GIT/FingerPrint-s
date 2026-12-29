package com.custom.glassfp;

import org.junit.Test;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Unit tests for per-mode ExtraAnimationShader splitting (catalog crash fix),
 * DetectionMode policies, scanner-zone FOD geometry, and OpticalHbmDetector.
 */
public class DetectionAndCatalogTest {

    // ---------------------------------------------------------------- ExtraAnimationShader splitting

    @Test
    public void extraShader_parsesAll89ModesIntoCompactValidShaders() {
        assertEquals(89, ExtraAnimationShader.parsedModeCount());
        int fullLen = ExtraAnimationShader.SOURCE.length();
        assertTrue("Monolithic source should be > 40KB", fullLen > 40_000);

        for (int m = 11; m <= 99; m++) {
            String src = ExtraAnimationShader.sourceForMode(m);
            assertNotNull("mode " + m, src);
            assertTrue("mode " + m + " should be compact (< 8KB), was " + src.length(), src.length() < 8192);
            assertTrue("mode " + m + " must have main()", src.contains("half4 main(float2 fragCoord)"));
            assertTrue("mode " + m + " must contain its branch", src.contains(" if (m == " + m + ") {\n"));
            assertTrue("mode " + m + " must have footer", src.contains("return half4(o * env);"));

            // Ensure no other mode leaked in
            int other = (m == 11) ? 12 : 11;
            assertFalse("mode " + m + " must not contain mode " + other,
                src.contains(" if (m == " + other + ") {\n"));

            // Balanced braces check
            int depth = 0;
            for (int i = 0; i < src.length(); i++) {
                char c = src.charAt(i);
                if (c == '{') depth++;
                else if (c == '}') depth--;
                assertTrue("negative brace depth in mode " + m, depth >= 0);
            }
            assertEquals("unbalanced braces in mode " + m, 0, depth);
        }
    }

    // ---------------------------------------------------------------- DetectionMode policies

    @Test
    public void detectionMode_policiesAndNormalization() {
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(-1));
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(99));

        // Obfuscated (0,0) outside-touch handling
        assertFalse(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.AUTO, true));
        assertTrue(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.AUTO, false));
        assertFalse(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.TOUCH_STRICT, false));
        assertTrue(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.TOUCH_ANY, true));
        assertFalse(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.FOD_HBM, true));
        assertFalse(DetectionMode.acceptObfuscatedOutsideTouch(DetectionMode.UNLOCK_ONLY, false));

        // Exact touch + FOD + A11y disabled only in UNLOCK_ONLY
        assertFalse(DetectionMode.acceptExactOutsideTouch(DetectionMode.UNLOCK_ONLY));
        assertFalse(DetectionMode.enableFodWindowDetection(DetectionMode.UNLOCK_ONLY));
        assertFalse(DetectionMode.enableA11yScannerSignals(DetectionMode.UNLOCK_ONLY));
        assertTrue(DetectionMode.enableFodWindowDetection(DetectionMode.AUTO));
        assertTrue(DetectionMode.enableFodWindowDetection(DetectionMode.FOD_HBM));

        // Optical HBM
        assertTrue(DetectionMode.enableOpticalHbmDetection(DetectionMode.AUTO, true));
        assertFalse(DetectionMode.enableOpticalHbmDetection(DetectionMode.AUTO, false));
        assertTrue(DetectionMode.enableOpticalHbmDetection(DetectionMode.FOD_HBM, false));
        assertTrue(DetectionMode.isAggressiveHbm(DetectionMode.FOD_HBM));
        assertFalse(DetectionMode.isAggressiveHbm(DetectionMode.AUTO));

        // Titles and descriptions present in RU and EN
        for (int i = 0; i < DetectionMode.COUNT; i++) {
            assertFalse(DetectionMode.shortName(i, true).isEmpty());
            assertFalse(DetectionMode.shortName(i, false).isEmpty());
            assertFalse(DetectionMode.description(i, true).isEmpty());
            assertFalse(DetectionMode.description(i, false).isEmpty());
        }
    }

    @Test
    public void outsideTouch_respectsDetectionMode() {
        // HyperOS + TOUCH_ANY accepts obfuscated (0,0)
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScanner(0f, 0f, false, true, DetectionMode.TOUCH_ANY));
        // HyperOS + AUTO ignores obfuscated (0,0)
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(0f, 0f, false, true, DetectionMode.AUTO));
        // Non-HyperOS + TOUCH_STRICT ignores obfuscated (0,0)
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(0f, 0f, false, false, DetectionMode.TOUCH_STRICT));
        // UNLOCK_ONLY ignores even exact scanner-zone touch
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScanner(540f, 1900f, true, false, DetectionMode.UNLOCK_ONLY));
        // FOD_HBM still accepts exact scanner-zone touch if ROM provides real coords
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScanner(540f, 1900f, true, true, DetectionMode.FOD_HBM));
    }

    // ---------------------------------------------------------------- FodWindowMatcher geometry & hints

    @Test
    public void fodMatcher_scannerZoneGeometryAndExclusions() {
        // 240x240 unnamed HBM highlight circle centered on low optical scanner (540, 2000) on 1080x2400
        assertTrue(FodWindowMatcher.overlapsScannerZone(420, 1880, 660, 2120, 540, 2000, 90f, 1080, 2400));
        // Full-screen lockscreen / shade window must NOT match
        assertFalse(FodWindowMatcher.overlapsScannerZone(0, 0, 1080, 2400, 540, 2000, 90f, 1080, 2400));
        // Status bar strip must NOT match
        assertFalse(FodWindowMatcher.overlapsScannerZone(0, 0, 1080, 100, 540, 2000, 90f, 1080, 2400));
        // Unrelated widget at top-left must NOT match
        assertFalse(FodWindowMatcher.overlapsScannerZone(40, 400, 300, 600, 540, 2000, 90f, 1080, 2400));

        assertTrue(FodWindowMatcher.isExcludedOverlayTitle("VolumeDialog"));
        assertTrue(FodWindowMatcher.isExcludedOverlayTitle("StatusBar"));
        assertFalse(FodWindowMatcher.isExcludedOverlayTitle(null));
        assertFalse(FodWindowMatcher.isExcludedOverlayTitle("SurfaceView"));

        assertTrue(FodWindowMatcher.isActiveScanHint("Keep finger on sensor"));
        assertTrue(FodWindowMatcher.isActiveScanHint("Удерживайте палец на сканере"));
        assertFalse(FodWindowMatcher.isActiveScanHint("12:45"));

        assertTrue(FodWindowMatcher.isNoisyLockscreenNode("com.android.systemui:id/clock_view", "TextView", "12:45"));
        assertFalse(FodWindowMatcher.isNoisyLockscreenNode("com.android.systemui:id/lock_icon", "ImageView", ""));
    }

    @Test
    public void fodTracker_triggersOnNewScannerZoneOverlayAndBoundsExpansion() {
        FodTouchTracker tracker = new FodTouchTracker();
        tracker.onScreenOn();

        Set<String> empty = Collections.emptySet();
        // Baseline: idle 160x160 overlay over scanner
        Set<String> idleOvl = new HashSet<>(Collections.singletonList("overlay@160x160"));
        assertEquals(FodTouchTracker.Signal.NONE, tracker.onSnapshot(empty, empty, idleOvl, 1000L, false));

        // Finger lands: overlay expands to 360x360 (or new unnamed HBM window appears)
        Set<String> activeOvl = new HashSet<>(Collections.singletonList("overlay@360x360"));
        assertEquals(FodTouchTracker.Signal.SCANNER_OVERLAY_APPEARED,
            tracker.onSnapshot(empty, empty, activeOvl, 1200L, false));
        assertTrue(tracker.isActive());

        // TriggerGate ensures subsequent unlock continues the running instance rather than starting a 2nd
        TriggerGate gate = new TriggerGate();
        assertTrue(gate.onSignal("fod-window", 1200L));
        assertFalse(gate.onUnlockTransition("unlock-transition", 1350L, true));
        assertEquals(1, gate.startCount());
    }

    // ---------------------------------------------------------------- OpticalHbmDetector

    @Test
    public void opticalHbm_detectsBrightnessAndDisplayJumpsAfterSettle() {
        OpticalHbmDetector det = new OpticalHbmDetector();
        det.onScreenOn(1000L);

        // During wake settle (< 500ms): baseline learned, never triggers
        assertFalse(det.onBrightnessChanged(80, 1100L, false));
        assertFalse(det.onBrightnessChanged(240, 1300L, false));

        // Reset and establish calm baseline
        det.onScreenOn(2000L);
        assertFalse(det.onBrightnessChanged(90, 2100L, false));
        // Minor change after settle does not trigger in AUTO
        assertFalse(det.onBrightnessChanged(102, 2700L, false));
        // Sharp HBM jump triggers
        assertTrue(det.onBrightnessChanged(245, 2900L, false));
        // Cooldown prevents duplicate
        assertFalse(det.onBrightnessChanged(255, 3100L, false));

        // Refresh-rate switch triggers only in aggressive FOD_HBM mode
        det.onScreenOn(5000L);
        assertFalse(det.onDisplayChanged(120f, 1.0f, 5100L, false));
        assertFalse(det.onDisplayChanged(60f, 1.0f, 5700L, false)); // AUTO ignores RR drop
        assertTrue(det.onDisplayChanged(120f, 1.0f, 6500L, true));  // FOD_HBM catches RR switch

        // API 34+ HDR/SDR boost triggers even in AUTO
        det.onScreenOn(8000L);
        assertFalse(det.onDisplayChanged(60f, 1.0f, 8100L, false));
        assertTrue(det.onDisplayChanged(60f, 1.8f, 8700L, false));
    }
}
