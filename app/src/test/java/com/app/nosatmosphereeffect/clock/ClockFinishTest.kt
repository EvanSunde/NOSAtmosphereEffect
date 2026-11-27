package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockFinishTest {
    private val white = 0xFFFFFFFF.toInt()

    @Test fun `encode and decode round trip`() {
        val finish = ClockFinish(ClockFill.DUOTONE, 0xFF3366AA.toInt(), 0.25f)
        assertEquals(finish, ClockFinish.decode(finish.encode()))
        val auto = ClockFinish(ClockFill.SHADOW, ClockFinish.AUTO_SECONDARY, 0.8f)
        assertEquals(auto, ClockFinish.decode(auto.encode()))
    }

    @Test fun `garbage decodes to the plain default`() {
        assertEquals(ClockFinish.DEFAULT, ClockFinish.decode(null))
        assertEquals(ClockFinish.DEFAULT, ClockFinish.decode(""))
        assertEquals(ClockFill.SOLID, ClockFinish.decode("nonsense;zz;x").fill)
        assertEquals(1f, ClockFinish.decode("outline;auto;7").strength)
    }

    @Test fun `auto shadow is darker than a light clock`() {
        val shadow = ClockFinish.autoSecondary(ClockFill.SHADOW, white)
        assertTrue(ClockColor.luma(shadow) < 0.35f)
    }

    @Test fun `hsl round trip keeps the colour`() {
        val colour = 0xFF4D96FF.toInt()
        val hsl = ClockColor.toHsl(colour)
        val back = ClockColor.fromHsl(hsl[0], hsl[1], hsl[2])
        for (shift in intArrayOf(16, 8, 0)) {
            val a = (colour shr shift) and 0xFF
            val b = (back shr shift) and 0xFF
            assertTrue("channel $shift: $a vs $b", kotlin.math.abs(a - b) <= 2)
        }
    }

    @Test fun `outline hollows the inside of a stroke and keeps its edge`() {
        // A one-row field: outside, the edge, then deep inside a stroke.
        val pixels = intArrayOf(alpha(0f), alpha(0.5f), alpha(1f))
        ClockFinishPainter.apply(
            pixels, IntArray(3), 3, 1, 0f, 0f, 3f, 1f, false,
            ClockFinish(ClockFill.OUTLINE, strength = 0.5f), white
        )
        assertEquals(0, pixels[0] ushr 24)
        assertTrue("edge kept", pixels[1] ushr 24 >= 120)
        assertTrue("inside hollowed", pixels[2] ushr 24 < 127)
    }

    @Test fun `shadow casts ink where there was none`() {
        val width = 40
        val height = 40
        val pixels = IntArray(width * height)
        // A solid block in the top-left quarter.
        for (y in 0 until 10) for (x in 0 until 10) pixels[y * width + x] = alpha(1f) or 0xFFFFFF
        ClockFinishPainter.apply(
            pixels, IntArray(width * height), width, height, 0f, 0f, 10f, 300f, false,
            ClockFinish(ClockFill.SHADOW, 0xFF000000.toInt(), 1f), white
        )
        // Below-right of the block, beyond its own edge, now has dark ink:
        // at full strength the cast is offset by (8, 14) pixels.
        val cast = pixels[20 * width + 12]
        assertTrue("shadow present", cast ushr 24 > 127)
        assertTrue("shadow is dark", ClockColor.luma(cast) < 0.2f)
        // The block itself keeps its own colour.
        assertTrue(ClockColor.luma(pixels[2 * width + 2]) > 0.9f)
    }

    @Test fun `two-tone colours the minutes and leaves the hours`() {
        val width = 100
        val pixels = IntArray(width) { alpha(1f) or 0xFFFFFF }
        ClockFinishPainter.apply(
            pixels, IntArray(width), width, 1, 0f, 0f, width.toFloat(), 1f, false,
            ClockFinish(ClockFill.DUOTONE, 0xFFFF0000.toInt()), white
        )
        assertEquals(0xFFFFFF, pixels[10] and 0xFFFFFF)
        assertEquals(0xFF0000, pixels[90] and 0xFFFFFF)
    }

    private fun alpha(field: Float): Int = ((field * 255f).toInt() shl 24)
}
