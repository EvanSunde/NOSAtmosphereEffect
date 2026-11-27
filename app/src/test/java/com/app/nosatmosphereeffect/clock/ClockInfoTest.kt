package com.app.nosatmosphereeffect.clock

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClockInfoTest {
    @Test fun `round trips every kind`() {
        for (kind in ClockInfo.Kind.entries) {
            val info = ClockInfo(kind, if (kind == ClockInfo.Kind.TEXT) "Hello: world" else "")
            assertEquals(info, ClockInfo.decode(info.encode()))
        }
    }

    @Test fun `unknown or empty is none`() {
        assertEquals(ClockInfo.DEFAULT, ClockInfo.decode(null))
        assertEquals(ClockInfo.DEFAULT, ClockInfo.decode("weather"))
        assertTrue(ClockInfo.decode("text:").isNone)
    }

    @Test fun `custom text is one bounded line`() {
        val decoded = ClockInfo.decode("text:" + "a\nb".repeat(40))
        assertTrue(decoded.text.length <= ClockInfo.MAX_TEXT)
        assertTrue('\n' !in decoded.text)
    }
}
