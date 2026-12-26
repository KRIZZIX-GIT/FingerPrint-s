package com.custom.glassfp;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class CompatAndWallpaperTest {

    @Test
    public void romClassification() {
        assertEquals(DeviceCompatProfile.RomFamily.EVOLUTION_X, DeviceCompatProfile.classify(
            36, "Google", "google", "BP4A", "google/shiba", "11.5", "", "", "", "", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.NOTHING_OS, DeviceCompatProfile.classify(
            35, "Nothing", "Nothing", "Pong", "Nothing/Pong", "", "3.0", "", "", "", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.HYPEROS_MIUI, DeviceCompatProfile.classify(
            35, "Xiaomi", "Redmi", "x", "x", "", "", "", "OS2.0", "", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.OXYGEN_COLOR_OS, DeviceCompatProfile.classify(
            35, "OnePlus", "OnePlus", "x", "x", "", "", "", "", "V15", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.ONE_UI, DeviceCompatProfile.classify(
            35, "samsung", "samsung", "x", "x", "", "", "", "", "", "", "", "", "70000"));
        assertEquals(DeviceCompatProfile.RomFamily.LINEAGE_CUSTOM, DeviceCompatProfile.classify(
            35, "Google", "google", "x", "x", "", "", "", "", "", "22.1", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.PIXEL_AOSP, DeviceCompatProfile.classify(
            36, "Google", "google", "x", "x", "", "", "", "", "", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.GENERIC, DeviceCompatProfile.classify(
            34, "Acme", "acme", "x", "x", "", "", "", "", "", "", "", "", ""));
    }

    @Test
    public void strictProfileAndKeywords() {
        DeviceCompatProfile p = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.HYPEROS_MIUI, "");
        assertTrue(p.strictUdfpsTouchStealing());
        assertTrue(p.matchesFingerprintKeyword("MiuiGxzwIconView"));
        assertFalse(new DeviceCompatProfile(33, DeviceCompatProfile.RomFamily.GENERIC, "").strictUdfpsTouchStealing());
        assertTrue(DeviceCompatProfile.indicatesActiveScan("Fingerprint scanning"));
        assertFalse(DeviceCompatProfile.indicatesActiveScan("Lock screen"));
    }

    @Test
    public void rootPathSelectionPrefersLock() {
        List<String> c = WallpaperExtractor.rootCandidates(10);
        assertEquals("/data/system/users/10/wallpaper_lock", c.get(0));
        assertTrue(c.contains("/data/system/users/0/wallpaper"));
        assertEquals("/data/system/users/10/wallpaper",
            WallpaperExtractor.selectRootPath(c, "/data/system/users/10/wallpaper\n/data/system/users/0/wallpaper_lock\n"));
        assertEquals("/data/system/users/0/wallpaper_lock",
            WallpaperExtractor.selectRootPath(c, "/data/system/users/0/wallpaper_lock\n"));
        assertNull(WallpaperExtractor.selectRootPath(c, ""));
        List<String> c0 = WallpaperExtractor.rootCandidates(0);
        assertEquals(4, c0.size());
    }

    @Test
    public void centerCropMath() {
        // Pixel 8 lock wallpaper 2373x2640 -> 1080x2400
        int[] r = WallpaperExtractor.centerCropRect(2373, 2640, 1080, 2400);
        float aspect = (float) (r[2] - r[0]) / (r[3] - r[1]);
        assertEquals(1080f / 2400f, aspect, 0.002f);
        assertEquals((2373 - (r[2] - r[0])) / 2, r[0]);
        assertEquals(0, r[1]);

        int[] wide = WallpaperExtractor.centerCropRect(4000, 2000, 1000, 2000);
        assertArrayEquals(new int[]{1500, 0, 2500, 2000}, wide);

        assertArrayEquals(new int[]{0, 0, 1080, 2400}, WallpaperExtractor.centerCropRect(1080, 2400, 1080, 2400));
    }
}
