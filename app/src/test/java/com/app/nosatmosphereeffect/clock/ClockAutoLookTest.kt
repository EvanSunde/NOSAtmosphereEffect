package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockAutoLookTest {
    private val sky = 0xFF6FA8DC.toInt()

    @Test fun `bright calm sky gets deep ink`() {
        val look = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.85f, 0.04f), 0.15f)
        assertTrue(ClockColor.luma(look.ink) < 0.3f)
        assertEquals(ClockFill.GRADIENT, look.finish.fill)
    }

    @Test fun `dark scene gets light ink`() {
        val look = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.12f, 0.05f), 0.15f)
        assertTrue(ClockColor.luma(look.ink) > 0.7f)
    }

    @Test fun `busy backdrop gets a shadow and more weight`() {
        val calm = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.5f, 0.05f), 0.15f)
        val busy = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.5f, 0.3f), 0.15f)
        assertEquals(ClockFill.SHADOW, busy.finish.fill)
        assertTrue(busy.weight > calm.weight)
        assertTrue(busy.finish.strength >= calm.finish.strength)
    }

    @Test fun `a big clock over calm space goes thinner`() {
        val small = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.2f, 0.04f), 0.15f)
        val big = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.2f, 0.04f), 0.3f)
        assertTrue(big.weight < small.weight)
    }

    @Test fun `grey photo keeps a neutral clock`() {
        val look = ClockAutoLook.lookFor(0xFF808080.toInt(), ClockAutoLook.Backdrop(0.2f, 0.04f), 0.15f)
        assertTrue(ClockColor.toHsl(look.ink)[1] < 0.05f)
    }

    @Test fun `backdrop measures mean and spread`() {
        val flat = ClockAutoLook.backdrop(4, 4, { it.toFloat() }, { it.toFloat() }) { _, _ -> 0.7f }
        assertEquals(0.7f, flat.luma, 1e-4f)
        assertEquals(0f, flat.busyness, 1e-3f)
        val stripes = ClockAutoLook.backdrop(4, 4, { it.toFloat() }, { it.toFloat() }) { x, _ ->
            if (x.toInt() % 2 == 0) 0f else 1f
        }
        assertEquals(0.5f, stripes.luma, 1e-4f)
        assertTrue(stripes.busyness > 0.4f)
    }

    @Test fun `night softens a light clock`() {
        val day = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.15f, 0.04f), 0.15f)
        val night = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.15f, 0.04f), 0.15f, night = true)
        assertTrue(ClockColor.luma(night.ink) < ClockColor.luma(day.ink))
        assertTrue(ClockAutoLook.isNight(23) && ClockAutoLook.isNight(3) && !ClockAutoLook.isNight(12))
    }

    @Test fun `charging fills the digits to the battery level`() {
        val look = ClockAutoLook.lookFor(sky, ClockAutoLook.Backdrop(0.15f, 0.04f), 0.15f, chargingPercent = 60)
        assertEquals(ClockFill.LEVEL, look.finish.fill)
        assertEquals(0.6f, look.finish.strength, 1e-4f)
    }

    @Test fun `level fill colours the bottom and leaves the top`() {
        val height = 100
        val pixels = IntArray(height) { (255 shl 24) or 0xFFFFFF }
        ClockFinishPainter.apply(
            pixels, IntArray(height), 1, height, 0f, 0f, 1f, height.toFloat(), false,
            ClockFinish(ClockFill.LEVEL, 0xFF00FF00.toInt(), 0.3f), 0xFFFFFFFF.toInt()
        )
        assertEquals(0xFFFFFF, pixels[20] and 0xFFFFFF)
        assertEquals(0x00FF00, pixels[95] and 0xFFFFFF)
    }

    @Test fun `the subject costs space`() {
        assertTrue(ClockAutoLook.spaceScore(0.5f, 0.2f, 0f) > ClockAutoLook.spaceScore(0.5f, 0.2f, 0.2f))
    }
}
