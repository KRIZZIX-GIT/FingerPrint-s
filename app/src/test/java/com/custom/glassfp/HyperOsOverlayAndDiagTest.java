package com.custom.glassfp;

import static org.junit.Assert.*;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

public class HyperOsOverlayAndDiagTest {

    @Test
    public void overlayRenderMode_autoResolvesByRomAndSdk() {
        // HyperOS on Android 14+ (API 34+) prefers DisplayOverlay (mA11yOverlayLayer)
        assertEquals(OverlayRenderMode.DISPLAY_OVERLAY,
            OverlayRenderMode.resolveEffective(OverlayRenderMode.AUTO, true, 34));
        assertTrue(OverlayRenderMode.shouldUseDisplayOverlay(OverlayRenderMode.AUTO, true, 34));
        assertFalse(OverlayRenderMode.shouldReElevateOnFod(OverlayRenderMode.AUTO, true, 34));

        // HyperOS on Android 13 (API 33) falls back to ReElevate
        assertEquals(OverlayRenderMode.RE_ELEVATE,
            OverlayRenderMode.resolveEffective(OverlayRenderMode.AUTO, true, 33));
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlay(OverlayRenderMode.AUTO, true, 33));
        assertTrue(OverlayRenderMode.shouldReElevateOnFod(OverlayRenderMode.AUTO, true, 33));

