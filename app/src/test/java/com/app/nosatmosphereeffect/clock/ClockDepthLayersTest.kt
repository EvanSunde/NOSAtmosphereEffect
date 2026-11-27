package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockDepthLayersTest {
    @Test fun `auto puts only the less obscured overlapping half behind`() {
        assertTrue(ClockDepthLayers.AUTO.hidesHours(0.22f, 0.7f))
        assertFalse(ClockDepthLayers.AUTO.hidesMinutes(0.22f, 0.7f))
        assertFalse(ClockDepthLayers.AUTO.hidesHours(0.8f, 0.1f))
        assertTrue(ClockDepthLayers.AUTO.hidesMinutes(0.8f, 0.1f))
        assertFalse(ClockDepthLayers.AUTO.hidesHours(0f, 0f))
        assertFalse(ClockDepthLayers.AUTO.hidesMinutes(0f, 0f))
    }

    @Test fun `local depth grid follows the wallpaper crop`() {
        val scene = ClockScene(1f, ByteArray(32 * 32) { if (it % 32 >= 16) -1 else 0 }, 32, 32)
        val box = ClockBoxRect(0.25f, 0.2f, 0.75f, 0.6f)
        val grid = ClockDepthGrid.build(box, 4f, 3f, scene, ClockSceneViewport(0.1f, 0.8f, 0f, 1f))
        assertEquals(0, grid.at(0.5f, grid.row(1.5f)))
        assertEquals(255, grid.at(3.5f, grid.row(1.5f)))
    }

    @Test fun `depth hides only the selected half and keeps fully covered digits visible`() {
        val width = 360
        val height = 300
        val box = ClockBoxRect(0f, 0f, 1f, 1f)
        fun paint(layer: ClockDepthLayers, mask: (Int, Int) -> Boolean): IntArray {
            val grid = ByteArray(64 * 64) { i -> if (mask(i % 64, i / 64)) -1 else 0 }
            val face = AdaptiveClockFace().apply {
                adaptToSubject = false
                depthLayers = layer
                sceneSource.set(ClockScene(1f, grid, 64, 64))
            }
            face.step(box, 1f, 0L, animate = false)
            return IntArray(width * height).also {
                face.paint(it, width, height, 8f, 8f, 66f, listOf("88:88"), null, { null }, 0L)
            }
        }
        fun ink(pixels: IntArray, hours: Boolean): Int = pixels.indices.count {
            ((it % width < width / 2) == hours) && (pixels[it] ushr 24) >= 128
        }
        val stripe = { _: Int, y: Int -> y in 28..39 }
        val front = paint(ClockDepthLayers.FRONT, stripe)
        val split = paint(ClockDepthLayers.HOURS_BEHIND, stripe)
        assertTrue(ink(split, true) in 1 until ink(front, true))
        assertEquals(ink(front, false), ink(split, false))
        val covered = paint(ClockDepthLayers.BOTH_BEHIND) { _, _ -> true }
        assertTrue(front.contentEquals(covered))
    }
}
