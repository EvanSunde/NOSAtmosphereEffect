package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockStyleSuggestionsTest {
    private val swatches = listOf(0xFF2E86DE.toInt(), 0xFFF5A623.toInt(), 0xFF1B2631.toInt())

    @Test fun `a bright backdrop gets dark ink`() {
        val list = ClockStyleSuggestions.suggest(ClockStyleSuggestions.Backdrop(0.85f, 0.05f), swatches)
        val twoTone = list.first { it.finish.fill == ClockFill.DUOTONE }
        assertTrue(ClockColor.luma(twoTone.color) < 0.4f)
    }

    @Test fun `a dark backdrop gets light ink`() {
        val list = ClockStyleSuggestions.suggest(ClockStyleSuggestions.Backdrop(0.15f, 0.05f), swatches)
        val twoTone = list.first { it.finish.fill == ClockFill.DUOTONE }
        assertTrue(ClockColor.luma(twoTone.color) > 0.6f)
    }

    @Test fun `a busy backdrop leads with a shadow and drops the outline`() {
        val list = ClockStyleSuggestions.suggest(ClockStyleSuggestions.Backdrop(0.5f, 0.3f), swatches)
        assertTrue(list.first().finish.fill == ClockFill.SHADOW)
        assertFalse(list.any { it.finish.fill == ClockFill.OUTLINE_FILL })
    }

    @Test fun `works with no palette at all`() {
        val list = ClockStyleSuggestions.suggest(ClockStyleSuggestions.Backdrop(0.5f, 0.05f), emptyList())
        assertTrue(list.size >= 4)
        assertTrue(list.all { it.color ushr 24 == 0xFF })
    }
}
