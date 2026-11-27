package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoClockPlacementTest {
    private val preferred = ClockPlacement(0.5f, 0.17f, 0.15f, 1f)
    private val viewport = ClockSceneViewport(0f, 1f, 0f, 1f)

    @Test fun `keeps the chosen location before subject analysis`() {
        val scene = ClockScene(0.5f, null, 0, 0)
        assertEquals(preferred, AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f))
    }

    @Test fun `moves away from a subject occupying the preferred clock area`() {
        val grid = ByteArray(100 * 200) { index ->
            val x = index % 100
            val y = index / 100
            if (x in 32..68 && y in 24..70) 255.toByte() else 0
        }
        val scene = ClockScene(0.5f, grid, 100, 200)
        val result = AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f)
        assertTrue(result != preferred)
        val initial = ClockBoxPlacement.contentBox(preferred, 1.4f, 0.5f)
        val fitted = ClockBoxPlacement.contentBox(result, 1.4f, 0.5f)
        assertTrue(AutoClockPlacement.coverage(fitted, scene, viewport) <
            AutoClockPlacement.coverage(initial, scene, viewport))
        assertTrue(fitted.left >= 0f && fitted.right <= 1f && fitted.top >= 0f && fitted.bottom <= 1f)
    }

    @Test fun `oversized clock keeps room for motion at a screen edge`() {
        val requested = ClockPlacement(0.99f, 0.98f, 0.45f, 2.2f)
        val fit = AutoClockPlacement.fit(requested, 0.42f, 1.4f, 0.07f, 0.04f, 0.24f)
        val box = ClockBoxPlacement.contentBox(fit, 1.4f, 0.42f)
        assertTrue(fit.height < requested.height)
        assertEquals(requested.widthScale, fit.widthScale, 0f)
        assertTrue(box.left - box.width * 0.07f >= 0f)
        assertTrue(box.right + box.width * 0.07f <= 1f)
        assertTrue(box.top - box.height * 0.04f >= 0f)
        assertTrue(box.bottom + box.height * 0.24f <= 1f)
    }

    @Test fun `date stays clear of the animated clock and fits a long weekday`() {
        val clock = ClockBoxRect(0.16f, 0.12f, 0.78f, 0.34f)
        val date = AutoClockPlacement.date(
            AtmosphereClockPolicy.DEFAULT_DATE_PLACEMENT,
            clock, null, viewport, 0.44f, 28f, 0.04f, 0.24f
        )
        val box = ClockBoxPlacement.contentBox(date, 28f, 0.44f)
        assertTrue(box.left >= 0f && box.right <= 1f)
        assertTrue(box.top >= 0f && box.bottom <= 1f)
        assertTrue(box.bottom < clock.top || box.top > clock.bottom + clock.height * 0.24f)
    }
}
