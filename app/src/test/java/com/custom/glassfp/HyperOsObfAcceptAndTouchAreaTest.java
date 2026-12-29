package com.custom.glassfp;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class HyperOsObfAcceptAndTouchAreaTest {

    private static final int WSC = 0x00000020;
    private static final int CLICK = 0x00000001;
    private static final int SCROLL = 0x00001000;

    @Test public void autoOnHyperOsAcceptsObfuscatedOutsideNow() {
        assertTrue(DetectionMode.acceptObfuscatedOutsideTouchV294(DetectionMode.AUTO));
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.AUTO));
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(1f, 0.5f, false, true, DetectionMode.AUTO));
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, false, DetectionMode.AUTO));
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.TOUCH_ANY));
        // Other modes unchanged
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.TOUCH_STRICT));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.FOD_HBM));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.UNLOCK_ONLY));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(0f, 0f, false, true, DetectionMode.TOUCH_AREA));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(540f, 2138f, true, true, DetectionMode.TOUCH_AREA));
        // Real coordinates still use the hit test
        assertTrue(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(540f, 2138f, true, true, DetectionMode.AUTO));
        assertFalse(TouchDetectorOverlayService.outsideTouchCountsAsScannerV294(100f, 300f, false, true, DetectionMode.AUTO));
    }

    @Test public void scannerPressSequenceFromTesterIsAccepted() {
        HyperOsObfTouchFilter f = new HyperOsObfTouchFilter();
        long[] t = {240, 920, 1760, 2150, 3630, 5670, 6760};
        for (long ms : t) {
            HyperOsObfTouchFilter.Verdict v = f.evaluate(ms, true, true, true, false);
            assertTrue("touch at " + ms + " " + v.reason, v.accept);
            // content changes between presses are not a swipe burst
            f.onA11yEvent(ms + 100, "com.android.systemui", 0x00000800, "android.widget.FrameLayout", "", "", true, "com.custom.glassfp");
        }
    }

    @Test public void rejectsShadeBouncerAndAod() {
        HyperOsObfTouchFilter f = new HyperOsObfTouchFilter();
        assertEquals("obf-rejected-bouncer", f.evaluate(100, true, true, true, true).reason);
        assertFalse(f.evaluate(100, true, true, false, false).accept);
        assertFalse(f.evaluate(100, true, false, true, false).accept);
        f.onA11yEvent(200, "com.android.systemui", WSC, "com.android.systemui.shade.NotificationShadeWindowView", "", "", true, "com.custom.glassfp");
        HyperOsObfTouchFilter.Verdict v = f.evaluate(300, true, true, true, false);
        assertFalse(v.accept);
        assertEquals("obf-rejected-shade-expanded", v.reason);
        // heuristics off: shade no longer blocks
        assertTrue(f.evaluate(320, false, true, true, false).accept);
        // but bouncer still blocks with heuristics off
        assertFalse(f.evaluate(330, false, true, true, true).accept);
        f.onShadeCollapsed();
        assertTrue(f.evaluate(400, true, true, true, false).accept);
    }

    @Test public void swipeFollowUpIsRejectedButLaterPressAccepted() {
        HyperOsObfTouchFilter f = new HyperOsObfTouchFilter();
        assertTrue(f.evaluate(1000, true, true, true, false).accept);
        f.onA11yEvent(1100, "com.android.systemui", SCROLL, "android.widget.ScrollView", "", "", true, "com.custom.glassfp");
        HyperOsObfTouchFilter.Verdict v = f.evaluate(1300, true, true, true, false);
        assertFalse(v.accept);
        assertTrue(v.reason.startsWith("obf-rejected-swipe-followup"));
        // well after the gesture window: accepted again
        assertTrue(f.evaluate(2500, true, true, true, false).accept);
    }

    @Test public void retroactiveCancelSignals() {
        HyperOsObfTouchFilter f = new HyperOsObfTouchFilter();
        f.evaluate(1000, true, true, true, false);
        f.armCancelWatch(1000, true);
        assertEquals(null, f.onA11yEvent(1050, "com.android.systemui", 0x00000800, "android.widget.FrameLayout", "", "", true, "com.custom.glassfp"));
        assertEquals("systemui-view-clicked", f.onA11yEvent(1100, "com.android.systemui", CLICK, "android.widget.FrameLayout", "", "", true, "com.custom.glassfp"));

        f.armCancelWatch(2000, true);
        assertEquals("view-scrolled", f.onA11yEvent(2100, "com.android.systemui", SCROLL, "x", "", "", true, "com.custom.glassfp"));

        f.armCancelWatch(3000, true);
        assertEquals("camera-launch:com.android.camera", f.onA11yEvent(3120, "com.android.camera", WSC, "android.widget.FrameLayout", "", "", true, "com.custom.glassfp"));

        // launcher while unlocking (not locked) is not a cancel
        f.armCancelWatch(4000, true);
        assertEquals(null, f.onA11yEvent(4100, "com.miui.home", WSC, "Launcher", "", "", false, "com.custom.glassfp"));

        // outside the 250 ms window: no cancel
        f.armCancelWatch(5000, true);
        assertEquals(null, f.onA11yEvent(5300, "com.android.systemui", CLICK, "x", "", "", true, "com.custom.glassfp"));

        // own windows and systemui never count as affordance launch
        f.armCancelWatch(6000, true);
        assertEquals(null, f.onA11yEvent(6050, "com.custom.glassfp", WSC, "View", "", "", true, "com.custom.glassfp"));
        assertEquals(null, f.onA11yEvent(6060, "com.android.systemui", WSC, "FrameLayout", "", "", true, "com.custom.glassfp"));
    }

    @Test public void touchAreaGeometryAndMountPolicy() {
        assertEquals(6, DetectionMode.COUNT);
        assertEquals(DetectionMode.TOUCH_AREA, DetectionMode.normalize(5));
        assertEquals("Область нажатия", DetectionMode.shortName(DetectionMode.TOUCH_AREA, true));
        assertTrue(DetectionMode.description(DetectionMode.TOUCH_AREA, true).contains("область перехватывает касания"));
        assertTrue(DetectionMode.description(DetectionMode.TOUCH_STRICT, true).contains("HyperOS"));
        assertTrue(DetectionMode.usesTouchArea(DetectionMode.TOUCH_AREA));

        TouchAreaSpec a = new TouchAreaSpec(540, 2138, 340);
        assertEquals(370, a.left());
        assertEquals(1968, a.top());
        assertTrue(a.contains(540, 2138));
        assertTrue(a.contains(371, 1970));
        assertFalse(a.contains(300, 2138));
        assertEquals(TouchAreaSpec.MIN_SIZE, new TouchAreaSpec(0, 0, 10).size);
        assertEquals(TouchAreaSpec.MAX_SIZE, new TouchAreaSpec(0, 0, 5000).size);
        assertEquals(351, TouchAreaSpec.defaultSize(260));
        assertEquals(300, TouchAreaSpec.defaultSize(100));

        assertTrue(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, true, true, false, false, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.AUTO, true, true, false, false, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, false, true, false, false, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, true, false, false, false, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, true, true, true, false, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, true, true, false, true, false));
        assertFalse(TouchAreaSpec.shouldMount(DetectionMode.TOUCH_AREA, true, true, false, false, true));
    }

    @Test public void diagnosticsSummaryCountsAndHyperOsZoneWarning() {
        LockscreenDiagnosticsBuffer b = new LockscreenDiagnosticsBuffer();
        b.onSessionStart(1000);
        b.recordWatcherTouch(1100, "OUTSIDE", 0f, 0f, true, "obf-hyperos-accepted render=display-overlay");
        b.recordWatcherTouch(1200, "OUTSIDE", 0f, 0f, false, "obf-rejected-shade-expanded");
        b.recordCancel(1300, "view-scrolled");
        b.recordTouchArea(1400, 530f, 2100f, new TouchAreaSpec(540, 2138, 340), true, "area-down");
        String r = b.formatReport("App: test");
        assertTrue(r.contains("Watcher: accepted 1 / rejected 1 / canceled 1 | touch-area downs 1"));
        assertTrue(r.contains("cancel reason=view-scrolled"));
        assertTrue(r.contains("[AREA] DOWN raw=(530,2100)"));

        java.util.List<String> w = LockscreenDiagnosticsBuffer.buildConfigWarnings(true, true, DetectionMode.TOUCH_STRICT, true);
        assertEquals(1, w.size());
        assertTrue(w.get(0).contains("Зона сканера"));
        assertTrue(LockscreenDiagnosticsBuffer.buildConfigWarnings(false, true, DetectionMode.TOUCH_STRICT, true).isEmpty());
    }
}
