package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockAdaptationTest {
    private val preferred = ClockPlacement(0.5f, 0.17f, 0.15f, 1f)
    private val viewport = ClockSceneViewport(0f, 1f, 0f, 1f)

    @Test fun `round trips and tolerates garbage`() {
        for (level in ClockAdaptation.Level.entries) for (size in ClockAdaptation.Size.entries) {
            val value = ClockAdaptation(level, size)
            assertEquals(value, ClockAdaptation.decode(value.encode()))
        }
        assertEquals(ClockAdaptation.DEFAULT, ClockAdaptation.decode("nope;what"))
        assertEquals(ClockAdaptation.DEFAULT, ClockAdaptation.decode(null))
    }

    @Test fun `size scales the preferred height only`() {
        val large = ClockAdaptation(size = ClockAdaptation.Size.LARGE).preferred(preferred)
        assertEquals(preferred.height * 1.3f, large.height, 1e-5f)
        assertEquals(preferred.centerX, large.centerX, 0f)
    }

    @Test fun `bend scaling never passes the fitted maximum`() {
        val contour = ClockContour(top = 0.1f, middle = 0.2f, bottom = -0.15f)
        val subtle = contour.scaledBy(0.5f)
        assertEquals(0.1f, subtle.middle, 1e-5f)
        val expressive = contour.scaledBy(1.35f)
        assertTrue(expressive.middle <= 0.21f + 1e-5f)
        assertTrue(expressive.top > contour.top)
        assertEquals(ClockContour.NEUTRAL, ClockContour.NEUTRAL.scaledBy(1.35f))
    }

    @Test fun `auto depth does not flicker around its threshold`() {
        val auto = ClockDepthLayers.AUTO
        // 6% overlap: not enough to go behind from in front...
        assertFalse(auto.hidesHours(0.06f, 0f, wasHidden = false))
        // ...but not little enough to come forward once behind.
        assertTrue(auto.hidesHours(0.06f, 0f, wasHidden = true))
        assertTrue(auto.hidesHours(0.08f, 0f, wasHidden = false))
        assertFalse(auto.hidesHours(0.03f, 0f, wasHidden = true))
    }

    @Test fun `placement moves off a busy backdrop`() {
        val subject = ByteArray(100 * 200) { index ->
            val x = index % 100
            val y = index / 100
            if (x in 40..60 && y >= 170) 255.toByte() else 0
        }
        // Wide light/dark stripes over the left 62% of the photo, flat grey elsewhere.
        val light = ByteArray(64 * 128) { index ->
            val x = index % 64
            if (x < 40) (if ((x / 4) % 2 == 0) 0 else 255).toByte() else 128.toByte()
        }
        val scene = ClockScene(0.5f, subject, 100, 200, light, 64, 128)
        val result = AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f)
        assertTrue("moved right of ${preferred.centerX}: ${result.centerX}", result.centerX > preferred.centerX)
    }

    @Test fun `growth is only tried when allowed and up to the limit`() {
        val subject = ByteArray(100 * 200) { index ->
            if (index / 100 >= 185) 255.toByte() else 0
        }
        val scene = ClockScene(0.5f, subject, 100, 200)
        val plain = AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f)
        assertTrue(plain.height <= preferred.height + 1e-5f)
        val grown = AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f, allowGrow = true, maxGrow = 1.3f)
        assertTrue(grown.height > preferred.height)
        assertTrue(grown.height <= preferred.height * 1.3f + 1e-4f)
    }
}