        // Non-HyperOS ROMs (Pixel, Samsung, AOSP) keep Standard by default
        assertEquals(OverlayRenderMode.STANDARD,
            OverlayRenderMode.resolveEffective(OverlayRenderMode.AUTO, false, 34));
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlay(OverlayRenderMode.AUTO, false, 34));
        assertFalse(OverlayRenderMode.shouldReElevateOnFod(OverlayRenderMode.AUTO, false, 34));
    }

    @Test
    public void overlayRenderMode_explicitModesAndNormalization() {
        assertEquals(OverlayRenderMode.AUTO, OverlayRenderMode.normalize(-1));
        assertEquals(OverlayRenderMode.AUTO, OverlayRenderMode.normalize(99));

        // Explicit DISPLAY_OVERLAY degrades cleanly on API 33
        assertEquals(OverlayRenderMode.STANDARD,
            OverlayRenderMode.resolveEffective(OverlayRenderMode.DISPLAY_OVERLAY, false, 33));
        assertEquals(OverlayRenderMode.DISPLAY_OVERLAY,
            OverlayRenderMode.resolveEffective(OverlayRenderMode.DISPLAY_OVERLAY, false, 34));

        // AROUND_STOCK hides custom icon and enables outward halo, using DisplayOverlay on API 34+
        assertTrue(OverlayRenderMode.shouldHideCustomIcon(OverlayRenderMode.AROUND_STOCK));
        assertTrue(OverlayRenderMode.shouldUseAroundStockHalo(OverlayRenderMode.AROUND_STOCK));
        assertTrue(OverlayRenderMode.shouldUseDisplayOverlay(OverlayRenderMode.AROUND_STOCK, true, 34));
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlay(OverlayRenderMode.AROUND_STOCK, true, 33));
        assertFalse(OverlayRenderMode.shouldHideCustomIcon(OverlayRenderMode.AUTO));

        for (int i = 0; i < OverlayRenderMode.COUNT; i++) {
            assertFalse(OverlayRenderMode.shortName(i, true).isEmpty());
            assertFalse(OverlayRenderMode.shortName(i, false).isEmpty());
            assertFalse(OverlayRenderMode.description(i, true).isEmpty());
            assertFalse(OverlayRenderMode.description(i, false).isEmpty());
        }
    }

    @Test
    public void diagnosticsBuffer_detectsWindowsAboveOursAndFormatsReport() {
        assertTrue(LockscreenDiagnosticsBuffer.isWindowAboveOurs(33, 31, false));
        assertFalse(LockscreenDiagnosticsBuffer.isWindowAboveOurs(31, 31, false));
        assertFalse(LockscreenDiagnosticsBuffer.isWindowAboveOurs(33, 31, true));
        assertFalse(LockscreenDiagnosticsBuffer.isWindowAboveOurs(33, -1, false));

        LockscreenDiagnosticsBuffer buf = new LockscreenDiagnosticsBuffer();
        buf.onSessionStart(1_000L);
        buf.setActiveRenderPath("display-overlay-sc", 1_050L);

        LockscreenDiagnosticsBuffer.WindowSnap ours = new LockscreenDiagnosticsBuffer.WindowSnap(
            "GlassFP", "com.custom.glassfp", 4, 31, 0, 0, 1080, 2400, true, false, "OURS");
        LockscreenDiagnosticsBuffer.WindowSnap gxzw = new LockscreenDiagnosticsBuffer.WindowSnap(
            "gxzw_icon", "com.android.systemui", 3, 33, 440, 1900, 640, 2100, false, true, "ICON");
        LockscreenDiagnosticsBuffer.WindowSnap keyguard = new LockscreenDiagnosticsBuffer.WindowSnap(
            "NotificationShade", "com.android.systemui", 3, 17, 0, 0, 1080, 2400, false, false, "NONE");

        buf.recordWindowSnapshot(1_200L, "windows-changed", 31, Arrays.asList(keyguard, ours, gxzw));

        List<LockscreenDiagnosticsBuffer.WindowSnap> above = buf.windowsAboveOurs();
        assertEquals(1, above.size());
        assertEquals("gxzw_icon", above.get(0).title);

        String report = buf.formatReport("App: 2.9.2-nonroot\nDevice: Xiaomi / Redmi / test");
        assertTrue(report.contains("Active render path: display-overlay-sc"));
        assertTrue(report.contains("Windows ABOVE ours (1)"));
        assertTrue(report.contains("gxzw_icon"));
        assertTrue(report.contains("[ABOVE_OURS]"));
        assertTrue(report.contains("L33 SYSTEM(3)"));
        // Sorted descending by layer: L33 appears before L17 in Last Lockscreen Windows
        int idx33 = report.lastIndexOf("L33 SYSTEM(3)");
        int idx17 = report.lastIndexOf("L17 SYSTEM(3)");
        assertTrue(idx33 >= 0 && idx17 > idx33);
    }

    @Test
    public void diagnosticsBuffer_ringBufferCapsEvents() {
        LockscreenDiagnosticsBuffer buf = new LockscreenDiagnosticsBuffer();
        assertEquals(150, LockscreenDiagnosticsBuffer.MAX_EVENTS);
        for (int i = 0; i < 180; i++) {
            buf.recordEvent(1_000L + i * 10L, "GATE", "evt-" + i);
        }
        assertEquals(LockscreenDiagnosticsBuffer.MAX_EVENTS, buf.eventCount());
        String report = buf.formatReport("Header");
        assertFalse(report.contains("evt-0\n"));
        assertTrue(report.contains("evt-179"));
        buf.clear();
        assertEquals(0, buf.eventCount());
        assertTrue(buf.windowsAboveOurs().isEmpty());
    }

    @Test
    public void overlayRenderMode_postUnlockAndAutoFallbackAndWatchdog() {
        // Never use DisplayOverlaySurface after unlock (home screen has no FOD window)
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlayNow(
            OverlayRenderMode.AUTO, true, 34, false, false));
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlayNow(
            OverlayRenderMode.DISPLAY_OVERLAY, true, 34, false, false));

        // While locked on HyperOS API 34+, DisplayOverlay is enabled unless runtime fallback tripped
        assertTrue(OverlayRenderMode.shouldUseDisplayOverlayNow(
            OverlayRenderMode.AUTO, true, 34, true, false));
        assertFalse(OverlayRenderMode.shouldUseDisplayOverlayNow(
            OverlayRenderMode.AUTO, true, 34, true, true));

        // Watchdog stall threshold is strictly > 500ms
        assertFalse(OverlayRenderMode.isFrameStalled(1_000L, 1_500L));
        assertTrue(OverlayRenderMode.isFrameStalled(1_000L, 1_501L));

        // Hard safety timeout bounded to [2000, 8000]
        assertEquals(2_000L, OverlayRenderMode.computeHardTimeoutMs(200L));
        assertEquals(2_550L, OverlayRenderMode.computeHardTimeoutMs(1_350L));
        assertEquals(8_000L, OverlayRenderMode.computeHardTimeoutMs(20_000L));
    }

    @Test
    public void diagnosticsBuffer_capturesAllSignalsAndPreUnlockDeltaAndWarnings() {
        LockscreenDiagnosticsBuffer buf = new LockscreenDiagnosticsBuffer();
        buf.onSessionStart(10_000L);
        buf.recordWatcherTouch(10_500L, "OUTSIDE", 0f, 0f, false, "obf-hyperos-ignored");
        buf.recordA11yEvent(10_600L, "com.android.systemui", 2048, "android.widget.FrameLayout", 4);
        buf.recordA11yEvent(10_650L, "com.android.systemui", 2048, "android.widget.FrameLayout", 4);
        buf.recordScannerNodeDump(10_700L, "watcher-touch",
            Arrays.asList("ImageView id=com.android.systemui:id/lock_icon [440,2000-640,2200] vis=true"));
        buf.recordHbmReading(10_800L, "brightness", "val=255 enabled=true", true);
        buf.recordUnlock(11_250L, "unlocked; scannerTouched=false animActive=false bouncer=false");

        assertEquals(1, buf.sessionWatcherTouches());
        assertEquals(2, buf.sessionA11yEvents());
        assertEquals(1, buf.sessionScannerNodes());
        assertEquals(1, buf.sessionHbmReadings());
        assertEquals(750L, buf.lastPreUnlockDeltaMs());

        String report = buf.formatReport("Header");
        assertTrue(report.contains("Сигналы до разблокировки: watcher 1 / a11y-events 2 / scanner-nodes 1 / hbm 1"));
        assertTrue(report.contains("за 0.75s до unlock"));
        assertTrue(report.contains("systemui WINDOW_CONTENT_CHANGED(cct=4) FrameLayout x2"));
        assertTrue(report.contains("com.android.systemui:id/lock_icon"));
        assertTrue(report.contains("[TOUCH] OUTSIDE (0,0) REJECT reason=obf-hyperos-ignored"));
        assertTrue(report.contains("[HBM] brightness val=255 enabled=true -> TRIGGER"));

        // No [OURS] [OURS] duplication
        LockscreenDiagnosticsBuffer.WindowSnap ours = new LockscreenDiagnosticsBuffer.WindowSnap(
            "", "com.custom.glassfp", 4, 1, 0, 0, 1, 1, true, false, "OURS");
        assertFalse(ours.formatLine().contains("[OURS] [OURS]"));

        // Config warnings
        List<String> hyperBad = LockscreenDiagnosticsBuffer.buildConfigWarnings(
            true, false, DetectionMode.UNLOCK_ONLY, false);
        assertEquals(2, hyperBad.size());
        assertTrue(LockscreenDiagnosticsBuffer.buildConfigWarnings(
            true, true, DetectionMode.AUTO, true).isEmpty());
        assertTrue(LockscreenDiagnosticsBuffer.buildConfigWarnings(
            false, false, DetectionMode.AUTO, false).isEmpty());
    }

    @Test
    public void fodWindowMatcher_keyguardNodeIdsAndDiagBand() {
        assertTrue(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/lock_icon"));
        assertTrue(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/miui_gxzw_icon"));
        assertTrue(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/udfps_view"));
        assertTrue(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/device_entry_icon"));
        assertFalse(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/clock_view"));
        assertFalse(FodWindowMatcher.isKeyguardFingerprintNodeId("com.android.systemui:id/settings_fod"));

        assertTrue(FodWindowMatcher.overlapsScannerBandForDiag(480, 2050, 600, 2200, 540, 2138, 1080, 2400));
        // Full-screen container is excluded
        assertFalse(FodWindowMatcher.overlapsScannerBandForDiag(0, 0, 1080, 2400, 540, 2138, 1080, 2400));
    }
}
