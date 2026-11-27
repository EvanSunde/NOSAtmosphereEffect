package com.app.nosatmosphereeffect.clock

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * "Adapt everything": the clock's look decided from what is behind it, the
 * way a phone maker's lock screen does — dark ink over a bright sky, light
 * ink over a dark scene, a shadow where the photo is busy, bold strokes where
 * it needs presence and thin ones when the clock is large over calm space.
 *
 * Pure: it is given the backdrop and the wallpaper's own colour and returns
 * the look, so it is decided once per image or placement (never per frame)
 * and is unit-tested without Android.
 */
internal object ClockAutoLook {

    /** What is behind the clock: mean luminance and its spread, both 0..1. */
    data class Backdrop(val luma: Float, val busyness: Float) {
        companion object {
            val UNKNOWN = Backdrop(0.5f, 0.08f)
        }
    }

    data class Look(val ink: Int, val weight: Float, val finish: ClockFinish)

    /**
     * [wallpaperColor] is the wallpaper's representative colour (the Auto
     * colour); its hue is kept, its lightness set for contrast. [height] is
     * the clock's height as a fraction of the screen.
     */
    fun lookFor(
        wallpaperColor: Int,
        backdrop: Backdrop,
        height: Float,
        /** Late evening to early morning: light ink is softened, strokes thinned. */
        night: Boolean = false,
        /** Battery percent while charging, else null: the digits fill to it. */
        chargingPercent: Int? = null
    ): Look {
        val hsl = ClockColor.toHsl(wallpaperColor)
        val hue = hsl[0]
        // A near-grey photo gets a neutral clock rather than an invented hue.
        val neutral = hsl[1] < 0.08f
        val sat = if (neutral) 0f else hsl[1]
        val busy = backdrop.busyness > BUSY
        val luma = backdrop.luma

        val ink: Int
        val finish: ClockFinish
        when {
            luma > BRIGHT -> {
                ink = ClockColor.fromHsl(hue, if (neutral) 0f else min(sat + 0.25f, 0.75f), 0.19f)
                finish = if (busy) {
                    ClockFinish(ClockFill.SHADOW, ClockColor.fromHsl(hue, sat * 0.4f, 0.93f), 0.3f)
                } else {
                    ClockFinish(ClockFill.GRADIENT, ClockColor.fromHsl((hue + 18f) % 360f, min(sat + 0.3f, 0.8f), 0.34f), 0.45f)
                }
            }
            luma < DARK -> {
                ink = ClockColor.fromHsl(hue, if (neutral) 0f else sat.coerceIn(0.25f, 0.6f), 0.87f)
                finish = if (busy) {
                    ClockFinish(ClockFill.SHADOW, ClockColor.fromHsl(hue, min(sat, 0.5f), 0.1f), 0.5f)
                } else {
                    ClockFinish(ClockFill.GRADIENT, ClockColor.fromHsl((hue + 30f) % 360f, if (neutral) 0f else 0.55f, 0.68f), 0.5f)
                }
            }
            else -> {
                // Mid tones are the hard case: light ink, lifted off the photo
                // by a shadow that deepens with how busy it is.
                ink = ClockColor.fromHsl(hue, if (neutral) 0f else sat.coerceIn(0.15f, 0.45f), 0.93f)
                finish = ClockFinish(
                    ClockFill.SHADOW,
                    ClockColor.fromHsl(hue, min(sat, 0.5f), 0.12f),
                    (0.35f + backdrop.busyness * 1.5f).coerceIn(0.35f, 0.85f)
                )
            }
        }
        // Presence where the photo competes, elegance where the clock is big
        // over calm space.
        var weight = 0.5f
        if (busy) weight += 0.3f
        if (height > LARGE) weight -= 0.25f * ((height - LARGE) / 0.1f).coerceIn(0f, 1f)
        if (!busy && luma < DARK) weight -= 0.08f
        var nightInk = ink
        if (night) {
            weight -= 0.06f
            val inkHsl = ClockColor.toHsl(ink)
            // Only a light clock glares in the dark; deep ink stays as it is.
            if (inkHsl[2] > 0.6f) nightInk = ClockColor.fromHsl(inkHsl[0], inkHsl[1], inkHsl[2] * 0.82f)
        }
        val charged = chargingPercent?.let { percent ->
            val lightInk = ClockColor.luma(nightInk) > 0.5f
            ClockFinish(
                ClockFill.LEVEL,
                // Charging green, leaning toward the photo's hue.
                ClockColor.fromHsl(blendHue(135f, hue, 0.25f), 0.6f, if (lightInk) 0.62f else 0.36f),
                (percent / 100f).coerceIn(0.05f, 1f)
            )
        }
        return Look(nightInk, weight.coerceIn(0.15f, 0.9f), charged ?: finish)
    }

    private fun blendHue(a: Float, b: Float, t: Float): Float {
        var d = (b - a) % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return (a + d * t + 360f) % 360f
    }

    /** 22:00 to 06:00. */
    fun isNight(hourOfDay: Int): Boolean = hourOfDay >= 22 || hourOfDay < 6

    /**
     * Mean and spread of [lightAt] over [samplesX] x [samplesY] points of a
     * box (in the scene's own coordinates via [u] and [v]).
     */
    inline fun backdrop(
        samplesX: Int,
        samplesY: Int,
        x: (Int) -> Float,
        y: (Int) -> Float,
        lightAt: (Float, Float) -> Float
    ): Backdrop {
        var sum = 0f
        var sumSq = 0f
        var n = 0
        for (row in 0 until samplesY) for (column in 0 until samplesX) {
            val l = lightAt(x(column), y(row))
            sum += l
            sumSq += l * l
            n++
        }
        if (n == 0) return Backdrop.UNKNOWN
        val mean = sum / n
        return Backdrop(mean, sqrt(max(0f, sumSq / n - mean * mean)))
    }

    /**
     * How good a clock box is: its area, discounted by how much of it would
     * sit on the subject. Used to choose between one row and stacked.
     */
    fun spaceScore(width: Float, height: Float, coverage: Float): Float =
        width * height * (1f - min(1f, coverage * 3f))

    const val BRIGHT = 0.62f
    const val DARK = 0.38f
    const val BUSY = 0.16f
    /** Clock height (screen fraction) above which it starts to go thinner. */
    const val LARGE = 0.17f
    /** How much better the other shape must score before the clock switches. */
    const val SHAPE_HYSTERESIS = 1.15f
}
