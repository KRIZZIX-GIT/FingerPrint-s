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
        for (int i = 0; i < 60; i++) {
            buf.recordEvent(1_000L + i * 10L, "GATE", "evt-" + i);
        }
        assertEquals(LockscreenDiagnosticsBuffer.MAX_EVENTS, buf.eventCount());
        String report = buf.formatReport("Header");
        assertFalse(report.contains("evt-0\n"));
        assertTrue(report.contains("evt-59"));
        buf.clear();
        assertEquals(0, buf.eventCount());
        assertTrue(buf.windowsAboveOurs().isEmpty());
    }
}
