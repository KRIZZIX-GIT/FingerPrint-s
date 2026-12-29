package com.custom.glassfp;

import org.junit.Test;


import static org.junit.Assert.*;

public class CompatAndWallpaperTest {

    @Test
    public void romClassification() {
        assertEquals(DeviceCompatProfile.RomFamily.EVOLUTION_X, DeviceCompatProfile.classify(
            36, "Google", "google", "BP4A", "google/shiba", "11.5", "", "", "", "", "", "", "", ""));
        assertEquals(DeviceCompatProfile.RomFamily.NOTHING_OS, DeviceCompatProfile.classify(
            35, "Nothing", "Nothing", "Pong", "Nothing/Pong", "", "3.0", "", "", "", "", "", "", ""));
        // HyperOS/MIUI is no longer a supported ROM profile; it classifies as GENERIC and is flagged via isHyperOsMiui()
        assertEquals(DeviceCompatProfile.RomFamily.GENERIC, DeviceCompatProfile.classify(
            35, "Xiaomi", "Redmi", "x", "x", "", "", "", "OS2.0", "", "", "", "", ""));
        assertTrue(DeviceCompatProfile.isHyperOsMiui("", "OS2.0"));
        assertTrue(DeviceCompatProfile.isHyperOsMiui("V816", ""));
        assertFalse(DeviceCompatProfile.isHyperOsMiui("", ""));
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
        DeviceCompatProfile p = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.NOTHING_OS, "");
        assertTrue(p.strictUdfpsTouchStealing());
        assertTrue(p.matchesFingerprintKeyword("nt_udfps_view"));
        assertFalse(new DeviceCompatProfile(33, DeviceCompatProfile.RomFamily.GENERIC, "").strictUdfpsTouchStealing());
        assertTrue(DeviceCompatProfile.indicatesActiveScan("Fingerprint scanning"));
        assertFalse(DeviceCompatProfile.indicatesActiveScan("Lock screen"));
    }

    @Test
    public void scannerHitRadiusIsFixedAndIndependentOfEffectSize() throws Exception {
        assertEquals(89.25f, TouchDetectorOverlayService.computeScannerHitRadiusPx(420f / 160f), 0.01f);
        assertEquals(102f, TouchDetectorOverlayService.computeScannerHitRadiusPx(3f), 0.01f);
        assertEquals(72f, TouchDetectorOverlayService.computeScannerHitRadiusPx(1f), 0.01f);
        assertEquals(145f, TouchDetectorOverlayService.computeScannerHitRadiusPx(5f), 0.01f);

        java.io.File src = new java.io.File("src/main/java/com/custom/glassfp/TouchDetectorOverlayService.java");
        if (!src.exists()) src = new java.io.File("app/src/main/java/com/custom/glassfp/TouchDetectorOverlayService.java");
        String service = new String(java.nio.file.Files.readAllBytes(src.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        int start = service.indexOf("private boolean isPointNearScanner");
        int end = service.indexOf("private int[] getScreenSize", start);
        assertTrue(start >= 0 && end > start);
        String hitTest = service.substring(start, end);
        assertTrue(hitTest.contains("computeScannerHitRadiusPx"));
        assertFalse(hitTest.contains("effect_size"));
        assertFalse(hitTest.contains("icon_size"));
        assertFalse(hitTest.contains("\"size\""));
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

    @Test
    public void oneUiDetectionAndKeywords() {
        // One UI 6/7/8/9 via ro.build.version.sep even when ro.build.version.oneui is empty
        assertEquals(DeviceCompatProfile.RomFamily.ONE_UI, DeviceCompatProfile.classify(
            36, "samsung", "samsung", "BP4A", "samsung/dm3q", "", "", "", "", "", "", "", "", "", "170000"));
        assertEquals(DeviceCompatProfile.RomFamily.ONE_UI, DeviceCompatProfile.classify(
            36, "Unknown", "Unknown", "x", "x", "", "", "", "", "", "", "", "", "90000", ""));

        DeviceCompatProfile oneUi = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.ONE_UI, "");
        assertTrue(oneUi.strictUdfpsTouchStealing());
        assertEquals(TouchDetectorOverlayService.SCANNER_ULTRASONIC, oneUi.defaultScannerType());
        assertTrue(oneUi.matchesFingerprintKeyword("SecBiometricPromptView"));
        assertTrue(oneUi.matchesFingerprintKeyword("sem_fingerprint_icon"));

        DeviceCompatProfile pixel = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.EVOLUTION_X, "");
        assertEquals(TouchDetectorOverlayService.SCANNER_OPTICAL, pixel.defaultScannerType());
    }

    @Test
    public void credentialClickExcludesKeyguardAndFingerprint() {
        // Samsung One UI & AOSP lockscreen views must NEVER be blocked
        assertFalse(TouchDetectorOverlayService.isCredentialClick("com.android.systemui.statusbar.phone.SecKeyguardBottomAreaView", ""));
        assertFalse(TouchDetectorOverlayService.isCredentialClick("KeyguardIndicationTextView", "Keyguard"));
        assertFalse(TouchDetectorOverlayService.isCredentialClick("UdfpsKeyOverlay", "Fingerprint sensor"));
        assertFalse(TouchDetectorOverlayService.isCredentialClick("SecBiometricKeyView", "Отпечаток пальца"));

        // Real PIN/password/pattern keys must still be blocked
        assertTrue(TouchDetectorOverlayService.isCredentialClick("com.android.keyguard.NumPadKey", "5"));
        assertTrue(TouchDetectorOverlayService.isCredentialClick("SecNumPadButton", "digit 3"));
        assertTrue(TouchDetectorOverlayService.isCredentialClick("PasswordTextView", ""));
        assertTrue(TouchDetectorOverlayService.isCredentialClick("android.widget.Button", "Стереть"));
    }

    @Test
    public void obfuscatedOutsideCoords() {
        assertTrue(TouchDetectorOverlayService.isObfuscatedOutsideCoord(0f, 0f));
        assertTrue(TouchDetectorOverlayService.isObfuscatedOutsideCoord(1f, 1f));
        assertTrue(TouchDetectorOverlayService.isObfuscatedOutsideCoord(-1f, 0.5f));
        assertFalse(TouchDetectorOverlayService.isObfuscatedOutsideCoord(540f, 1750f));
        assertFalse(TouchDetectorOverlayService.isObfuscatedOutsideCoord(100f, 0f));
    }

    @Test
    public void customIconDecodeSizeAndCenterCrop() {
        assertArrayEquals(new int[]{512, 384}, LiquidDropView.computeTargetDecodeSize(4000, 3000, 512));
        assertArrayEquals(new int[]{384, 512}, LiquidDropView.computeTargetDecodeSize(3000, 4000, 512));
        assertArrayEquals(new int[]{256, 256}, LiquidDropView.computeTargetDecodeSize(256, 256, 512));

        // 16:9 image inside a 200x200 box centered at (500, 500) -> height=200, width=356
        int[] b = LiquidDropView.computeCenterCropBounds(500, 500, 100, 1600, 900);
        assertEquals(200, b[3] - b[1]);
        assertTrue((b[2] - b[0]) > 350 && (b[2] - b[0]) < 360);
        assertEquals(500, (b[0] + b[2]) / 2);
        assertEquals(500, (b[1] + b[3]) / 2);

        // Square image -> exact square bounds
        assertArrayEquals(new int[]{400, 400, 600, 600}, LiquidDropView.computeCenterCropBounds(500, 500, 100, 500, 500));
    }

    @Test
    public void iconCropBoundsZoomAndPan() {
        // Default zoom=1, offset=0 matches center-crop
        int[] base = LiquidDropView.computeCroppedBounds(500, 500, 100, 500, 500, 1f, 0f, 0f);
        assertArrayEquals(new int[]{400, 400, 600, 600}, base);

        // 2x zoom doubles width & height around center (500,500) -> 400x400 -> [300,300,700,700]
        int[] zoomed = LiquidDropView.computeCroppedBounds(500, 500, 100, 500, 500, 2f, 0f, 0f);
        assertArrayEquals(new int[]{300, 300, 700, 700}, zoomed);

        // Pan by (+0.25, -0.5) of box (200px) -> (+50, -100)
        int[] panned = LiquidDropView.computeCroppedBounds(500, 500, 100, 500, 500, 2f, 0.25f, -0.5f);
        assertArrayEquals(new int[]{350, 200, 750, 600}, panned);

        // Clamping extreme / NaN values
        assertEquals(IconCropDialog.MIN_ZOOM, IconCropDialog.clampZoom(0.1f), 0.001f);
        assertEquals(IconCropDialog.MAX_ZOOM, IconCropDialog.clampZoom(10f), 0.001f);
        assertEquals(1f, IconCropDialog.clampZoom(Float.NaN), 0.001f);
        assertEquals(0f, IconCropDialog.clampNormOffset(Float.NaN), 0.001f);
    }

    @Test
    public void resolveManualRomOverrideAndFallback() {
        DeviceCompatProfile auto = new DeviceCompatProfile(36, DeviceCompatProfile.RomFamily.EVOLUTION_X, "evo=11.5");

        assertSame(auto, DeviceCompatProfile.resolve(null, auto));
        assertSame(auto, DeviceCompatProfile.resolve("", auto));
        assertSame(auto, DeviceCompatProfile.resolve("AUTO", auto));
        assertSame(auto, DeviceCompatProfile.resolve("auto", auto));
        assertSame(auto, DeviceCompatProfile.resolve("UNKNOWN_ROM_XYZ", auto));
        assertFalse(auto.isManualOverride);

        DeviceCompatProfile oneUi = DeviceCompatProfile.resolve("ONE_UI", auto);
        assertEquals(DeviceCompatProfile.RomFamily.ONE_UI, oneUi.rom);
        assertEquals(36, oneUi.sdkInt);
        assertTrue(oneUi.isManualOverride);

        // Legacy saved "hyperos_miui" override gracefully falls back to auto-detected profile
        assertSame(auto, DeviceCompatProfile.resolve("hyperos_miui", auto));

        DeviceCompatProfile nothing = DeviceCompatProfile.resolve("NOTHING_OS", auto);
        assertEquals(DeviceCompatProfile.RomFamily.NOTHING_OS, nothing.rom);
        assertTrue(nothing.matchesFingerprintKeyword("nt_udfps_icon"));

        DeviceCompatProfile oplus = DeviceCompatProfile.resolve("OXYGEN_COLOR_OS", auto);
        assertEquals(DeviceCompatProfile.RomFamily.OXYGEN_COLOR_OS, oplus.rom);
        assertTrue(oplus.matchesFingerprintKeyword("OnScreenFingerprintView"));

        DeviceCompatProfile generic = DeviceCompatProfile.resolve("GENERIC", auto);
        assertEquals(DeviceCompatProfile.RomFamily.GENERIC, generic.rom);
        assertTrue(generic.matchesFingerprintKeyword("onscreenfingerprint"));
        assertTrue(generic.matchesFingerprintKeyword("sec_biometric"));
        assertTrue(generic.matchesFingerprintKeyword("fod"));
    }

    @Test
    public void allRomFamiliesHaveDisplayNamesAndKeywords() {
        for (DeviceCompatProfile.RomFamily rf : DeviceCompatProfile.RomFamily.values()) {
            DeviceCompatProfile p = new DeviceCompatProfile(35, rf, "");
            assertFalse(p.displayName(true).isEmpty());
            assertFalse(p.displayName(false).isEmpty());
            assertFalse(p.shortName(true).isEmpty());
            assertFalse(p.shortSummary(true).isEmpty());
            assertTrue(p.matchesFingerprintKeyword("udfps"));
            assertTrue(p.matchesFingerprintKeyword("fingerprint"));
        }
    }

    @Test
    public void failedFingerprintMessagesNeverBlockOverlay() {
        assertTrue(TouchDetectorOverlayService.isFailedFingerprintMessage("TextView", "", "Fingerprint not recognized"));
        assertTrue(TouchDetectorOverlayService.isFailedFingerprintMessage("KeyguardIndicationTextView", "Try again", ""));
        assertTrue(TouchDetectorOverlayService.isFailedFingerprintMessage("", "", "Отпечаток не распознан"));
        assertTrue(TouchDetectorOverlayService.isFailedFingerprintMessage("", "Попробуйте еще раз", ""));
        assertTrue(TouchDetectorOverlayService.isFailedFingerprintMessage("", "", "Finger moved too fast"));
        assertFalse(TouchDetectorOverlayService.isFailedFingerprintMessage("NumPadKey", "digit 5", "5"));

        // Ensure failed fingerprint views also don't trip isCredentialClick
        assertFalse(TouchDetectorOverlayService.isCredentialClick("KeyguardIndicationTextView", "Fingerprint not recognized"));
        assertFalse(TouchDetectorOverlayService.isCredentialClick("TextView", "Отпечаток не распознан"));
    }

    @Test
    public void precisionCoordClampingAndCenterX() {
        assertEquals(540, MainActivity.centerXForScreen(1080));
        assertEquals(720, MainActivity.centerXForScreen(1440));
        assertEquals(0, MainActivity.centerXForScreen(-10));

        assertEquals(0, MainActivity.clampCoord(-5, 0, 1080));
        assertEquals(1080, MainActivity.clampCoord(1200, 0, 1080));
        assertEquals(555, MainActivity.clampCoord(555, 0, 1080));
    }

    @Test
    public void animationCatalogEntriesAreValid() {
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        java.util.Set<String> english = new java.util.HashSet<>();
        assertTrue(AnimationCatalog.all().size() >= 20);
        for (AnimationCatalog.Entry e : AnimationCatalog.all()) {
            assertTrue("Duplicate ID " + e.id, ids.add(e.id));
            assertNotNull(e.ru);
            assertNotNull(e.en);
            assertFalse(e.ru.trim().isEmpty());
            assertFalse(e.en.trim().isEmpty());
            assertTrue("Duplicate name " + e.en, english.add(e.en));
            assertNotNull(e.category);
            assertTrue(java.util.Arrays.asList(AnimationCatalog.Category.values()).contains(e.category));
            assertSame(e, AnimationCatalog.findById(e.id));
            assertEquals(e.ru, e.title(true));
            assertEquals(e.en, e.title(false));
        }
        int filtered = 0;
        for (AnimationCatalog.Category c : AnimationCatalog.Category.values()) {
            assertFalse(AnimationCatalog.filter(c).isEmpty());
            for (AnimationCatalog.Entry e : AnimationCatalog.filter(c)) {
                assertEquals(c, e.category);
                filtered++;
            }
        }
        assertEquals(AnimationCatalog.all().size(), filtered);
        assertEquals(AnimationCatalog.all(), AnimationCatalog.filter(null));
    }

    @Test
    public void animationCatalogPreservesIdsAndFallbacks() {
        for (int id = 0; id <= 99; id++) {
            assertTrue(AnimationCatalog.contains(id));
            assertEquals(id, AnimationCatalog.findById(id).id);
            assertEquals(id >= 11, AnimationCatalog.isNewEffect(id));
        }
        assertEquals(0, LiquidDropView.MODE_COMBO);
        assertEquals(1, LiquidDropView.MODE_FULLSCREEN);
        assertEquals(2, LiquidDropView.MODE_RIPPLE);
        assertEquals(3, LiquidDropView.MODE_PRISM);
        assertEquals(4, LiquidDropView.MODE_FIRE);
        assertEquals(5, LiquidDropView.MODE_WIND);
        assertEquals(6, LiquidDropView.MODE_GRAVITY);
        assertEquals(7, LiquidDropView.MODE_LIGHTNING);
        assertEquals(8, LiquidDropView.MODE_EMOJI);
        assertEquals(9, LiquidDropView.MODE_SPRING);
        assertEquals(10, LiquidDropView.MODE_FROST);
        for (int invalid : new int[]{-1, 100, Integer.MIN_VALUE, Integer.MAX_VALUE}) {
            assertFalse(AnimationCatalog.contains(invalid));
            assertEquals(LiquidDropView.MODE_EMOJI, AnimationCatalog.findById(invalid).id);
            assertFalse(AnimationCatalog.isFullscreen(invalid));
            assertFalse(AnimationCatalog.isNewEffect(invalid));
        }
    }

    @Test
    public void animationCatalogCategoriesAndFullscreenFlags() {
        for (AnimationCatalog.Entry e : AnimationCatalog.all()) {
            boolean expected = e.id == 1 || (e.id >= 11 && e.id <= 16) || (e.id >= 42 && e.id <= 44) || (e.id >= 50 && e.id <= 53) || (e.id >= 62 && e.id <= 71) || (e.id >= 90 && e.id <= 93) || e.id == 95 || e.id == 96 || e.id == 98;
            assertEquals("Fullscreen flag for " + e.id, expected, e.fullscreen);
            assertEquals(expected, AnimationCatalog.isFullscreen(e.id));
            AnimationCatalog.Category category = expected ? AnimationCatalog.Category.FULLSCREEN
                : ((e.id >= 17 && e.id <= 21) || (e.id >= 31 && e.id <= 41) || (e.id >= 46 && e.id <= 49) || (e.id >= 54 && e.id <= 61) || (e.id >= 80 && e.id <= 89)) ? AnimationCatalog.Category.ROM
                : AnimationCatalog.Category.CUSTOM;
            assertEquals(category, e.category);
        }
        assertEquals(31, AnimationCatalog.filter(AnimationCatalog.Category.FULLSCREEN).size());
        assertEquals(38, AnimationCatalog.filter(AnimationCatalog.Category.ROM).size());
        assertEquals(31, AnimationCatalog.filter(AnimationCatalog.Category.CUSTOM).size());
    }

    @Test
    public void animationCatalogContainsAll80AndRomFamilies() {
        assertEquals(100, AnimationCatalog.all().size());
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (AnimationCatalog.Entry e : AnimationCatalog.all()) {
            assertTrue(ids.add(e.id));
            assertFalse(e.ru.trim().isEmpty());
            assertFalse(e.en.trim().isEmpty());
            assertNotNull(e.category);
        }
        String[] families = {"MIUI", "HyperOS", "OnePlus", "OxygenOS", "ColorOS", "Realme",
            "OriginOS", "iQOO", "HarmonyOS", "MagicOS", "One UI", "Nothing Glyph"};
        for (String family : families) {
            boolean found = false;
            for (AnimationCatalog.Entry e : AnimationCatalog.filter(AnimationCatalog.Category.ROM)) {
                if (e.en.contains(family)) found = true;
            }
            assertTrue("Missing ROM family " + family, found);
        }
        assertEquals("Sakura Petals", AnimationCatalog.findById(45).en);
        assertEquals("Simple / Minimal", AnimationCatalog.findById(30).en);
    }

    @Test
    public void animationTimingNormalAndGlobalSpeed() {
        AnimationTiming.Frame f = AnimationTiming.computeFrame(500, 1000, 1f, AnimationTiming.TAIL_NORMAL, 800);
        assertEquals(0.5f, f.progress, 0.0001f);
        assertEquals(1f, f.alpha, 0.0001f);
        assertFalse(f.finished);
        assertTrue(AnimationTiming.computeFrame(1000, 1000, 1f, 0, 800).finished);
        assertEquals(0.25f, AnimationTiming.computeFrame(500, 1000, 0.5f, 0, 800).progress, 0.0001f);
        assertFalse(AnimationTiming.computeFrame(1999, 1000, 0.5f, 0, 800).finished);
        assertTrue(AnimationTiming.computeFrame(2000, 1000, 0.5f, 0, 800).finished);
        assertEquals(0.5f, AnimationTiming.computeFrame(250, 1000, 2f, 0, 800).progress, 0.0001f);
        assertTrue(AnimationTiming.computeFrame(500, 1000, 2f, 0, 800).finished);
        assertEquals(0.5f, AnimationTiming.clampSpeed(0.1f), 0.0001f);
        assertEquals(2.5f, AnimationTiming.clampSpeed(9f), 0.0001f);
        assertEquals(1f, AnimationTiming.clampSpeed(Float.NaN), 0.0001f);
        assertEquals(0f, AnimationTiming.computeFrame(-10, 1000, 1f, 0, 800).progress, 0.0001f);
    }

    @Test
    public void animationTimingFadeOut() {
        int mode = AnimationTiming.TAIL_FADE_OUT;
        AnimationTiming.Frame before = AnimationTiming.computeFrame(799, 2000, 1f, mode, 800);
        assertEquals(1f, before.alpha, 0.0001f);
        assertEquals(1f, AnimationTiming.computeFrame(800, 2000, 1f, mode, 800).alpha, 0.0001f);
        assertEquals(0.75f, AnimationTiming.computeFrame(870, 2000, 1f, mode, 800).alpha, 0.0001f);
        AnimationTiming.Frame mid = AnimationTiming.computeFrame(940, 2000, 1f, mode, 800);
        assertEquals(0.5f, mid.alpha, 0.0001f);
        assertEquals(0.47f, mid.progress, 0.0001f);
        assertFalse(mid.finished);
        assertEquals(0.25f, AnimationTiming.computeFrame(1010, 2000, 1f, mode, 800).alpha, 0.0001f);
        AnimationTiming.Frame end = AnimationTiming.computeFrame(1080, 2000, 1f, mode, 800);
        assertEquals(0f, end.alpha, 0.0001f);
        assertTrue(end.finished);
        assertTrue(AnimationTiming.computeFrame(600, 500, 1f, mode, 800).finished);
    }

    @Test
    public void animationTimingSpeedUpTail() {
        int mode = AnimationTiming.TAIL_SPEED_UP;
        assertEquals(0.2f, AnimationTiming.computeFrame(400, 2000, 1f, mode, 800).progress, 0.0001f);
        assertEquals(0.4f, AnimationTiming.computeFrame(800, 2000, 1f, mode, 800).progress, 0.0001f);
        AnimationTiming.Frame f = AnimationTiming.computeFrame(900, 2000, 1f, mode, 800);
        assertEquals((800f + 100f * 2.8f) / 2000f, f.progress, 0.0001f);
        assertEquals(1f, f.alpha, 0.0001f);
        assertFalse(f.finished);
        float end = 800f + 1200f / 2.8f;
        assertFalse(AnimationTiming.computeFrame(end - 2f, 2000, 1f, mode, 800).finished);
        assertTrue(AnimationTiming.computeFrame(end + 2f, 2000, 1f, mode, 800).finished);
        assertEquals(300, AnimationTiming.normalizeDelay(0));
        assertEquals(2000, AnimationTiming.normalizeDelay(5000));
        assertEquals(800, AnimationTiming.normalizeDelay(820));
        assertEquals(AnimationTiming.TAIL_NORMAL, AnimationTiming.normalizeMode(99));
    }

    @Test
    public void iconPresetCatalogIsValid() {
        assertTrue(IconPresetCatalog.all().size() >= 12);
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        int rom = 0, custom = 0;
        for (IconPresetCatalog.Entry e : IconPresetCatalog.all()) {
            assertTrue(ids.add(e.id));
            assertNotNull(e.ru);
            assertNotNull(e.en);
            assertFalse(e.ru.trim().isEmpty());
            assertFalse(e.en.trim().isEmpty());
            assertSame(e, IconPresetCatalog.findById(e.id));
            if (e.rom) rom++; else custom++;
        }
        assertTrue(rom >= 8);
        assertTrue(custom >= 6);
        assertSame(IconPresetCatalog.all().get(0), IconPresetCatalog.findById(-1));
        assertSame(IconPresetCatalog.all().get(0), IconPresetCatalog.findById(999));
        assertEquals(0, LiquidDropView.ICON_NONE);
        assertEquals(1, LiquidDropView.ICON_SYMBOL);
        assertEquals(2, LiquidDropView.ICON_GIF);
        assertEquals(3, LiquidDropView.ICON_PRESET);
    }

    @Test
    public void newAnimationsAndIconsAreRegistered() {
        String[] anims = {"Honor Magic Aurora", "ROG Tactical Pulse", "One UI Liquid Wave", "Pixel Material Bloom",
            "Matrix Code Burst", "Golden Supernova", "Sakura Wind", "Chromatic Portal"};
        for (int i = 0; i < anims.length; i++) {
            assertEquals(anims[i], AnimationCatalog.findById(46 + i).en);
            assertTrue(AnimationCatalog.isNewEffect(46 + i));
        }
        assertEquals(40, IconPresetCatalog.all().size());
        for (int id = 0; id < 20; id++) assertEquals(id, IconPresetCatalog.findById(id).id);
        String[] icons = {"Pixel Obsidian", "One UI Midnight", "HyperOS Onyx", "OnePlus McLaren", "Nothing Dot Black",
            "Nothing Dot White", "Leica Ultra Gold", "Touch ID Crimson", "Arc Reactor", "Crimson Iris", "Tactical HUD",
            "Volt Bolt", "Hex Matrix", "Neon Visor", "Midnight Moon", "Diamond Prism", "Sakura Blossom", "Atomic Orbit",
            "Yin-Yang", "Polaris Star"};
        for (int i = 0; i < icons.length; i++) assertEquals(icons[i], IconPresetCatalog.findById(i).en);
        int[] cats = new int[3];
        for (IconPresetCatalog.Entry e : IconPresetCatalog.all()) cats[e.category]++;
        assertEquals(18, cats[IconPresetCatalog.CAT_ROM]);
        assertEquals(11, cats[IconPresetCatalog.CAT_GAMING]);
        assertEquals(11, cats[IconPresetCatalog.CAT_ART]);
        String src = ExtraAnimationShader.SOURCE;
        for (int m = 11; m <= 99; m++) assertTrue("shader mode " + m, src.contains("m == " + m + ")"));
    }

    @Test
    public void eightyAnimationsAreUniqueAndShaderIsFlat() {
        assertEquals(100, AnimationCatalog.all().size());
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        for (AnimationCatalog.Entry e : AnimationCatalog.all()) {
            assertTrue(ids.add(e.id));
            assertTrue(names.add(e.en));
        }
        for (int id = 0; id < 100; id++) assertTrue(ids.contains(id));
        String[] added = {"HyperOS Prism", "OxygenOS Nitro", "Nothing Glyph", "ColorOS Jade", "OriginOS Crystal",
            "HarmonyOS Halo Wave", "RedMagic Reactor", "Xperia Zen", "Solar Eclipse Corona", "Nebula Burst", "Ice Shatter",
            "Molten Ring", "Ocean Biolume", "Laser Grid", "Prism Shockwave", "Quantum Tunnel", "Phoenix Flame",
            "Emerald Vortex", "Hex Shield", "Audio Pulse", "Starburst Nova", "Liquid Mercury", "Cyber Crosshair",
            "Moonlight Mist", "Plasma Arcs", "Glass Pop"};
        assertEquals(26, added.length);
        for (int i = 0; i < added.length; i++) assertEquals(added[i], AnimationCatalog.findById(54 + i).en);
        String src = ExtraAnimationShader.SOURCE;
        assertFalse(src.contains("else if"));
        for (int m = 11; m <= 99; m++) assertTrue("shader mode " + m, src.contains("if (m == " + m + ")"));
        assertTrue(src.contains("(m >= 62 && m <= 71)"));
    }

    @Test
    public void opaqueIconCatalogHasSixteenIconsAndFallback() {
        assertEquals(40, IconPresetCatalog.all().size());
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        for (IconPresetCatalog.Entry e : IconPresetCatalog.all()) assertTrue(ids.add(e.id));
        for (int id = 0; id < 20; id++) assertTrue(ids.contains(id));
        for (int bad : new int[]{40, 41, 45, 47, 48, -1, 999, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            assertEquals(0, IconPresetCatalog.normalizeId(bad));
            assertEquals(0, IconPresetCatalog.findById(bad).id);
        }
        assertEquals(40, IconPresetCatalog.Renderer.BASE.length);
        for (int c : IconPresetCatalog.Renderer.BASE) {
            assertEquals("opaque base", 0xFF, (c >>> 24) & 0xFF);
        }
        assertTrue(IconPresetCatalog.DISC_RADIUS >= 0.98f);
        String icons = readSource("IconPresetCatalog.java");
        assertTrue(icons.contains("c.drawCircle(0f, 0f, DISC_RADIUS, paint);"));
    }


    @Test
    public void hundredAnimationsAreUniqueAndShaderIsFlat() {
        assertEquals(100, AnimationCatalog.all().size());
        java.util.Set<Integer> ids = new java.util.HashSet<>();
        java.util.Set<String> names = new java.util.HashSet<>();
        java.util.Set<String> ruNames = new java.util.HashSet<>();
        for (AnimationCatalog.Entry e : AnimationCatalog.all()) {
            assertTrue(ids.add(e.id));
            assertTrue("Duplicate name " + e.en, names.add(e.en));
            assertTrue("Duplicate RU name " + e.ru, ruNames.add(e.ru));
        }
        for (int id = 0; id < 100; id++) assertTrue(ids.contains(id));
        String[] added = {"Flyme Halo", "Nubia Starwave", "Hello UI Ripple", "Nothing Matrix 3", "Pixel Tensor Glow",
            "S25 Sonic Ring", "Leica Lens Flare", "OnePlus Glacial", "iQOO Monster Bolt", "POCO Hyper Surge",
            "Sakura Moonburst", "Cyber Glitch Rip", "Aurora Curtain", "Event Horizon", "Electric Lotus",
            "Retro CRT Scan", "Stained Glass", "Neon Origami", "Meteor Shower", "Biolume Pulse"};
        assertEquals(20, added.length);
        for (int i = 0; i < added.length; i++) {
            AnimationCatalog.Entry e = AnimationCatalog.findById(80 + i);
            assertEquals(added[i], e.en);
            AnimationCatalog.Category expected = i < 10 ? AnimationCatalog.Category.ROM
                : (e.fullscreen ? AnimationCatalog.Category.FULLSCREEN : AnimationCatalog.Category.CUSTOM);
            assertEquals(expected, e.category);
        }
        for (int id : new int[]{90, 91, 92, 93, 95, 96, 98}) assertTrue("fullscreen " + id, AnimationCatalog.isFullscreen(id));
        for (int id : new int[]{94, 97, 99}) assertFalse("local " + id, AnimationCatalog.isFullscreen(id));
        String src = ExtraAnimationShader.SOURCE;
        assertFalse(src.contains("else if"));
        for (int m = 11; m <= 99; m++) assertTrue("shader mode " + m, src.contains("if (m == " + m + ")"));
        assertTrue(src.contains("(m >= 90 && m <= 93)"));
    }

    @Test
    public void diverseOpaqueIconCatalogHasTwentyIcons() {
        assertEquals(40, IconPresetCatalog.all().size());
        assertEquals(40, IconPresetCatalog.COUNT);
        String[] icons = {"Pixel Obsidian", "One UI Midnight", "HyperOS Onyx", "OnePlus McLaren", "Nothing Dot Black",
            "Nothing Dot White", "Leica Ultra Gold", "Touch ID Crimson", "Arc Reactor", "Crimson Iris", "Tactical HUD",
            "Volt Bolt", "Hex Matrix", "Neon Visor", "Midnight Moon", "Diamond Prism", "Sakura Blossom", "Atomic Orbit",
            "Yin-Yang", "Polaris Star"};
        java.util.Set<String> names = new java.util.HashSet<>();
        for (int i = 0; i < icons.length; i++) {
            assertEquals(icons[i], IconPresetCatalog.findById(i).en);
            assertTrue(names.add(icons[i]));
        }
        int[] cats = new int[3];
        for (IconPresetCatalog.Entry e : IconPresetCatalog.all()) cats[e.category]++;
        assertEquals(18, cats[IconPresetCatalog.CAT_ROM]);
        assertEquals(11, cats[IconPresetCatalog.CAT_GAMING]);
        assertEquals(11, cats[IconPresetCatalog.CAT_ART]);
        for (int bad : new int[]{40, 41, 47, 48, -1, 999, Integer.MAX_VALUE, Integer.MIN_VALUE}) {
            assertEquals(0, IconPresetCatalog.normalizeId(bad));
        }
        assertEquals(40, IconPresetCatalog.Renderer.BASE.length);
        for (int c : IconPresetCatalog.Renderer.BASE) assertEquals("opaque base", 0xFF, (c >>> 24) & 0xFF);
        String iconsSrc = readSource("IconPresetCatalog.java");
        assertTrue(iconsSrc.contains("c.drawCircle(0f, 0f, DISC_RADIUS, paint);"));
        for (int id = 0; id < 39; id++) assertTrue("case " + id, iconsSrc.contains("case " + id + ":"));
    }

    @Test
    public void emojiAnimationSettingsRowIsContextual() {
        String main = readSource("MainActivity.java");
        assertTrue(main.contains("emojiSettingsRow = HomeUi.heroRow("));
        assertTrue(main.contains("tr(\"Настройка анимации\", \"Animation settings\")"));
        assertTrue(main.contains("emojiSettingsRow.setVisibility(animMode == LiquidDropView.MODE_EMOJI ? View.VISIBLE : View.GONE)"));
        assertTrue(main.contains("emojiSettingsRow.setOnClickListener(v -> showEmojiBurstDialog())"));
        int icon = main.indexOf("iconSubtitle = iconSub[0];");
        int emoji = main.indexOf("emojiSettingsRow = HomeUi.heroRow(");
        int tiles = main.indexOf("HomeUi.tile(this, \"⌖\"");
        assertTrue(icon > 0 && emoji > icon && tiles > emoji);
        assertTrue(main.contains("Configure emoji particles"));
        assertTrue(main.contains("emoji_burst_set"));
        assertTrue(main.contains("emoji_trail"));
        for (String preset : new String[]{"👻 ✨ ✦ 💫 🫧", "🔥 ⚡ 💥 ✨", "🌸 🦋 ✨ 💗", "❄️ 💎 ✦ 🩵", "💀 👾 ⚡ 🟣"}) {
            assertTrue("preset " + preset, main.contains(preset));
        }
        assertTrue(main.contains("tr(\"Вихрь\", \"Vortex\")"));
        assertTrue(main.contains("tr(\"Вверх\", \"Rise\")"));
    }

    private static String readSource(String name) {
        java.io.File f = new java.io.File("src/main/java/com/custom/glassfp/" + name);
        if (!f.exists()) f = new java.io.File("app/src/main/java/com/custom/glassfp/" + name);
        try {
            return new String(java.nio.file.Files.readAllBytes(f.toPath()), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }
}
