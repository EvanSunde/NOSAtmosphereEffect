package com.app.nosatmosphereeffect.clock

import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockContourTest {
    @Test fun `a flat photo keeps the neutral shape`() {
        val fit = ClockContour.fit(1f, 1f, 3f, { _, _ -> 0f }, { _, _ -> 0.5f })
        assertEquals(ClockContour.NEUTRAL, fit)
    }

    @Test fun `a curved line bends the middle and changes the stroke style`() {
        val fit = ClockContour.fit(1f, 1f, 3f, { _, _ -> 0f }) { x, y ->
            val edge = 1.18f - 0.42f * (y - 1.53f) * (y - 1.53f)
            if (x >= edge) 1f else 0f
        }
        assertTrue(fit.shift(0.5f) > fit.shift(0f) + 0.08f)
        assertTrue(fit.shift(0.5f) > fit.shift(1f) + 0.08f)
        assertTrue(fit.width > 1f)
        assertTrue(fit.weight > 1f)
    }

    @Test fun `opposite subject silhouettes bend a digit in opposite directions`() {
        fun fit(left: Boolean) = ClockContour.fit(1f, 1f, 3f, { x, y ->
            if (y > 2.3f && (x < 1f) == left) 1f else 0f
        }, null)
        val left = fit(true)
        val right = fit(false)
        assertTrue(left.bottom > 0.12f)
        assertEquals(left.bottom, -right.bottom, 0.001f)
        assertEquals(0f, left.top, 0.001f)
        assertTrue(left.width < 1f)
        for (index in 0..20) {
            val offset = left.shift(index / 20f)
            val overhang = abs(offset) + (left.rowWidth(offset, 1f) - 1f) / 2f
            assertTrue(overhang <= ClockContour.MAX_OVERHANG + 0.001f)
        }
    }
}
