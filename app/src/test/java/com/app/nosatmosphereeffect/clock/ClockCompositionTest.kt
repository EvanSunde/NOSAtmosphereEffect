package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockCompositionTest {
    private val viewport = ClockSceneViewport(0f, 1f, 0f, 1f)

    @Test fun `adaptation round trips its new fields and reads old values`() {
        val value = ClockAdaptation(
            ClockAdaptation.Level.EXPRESSIVE, ClockAdaptation.Size.LARGE,
            ClockAdaptation.Composition.ARCH, keepTogether = true, pin = ClockAdaptation.Pin.MINUTES
        )
        assertEquals(value, ClockAdaptation.decode(value.encode()))
        // A value saved before composition existed.
        val old = ClockAdaptation.decode("subtle;small")
        assertEquals(ClockAdaptation.Composition.AUTO, old.composition)
        assertEquals(ClockAdaptation.Pin.NONE, old.pin)
    }

    @Test fun `keeping time together rules out the split`() {
        assertTrue(ClockAdaptation().allowsSplit)
        assertTrue(!ClockAdaptation(keepTogether = true).allowsSplit)
        assertTrue(!ClockAdaptation(composition = ClockAdaptation.Composition.ARCH).allowsSplit)
    }

    @Test fun `split layout opens a gap where the colon was`() {
        val gap = AdaptiveClockGlyphs.slotLeft(3, true) - (AdaptiveClockGlyphs.slotLeft(1, true) + 1f)
        assertTrue(gap >= AdaptiveClockGlyphs.SPLIT_GAP - 1e-4f)
        assertEquals(AdaptiveClockGlyphs.SPLIT_WIDTH, AdaptiveClockGlyphs.boxWidth(false, true), 1e-5f)
        // The one-row layout is unchanged.
        assertEquals(AdaptiveClockGlyphs.slotLeft(3), AdaptiveClockGlyphs.slotLeft(3, false), 0f)
        assertEquals(AdaptiveClockGlyphs.ROW_WIDTH, AdaptiveClockGlyphs.boxWidth(false), 0f)
    }

    @Test fun `layout records round trip`() {
        val record = ClockLayoutMemory.Record(
            fingerprint = ByteArray(36) { (it % 16).toByte() },
            variant = 4,
            kept = ClockLayoutMemory.Kept(
                ClockPlacement(0.4f, 0.2f, 0.16f, 1f), ClockAdaptation.Composition.STEPPED, split = false
            ),
            avoid = listOf(ClockBoxRect(0.1f, 0.2f, 0.3f, 0.4f))
        )
        assertEquals(record, ClockLayoutMemory.decode(ClockLayoutMemory.encode(record)))
        assertNull(ClockLayoutMemory.decode("garbage"))
    }

    @Test fun `similar photos match and different ones do not`() {
        val a = ByteArray(36) { 8 }
        val b = ByteArray(36) { if (it < 4) 9 else 8 }
        val c = ByteArray(36) { if (it < 18) 2 else 14 }
        assertTrue(ClockLayoutMemory.distance(a, b) <= 20)
        assertTrue(ClockLayoutMemory.distance(a, c) > 20)
    }

    @Test fun `variants step through placements and compositions`() {
        assertEquals(0, ClockLayoutVariants.placementRank(0))
        assertNull(ClockLayoutVariants.composition(0))
        assertEquals(1, ClockLayoutVariants.placementRank(1))
        assertNotNull(ClockLayoutVariants.composition(ClockLayoutVariants.PLACEMENTS))
        // Wraps around.
        assertEquals(ClockLayoutVariants.placementRank(0), ClockLayoutVariants.placementRank(ClockLayoutVariants.COUNT))
    }

    @Test fun `fingerprint follows the photo, not its resolution`() {
        fun scene(width: Int, height: Int) = ClockScene(
            0.5f, null, 0, 0,
            ByteArray(width * height) { i -> (if ((i % width) < width / 2) 20 else 220).toByte() },
            width, height
        )
        val small = scene(32, 64).fingerprint!!
        val large = scene(64, 128).fingerprint!!
        assertTrue(ClockLayoutMemory.distance(small, large) <= 6)
    }

    @Test fun `faces count as subject even without a mask`() {
        val scene = ClockScene(0.5f, null, 0, 0).withFaces(listOf(ClockBoxRect(0.4f, 0.3f, 0.6f, 0.45f)))
        assertTrue(scene.subjectKnown)
        assertEquals(1f, scene.subjectAt(0.5f, 0.38f), 0f)
        // Widened upwards for hair.
        assertEquals(1f, scene.faceAt(0.5f, 0.26f), 0f)
        assertEquals(0f, scene.subjectAt(0.1f, 0.9f), 0f)
    }

    @Test fun `the split gap may hold the subject`() {
        val box = ClockBoxRect(0.2f, 0.2f, 0.8f, 0.4f)
        val grid = ByteArray(100 * 100) { i -> if (i % 100 in 45..55) 255.toByte() else 0 }
        val scene = ClockScene(1f, grid, 100, 100)
        val whole = AutoClockPlacement.coverage(box, scene, viewport)
        val hole = 0.35f..0.65f
        val withGap = AutoClockPlacement.coverage(box, scene, viewport, hole)
        assertTrue(whole > 0f)
        assertEquals(0f, withGap, 1e-5f)
    }

    @Test fun `avoid areas push the clock away even without a subject`() {
        val preferred = ClockPlacement(0.5f, 0.17f, 0.15f, 1f)
        val scene = ClockScene(0.5f, null, 0, 0)
        val avoid = listOf(ClockBoxRect(0f, 0f, 1f, 0.4f))
        val result = AutoClockPlacement.choose(preferred, scene, viewport, 0.5f, 1.4f, avoid = avoid)
        val box = ClockBoxPlacement.contentBox(result, 1.4f, 0.5f)
        assertTrue("moved below the avoided band: top=${box.top}", box.top >= 0.3f)
    }
}
