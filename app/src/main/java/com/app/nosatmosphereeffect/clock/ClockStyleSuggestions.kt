package com.app.nosatmosphereeffect.clock

import android.graphics.Bitmap
import androidx.palette.graphics.Palette
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Ready-made colour + finish combinations matched to the wallpaper, offered in
 * the editor as one-tap presets.
 *
 * Worked out once, in the editor, from the photo's palette and from how bright
 * and how busy the photo is where the clock sits. The chosen colour and finish
 * are stored like any other pick, so the wallpaper itself pays nothing.
 */
object ClockStyleSuggestions {

    /** What is behind the clock: mean luminance and its spread, both 0..1. */
    data class Backdrop(val luma: Float, val busyness: Float) {
        val bright: Boolean get() = luma > 0.62f
        val busy: Boolean get() = busyness > 0.16f
    }

    data class Suggestion(val name: String, val color: Int, val finish: ClockFinish)

    /**
     * Up to five presets for [backdrop], built from the photo's [swatches]
     * (most characteristic first; may be empty).
     */
    fun suggest(backdrop: Backdrop, swatches: List<Int>): List<Suggestion> {
        val accent = swatches.maxByOrNull { saturation(it) } ?: 0xFF4D96FF.toInt()
        val second = swatches.firstOrNull { hueDistance(it, accent) > 60f } ?: rotate(accent, 150f)
        val hue = ClockColor.toHsl(accent)[0]
        // A clock readable against this backdrop: deep over a bright photo,
        // light over a dark one. The colour keeps the photo's hue either way.
        val ink = if (backdrop.bright) tone(hue, 0.55f, 0.18f) else tone(hue, 0.35f, 0.92f)
        val vividInk = if (backdrop.bright) tone(hue, 0.75f, 0.32f) else tone(hue, 0.8f, 0.78f)
        val deep = tone(hue, 0.5f, 0.12f)

        val list = mutableListOf<Suggestion>()
        // Busy photos need separation first: a cast shadow away from the light.
        list += Suggestion(
            "Readable",
            if (backdrop.bright && !backdrop.busy) ink else tone(hue, 0.3f, 0.95f),
            ClockFinish(
                ClockFill.SHADOW,
                if (backdrop.bright && !backdrop.busy) tone(hue, 0.4f, 0.85f) else deep,
                if (backdrop.busy) 0.65f else 0.4f
            )
        )
        list += Suggestion(
            "Vivid",
            vividInk,
            ClockFinish(ClockFill.GRADIENT, lift(second, backdrop.bright), 0.55f)
        )
        list += Suggestion(
            "Two-tone",
            ink,
            ClockFinish(ClockFill.DUOTONE, lift(second, backdrop.bright), ClockFinish.DEFAULT_STRENGTH)
        )
        list += Suggestion(
            "Depth",
            vividInk,
            ClockFinish(ClockFill.EXTRUDE, deep, if (backdrop.busy) 0.6f else 0.45f)
        )
        if (!backdrop.busy) {
            list += Suggestion(
                "Outline",
                ink,
                ClockFinish(ClockFill.OUTLINE_FILL, lift(accent, backdrop.bright), 0.4f)
            )
        }
        return list
    }

    /**
     * Reads [photo] around the clock's box — given as screen fractions, as the
     * placement stores it — and suggests presets. Decodes nothing; run it off
     * the main thread all the same (Palette is not free).
     */
    fun analyze(photo: Bitmap, centerX: Float, top: Float, height: Float): List<Suggestion> {
        if (photo.isRecycled || photo.width <= 0 || photo.height <= 0) return emptyList()
        val small = Bitmap.createScaledBitmap(photo, 48, max(1, 48 * photo.height / photo.width), true)
        val backdrop = try {
            backdropOf(small, centerX, top, height)
        } finally {
            if (small !== photo) small.recycle()
        }
        val palette = Palette.from(photo).maximumColorCount(16).generate()
        val swatches = listOfNotNull(
            palette.vibrantSwatch?.rgb,
            palette.lightVibrantSwatch?.rgb,
            palette.darkVibrantSwatch?.rgb,
            palette.mutedSwatch?.rgb,
            palette.dominantSwatch?.rgb
        )
        return suggest(backdrop, swatches)
    }

    private fun backdropOf(small: Bitmap, centerX: Float, top: Float, height: Float): Backdrop {
        val w = small.width
        val h = small.height
        // The clock is roughly twice as wide as tall; sample a box a little
        // larger than that around where it sits.
        val boxHeight = (height * 1.3f).coerceIn(0.05f, 0.6f)
        val boxWidth = (boxHeight * 2.2f * h / w).coerceIn(0.1f, 1f)
        val x0 = ((centerX - boxWidth / 2f) * w).toInt().coerceIn(0, w - 1)
        val x1 = ((centerX + boxWidth / 2f) * w).toInt().coerceIn(x0, w - 1)
        val y0 = ((top - height * 0.15f) * h).toInt().coerceIn(0, h - 1)
        val y1 = ((top + boxHeight) * h).toInt().coerceIn(y0, h - 1)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        var sum = 0f
        var sumSq = 0f
        var n = 0
        for (y in y0..y1) for (x in x0..x1) {
            val l = ClockColor.luma(pixels[y * w + x])
            sum += l
            sumSq += l * l
            n++
        }
        if (n == 0) return Backdrop(0.5f, 0f)
        val mean = sum / n
        val variance = max(0f, sumSq / n - mean * mean)
        return Backdrop(mean, sqrt(variance))
    }

    private fun tone(hue: Float, saturation: Float, lightness: Float) =
        ClockColor.fromHsl(hue, saturation, lightness)

    /** [color] pushed towards readability against the backdrop. */
    private fun lift(color: Int, brightBackdrop: Boolean): Int {
        val hsl = ClockColor.toHsl(color)
        val l = if (brightBackdrop) min(hsl[2], 0.42f) else max(hsl[2], 0.62f)
        return ClockColor.fromHsl(hsl[0], max(hsl[1], 0.55f), l)
    }

    private fun rotate(color: Int, degrees: Float): Int {
        val hsl = ClockColor.toHsl(color)
        return ClockColor.fromHsl((hsl[0] + degrees) % 360f, hsl[1], hsl[2])
    }

    private fun saturation(color: Int) = ClockColor.toHsl(color)[1]

    private fun hueDistance(a: Int, b: Int): Float {
        val d = kotlin.math.abs(ClockColor.toHsl(a)[0] - ClockColor.toHsl(b)[0]) % 360f
        return min(d, 360f - d)
    }
}
