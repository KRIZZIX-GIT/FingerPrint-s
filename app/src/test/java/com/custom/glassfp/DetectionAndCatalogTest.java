package com.custom.glassfp;

import org.junit.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.*;

/**
 * Unit tests for:
 *  - per-mode ExtraAnimationShader splitting (catalog crash fix),
 *  - 2-option DetectionMode choice ("Автоматически" / "Область нажатия"),
 *  - TouchAreaSpec geometry and mount conditions.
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
            assertTrue("mode " + m + " should be much smaller than monolithic (" + src.length() + ")",
                src.length() < 6_000);
            assertTrue("mode " + m + " must declare half4 main", src.contains("half4 main(float2 fragCoord)"));
            assertTrue("mode " + m + " must contain preamble uniforms", src.contains("uniform float uProgress;"));
            assertTrue("mode " + m + " must contain shared helpers", src.contains("float hash21("));
            assertTrue("mode " + m + " must end with closing brace", src.trim().endsWith("}"));
            assertBalancedBraces("mode " + m, src);
        }
    }

    @Test
    public void extraShader_outOfRangeModeFallsBackToFullSource() {
        assertEquals(ExtraAnimationShader.SOURCE, ExtraAnimationShader.sourceForMode(0));
        assertEquals(ExtraAnimationShader.SOURCE, ExtraAnimationShader.sourceForMode(10));
        assertEquals(ExtraAnimationShader.SOURCE, ExtraAnimationShader.sourceForMode(100));
        assertEquals(ExtraAnimationShader.SOURCE, ExtraAnimationShader.sourceForMode(-5));
    }

    @Test
    public void extraShader_eachModeProducesDistinctBody() {
        Set<String> unique = new HashSet<>();
        for (int m = 11; m <= 99; m++) {
            unique.add(ExtraAnimationShader.sourceForMode(m));
        }
        assertEquals("Every extra mode should have a distinct per-mode shader", 89, unique.size());
    }

    private static void assertBalancedBraces(String label, String src) {
        int depth = 0;
        for (int i = 0; i < src.length(); i++) {
            char c = src.charAt(i);
            if (c == '{') depth++;
            else if (c == '}') {
                depth--;
                assertTrue(label + " negative brace depth at " + i, depth >= 0);
            }
        }
        assertEquals(label + " unbalanced braces", 0, depth);
    }

    // ---------------------------------------------------------------- DetectionMode (2 options)

    @Test
    public void detectionMode_twoOptionsAndNormalization() {
        assertEquals(2, DetectionMode.ALL_MODES.length);
        assertEquals(DetectionMode.AUTO, DetectionMode.ALL_MODES[0]);
        assertEquals(DetectionMode.TOUCH_AREA, DetectionMode.ALL_MODES[1]);

        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(DetectionMode.AUTO));
        assertEquals(DetectionMode.TOUCH_AREA, DetectionMode.normalize(DetectionMode.TOUCH_AREA));
        // Legacy v2.9.4 value (4) upgrades cleanly to TOUCH_AREA
        assertEquals(DetectionMode.TOUCH_AREA, DetectionMode.normalize(4));
        // Removed modes (2, 3) and invalid values fall back to AUTO
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(2));
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(3));
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(-1));
        assertEquals(DetectionMode.AUTO, DetectionMode.normalize(99));

        assertTrue(DetectionMode.usesWatcher(DetectionMode.AUTO));
        assertFalse(DetectionMode.usesTouchArea(DetectionMode.AUTO));
        assertTrue(DetectionMode.usesTouchArea(DetectionMode.TOUCH_AREA));
        assertFalse(DetectionMode.usesWatcher(DetectionMode.TOUCH_AREA));
    }

    @Test
    public void detectionMode_labelsAndDescriptions() {
        assertEquals("Автоматически", DetectionMode.shortName(DetectionMode.AUTO, true));
        assertEquals("Область нажатия", DetectionMode.shortName(DetectionMode.TOUCH_AREA, true));
        assertEquals("Automatic", DetectionMode.shortName(DetectionMode.AUTO, false));
        assertEquals("Touch area", DetectionMode.shortName(DetectionMode.TOUCH_AREA, false));

        String ruAreaDesc = DetectionMode.description(DetectionMode.TOUCH_AREA, true);
        assertTrue("Russian touch-area description must warn about intercepting touches",
            ruAreaDesc.contains("перехватывает касания"));
        for (int m : DetectionMode.ALL_MODES) {
            assertFalse(DetectionMode.title(m, true).isEmpty());
            assertFalse(DetectionMode.title(m, false).isEmpty());
            assertFalse(DetectionMode.description(m, true).isEmpty());
            assertFalse(DetectionMode.description(m, false).isEmpty());
        }
    }

    // ---------------------------------------------------------------- TouchAreaSpec

    @Test
    public void touchAreaSpec_boundsClampAndMountRules() {
        TouchAreaSpec a = new TouchAreaSpec(540, 2138, 340);
        assertEquals(370, a.left());
        assertEquals(1968, a.top());
        assertTrue(a.contains(540, 2138));
        assertTrue(a.contains(370, 1968));
        assertFalse(a.contains(369, 2138));
        assertFalse(a.contains(540, 2400));

        assertEquals(TouchAreaSpec.MIN_SIZE, TouchAreaSpec.clampSize(10));
        assertEquals(TouchAreaSpec.MAX_SIZE, TouchAreaSpec.clampSize(9999));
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
}
