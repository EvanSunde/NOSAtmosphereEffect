package com.app.nosatmosphereeffect.clock

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * How the clock's ink is finished: one fill colour (the default), or a second
 * colour, an outline, or a shadow worked into the face.
 *
 * ## Why this is baked into the face rather than shaded on the GPU
 *
 * The flat-face shader reads coverage from the texture's alpha (a distance
 * field, 0.5 on the edge) and the colour from its RGB, per pixel. Everything
 * here is expressible as a change to those two values, so it needs no shader,
 * uniform or binding change in any of the ~20 effect shaders, and it is
 * applied only when the face is redrawn — once a minute when the clock is
 * still. A face set to [ClockFill.SOLID] skips this entirely.
 */
enum class ClockFill(
    val id: String,
    val label: String,
    /** Whether the second colour shows; the editor hides its picker otherwise. */
    val usesSecondary: Boolean,
    /** Whether [ClockFinish.strength] does anything; the editor hides its slider otherwise. */
    val usesStrength: Boolean,
    /** What the strength slider is called for this fill. */
    val strengthLabel: String = "Strength"
) {
    SOLID("solid", "Solid", usesSecondary = false, usesStrength = false),
    GRADIENT("gradient", "Gradient", usesSecondary = true, usesStrength = true, strengthLabel = "Blend"),
    DUOTONE("duotone", "Two-tone", usesSecondary = true, usesStrength = false),
    OUTLINE("outline", "Outline", usesSecondary = false, usesStrength = true, strengthLabel = "Line width"),
    OUTLINE_FILL("outline_fill", "Outline + fill", usesSecondary = true, usesStrength = true, strengthLabel = "Line width"),
    SHADOW("shadow", "Shadow", usesSecondary = true, usesStrength = true, strengthLabel = "Distance"),
    EXTRUDE("extrude", "3D", usesSecondary = true, usesStrength = true, strengthLabel = "Depth"),
    /**
     * "Adapt everything": colour, finish, weight, shape and size all chosen
     * from the wallpaper behind the clock — see [ClockAutoLook]. Never reaches
     * the painter; the face swaps in the look it decided.
     */
    AUTO("auto", "Adapt to wallpaper", usesSecondary = false, usesStrength = false),
    /**
     * Digits filled from the bottom up to [ClockFinish.strength] in the second
     * colour: the charging level, chosen by the adaptive look while plugged in.
     */
    LEVEL("level", "Level", usesSecondary = true, usesStrength = true, strengthLabel = "Level");

    companion object {
        val DEFAULT = SOLID
        fun fromId(id: String?): ClockFill = entries.firstOrNull { it.id == id } ?: DEFAULT
    }
}

data class ClockFinish(
    val fill: ClockFill = ClockFill.DEFAULT,
    /** An opaque ARGB colour, or [AUTO_SECONDARY] to derive one from the main colour. */
    val secondary: Int = AUTO_SECONDARY,
    /** 0..1; what it controls depends on [fill] — see [ClockFill.strengthLabel]. */
    val strength: Float = DEFAULT_STRENGTH
) {
    val isPlain: Boolean get() = fill == ClockFill.SOLID || fill == ClockFill.AUTO

    /** Whether the whole look follows the wallpaper; see [ClockFill.AUTO]. */
    val adaptsEverything: Boolean get() = fill == ClockFill.AUTO

    fun sanitized(): ClockFinish = copy(
        secondary = if (secondary == AUTO_SECONDARY) AUTO_SECONDARY else secondary or OPAQUE,
        strength = if (strength.isFinite()) strength.coerceIn(0f, 1f) else DEFAULT_STRENGTH
    )

    /** The second colour to draw with, given the face's resolved main colour. */
    fun secondaryFor(primary: Int): Int =
        if (secondary != AUTO_SECONDARY) secondary or OPAQUE else autoSecondary(fill, primary)

    /** "fill;secondary;strength", e.g. "shadow;auto;0.5" or "duotone;ff3366;0.5". */
    fun encode(): String {
        val colour = if (secondary == AUTO_SECONDARY) AUTO_TOKEN else
            (secondary and 0x00FFFFFF).toString(16).padStart(6, '0')
        return "${fill.id};$colour;${(strength * 1000f).roundToInt() / 1000f}"
    }

    companion object {
        /** Fully transparent black: never a colour the picker produces. */
        const val AUTO_SECONDARY = 0
        const val DEFAULT_STRENGTH = 0.5f
        val DEFAULT = ClockFinish()
        private const val OPAQUE = 0xFF shl 24
        private const val AUTO_TOKEN = "auto"

        /** Tolerant of anything: an unreadable value is the plain default. */
        fun decode(raw: String?): ClockFinish {
            if (raw.isNullOrBlank()) return DEFAULT
            val parts = raw.split(';')
            val fill = ClockFill.fromId(parts.getOrNull(0))
            val secondary = parts.getOrNull(1)?.let { token ->
                if (token == AUTO_TOKEN) AUTO_SECONDARY
                else token.toLongOrNull(16)?.toInt()?.let { it or OPAQUE } ?: AUTO_SECONDARY
            } ?: AUTO_SECONDARY
            val strength = parts.getOrNull(2)?.toFloatOrNull() ?: DEFAULT_STRENGTH
            return ClockFinish(fill, secondary, strength).sanitized()
        }

        /**
         * A second colour that suits [primary] for [fill]: a deep shade of it
         * to cast shadows and depth, a neighbouring hue for a gradient, and a
         * contrasting one for two-tone.
         */
        fun autoSecondary(fill: ClockFill, primary: Int): Int {
            val hsl = ClockColor.toHsl(primary)
            val (h, s, l) = Triple(hsl[0], hsl[1], hsl[2])
            return when (fill) {
                ClockFill.SHADOW, ClockFill.EXTRUDE ->
                    ClockColor.fromHsl(h, min(s, 0.55f), if (l > 0.45f) l * 0.28f else min(l + 0.12f, 0.22f) * 0.6f)
                ClockFill.GRADIENT ->
                    ClockColor.fromHsl((h + 38f) % 360f, max(s, 0.45f), if (l > 0.6f) l - 0.22f else l + 0.2f)
                ClockFill.DUOTONE ->
                    ClockColor.fromHsl((h + 150f) % 360f, max(s, 0.5f), l.coerceIn(0.45f, 0.75f))
                ClockFill.OUTLINE_FILL ->
                    ClockColor.fromHsl(h, max(s * 0.8f, 0.3f), if (l > 0.5f) l * 0.45f else min(l + 0.35f, 0.85f))
                else -> primary
            }
        }
    }
}

/** Pure-integer colour maths, so this runs (and is tested) without Android. */
internal object ClockColor {
    fun red(c: Int) = (c shr 16) and 0xFF
    fun green(c: Int) = (c shr 8) and 0xFF
    fun blue(c: Int) = c and 0xFF

    fun toHsl(color: Int): FloatArray {
        val r = red(color) / 255f
        val g = green(color) / 255f
        val b = blue(color) / 255f
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val l = (high + low) / 2f
        val d = high - low
        if (d < 1e-6f) return floatArrayOf(0f, 0f, l)
        val s = d / (1f - abs(2f * l - 1f))
        val h = when (high) {
            r -> 60f * (((g - b) / d) % 6f)
            g -> 60f * ((b - r) / d + 2f)
            else -> 60f * ((r - g) / d + 4f)
        }
        return floatArrayOf((h + 360f) % 360f, s.coerceIn(0f, 1f), l)
    }

    fun fromHsl(h: Float, s: Float, l: Float): Int {
        val light = l.coerceIn(0f, 1f)
        val c = (1f - abs(2f * light - 1f)) * s.coerceIn(0f, 1f)
        val hh = ((h % 360f) + 360f) % 360f / 60f
        val x = c * (1f - abs(hh % 2f - 1f))
        val (r, g, b) = when (hh.toInt()) {
            0 -> Triple(c, x, 0f)
            1 -> Triple(x, c, 0f)
            2 -> Triple(0f, c, x)
            3 -> Triple(0f, x, c)
            4 -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        val m = light - c / 2f
        fun channel(v: Float) = ((v + m) * 255f).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (channel(r) shl 16) or (channel(g) shl 8) or channel(b)
    }

    /** RGB only, [t] 0..1 from [a] to [b]. */
    fun mixRgb(a: Int, b: Int, t: Float): Int {
        val k = t.coerceIn(0f, 1f)
        fun lerp(x: Int, y: Int) = (x + (y - x) * k).roundToInt()
        return (lerp(red(a), red(b)) shl 16) or (lerp(green(a), green(b)) shl 8) or lerp(blue(a), blue(b))
    }

    /** Relative luminance, 0..1 (sRGB weights, no gamma: only used to compare). */
    fun luma(color: Int): Float =
        (0.2126f * red(color) + 0.7152f * green(color) + 0.0722f * blue(color)) / 255f
}

/**
 * Applies a [ClockFinish] to a rendered face.
 *
 * [pixels] is the face as unpremultiplied ARGB, alpha being the distance
 * field; it is rewritten in place. [scratch] must be at least as large and is
 * used as the untouched source for the offset fills. The digits' box is in
 * pixels; colour fills apply inside it (plus a little margin) and leave the
 * date alone, while outline and shadow treat the date like the digits.
 */
internal object ClockFinishPainter {

    fun apply(
        pixels: IntArray,
        scratch: IntArray,
        width: Int,
        height: Int,
        digitsLeft: Float,
        digitsTop: Float,
        digitsWidth: Float,
        digitsHeight: Float,
        stacked: Boolean,
        finish: ClockFinish,
        primary: Int
    ) {
        if (finish.isPlain || width <= 0 || height <= 0) return
        val count = width * height
        if (pixels.size < count || scratch.size < count) return
        val secondary = finish.secondaryFor(primary) and 0x00FFFFFF
        when (finish.fill) {
            ClockFill.SOLID, ClockFill.AUTO -> Unit
            ClockFill.GRADIENT -> gradient(pixels, width, height, digitsLeft, digitsTop, digitsWidth, digitsHeight, finish.strength, secondary)
            ClockFill.DUOTONE -> duotone(pixels, width, height, digitsLeft, digitsTop, digitsWidth, digitsHeight, stacked, secondary)
            ClockFill.OUTLINE -> outline(pixels, count, finish.strength)
            ClockFill.OUTLINE_FILL -> outlineFill(pixels, count, finish.strength, secondary)
            ClockFill.LEVEL -> level(pixels, width, height, digitsLeft, digitsTop, digitsWidth, digitsHeight, finish.strength, secondary)
            ClockFill.SHADOW, ClockFill.EXTRUDE -> {
                System.arraycopy(pixels, 0, scratch, 0, count)
                val scale = digitsHeight / 300f
                if (finish.fill == ClockFill.SHADOW) {
                    val distance = (3f + 11f * finish.strength) * scale
                    castShadow(pixels, scratch, width, height, distance * 0.55f, distance, 1, secondary)
                } else {
                    val steps = (3 + (finish.strength * 7f).roundToInt()).coerceIn(3, 10)
                    val step = max(1f, 1.6f * scale)
                    castShadow(pixels, scratch, width, height, step * 0.6f, step, steps, secondary)
                }
            }
        }
    }

    private fun margin(digitsHeight: Float) = digitsHeight * 0.08f

    private fun gradient(
        pixels: IntArray, width: Int, height: Int,
        left: Float, top: Float, boxWidth: Float, boxHeight: Float,
        strength: Float, secondary: Int
    ) {
        val pad = margin(boxHeight)
        val x0 = max(0, (left - pad).toInt())
        val x1 = min(width - 1, (left + boxWidth + pad).toInt())
        val y0 = max(0, (top - pad).toInt())
        val y1 = min(height - 1, (top + boxHeight + pad).toInt())
        // Strength moves where the blend sits: low keeps most of the digit in
        // the main colour and turns only at the foot, high turns early.
        val pivot = 1f - (0.15f + 0.7f * strength)
        for (y in y0..y1) {
            val t = ((y - top) / max(boxHeight, 1f)).coerceIn(0f, 1f)
            val k = smooth(((t - pivot * 0.5f) / (1f - pivot * 0.5f)).coerceIn(0f, 1f))
            val row = y * width
            for (x in x0..x1) {
                val p = pixels[row + x]
                if (p ushr 24 == 0) continue
                pixels[row + x] = (p and ALPHA) or ClockColor.mixRgb(p, secondary, k)
            }
        }
    }

    private fun duotone(
        pixels: IntArray, width: Int, height: Int,
        left: Float, top: Float, boxWidth: Float, boxHeight: Float,
        stacked: Boolean, secondary: Int
    ) {
        val pad = margin(boxHeight)
        val x0 = max(0, (left - pad).toInt())
        val x1 = min(width - 1, (left + boxWidth + pad).toInt())
        val y0 = max(0, (top - pad).toInt())
        val y1 = min(height - 1, (top + boxHeight + pad).toInt())
        // Hours keep the main colour; minutes take the second. In one row the
        // split sits just past the middle so the colon stays with the hours.
        val splitX = left + boxWidth * 0.555f
        val splitY = top + boxHeight * 0.5f
        val soft = max(1f, boxHeight * 0.01f)
        for (y in y0..y1) {
            val row = y * width
            for (x in x0..x1) {
                val p = pixels[row + x]
                if (p ushr 24 == 0) continue
                val d = if (stacked) y - splitY else x - splitX
                val k = ((d + soft) / (2f * soft)).coerceIn(0f, 1f)
                if (k <= 0f) continue
                pixels[row + x] = (p and ALPHA) or ClockColor.mixRgb(p, secondary, k)
            }
        }
    }

    private fun level(
        pixels: IntArray, width: Int, height: Int,
        left: Float, top: Float, boxWidth: Float, boxHeight: Float,
        level: Float, secondary: Int
    ) {
        val pad = margin(boxHeight)
        val x0 = max(0, (left - pad).toInt())
        val x1 = min(width - 1, (left + boxWidth + pad).toInt())
        val y0 = max(0, (top - pad).toInt())
        val y1 = min(height - 1, (top + boxHeight + pad).toInt())
        // The surface of the fill, with a soft edge a couple of pixels deep.
        val surface = top + boxHeight * (1f - level.coerceIn(0f, 1f))
        val soft = max(1.5f, boxHeight * 0.012f)
        for (y in y0..y1) {
            val k = smooth((y - surface + soft) / (2f * soft))
            if (k <= 0f) continue
            val row = y * width
            for (x in x0..x1) {
                val p = pixels[row + x]
                if (p ushr 24 == 0) continue
                pixels[row + x] = (p and ALPHA) or ClockColor.mixRgb(p, secondary, k)
            }
        }
    }

    /** Half the ring's width in field units; the field runs 0..1 across its spread. */
    private fun ringHalf(strength: Float) = 0.05f + 0.13f * strength

    private fun outline(pixels: IntArray, count: Int, strength: Float) {
        val w = ringHalf(strength)
        val centre = 0.5f + w
        for (i in 0 until count) {
            val p = pixels[i]
            val a = (p ushr 24) / 255f
            if (a <= 0f) continue
            // Folds the field about the ring's centre line: the old edge stays
            // where it was, and a second edge appears 2w inside it.
            val folded = (0.5f + w - abs(a - centre)).coerceIn(0f, 1f)
            pixels[i] = ((folded * 255f).roundToInt() shl 24) or (p and RGB)
        }
    }

    private fun outlineFill(pixels: IntArray, count: Int, strength: Float, secondary: Int) {
        val w = ringHalf(strength)
        val inner = 0.5f + w
        for (i in 0 until count) {
            val p = pixels[i]
            val a = (p ushr 24) / 255f
            if (a <= inner) continue
            val k = smooth(((a - inner) / w).coerceIn(0f, 1f))
            pixels[i] = (p and ALPHA) or ClockColor.mixRgb(p, secondary, k)
        }
    }

    /**
     * Casts the ink [steps] times along (dx, dy) and lays it under the face in
     * [secondary]: one step is a drop shadow, several a solid extrusion.
     * Fields combine by taking the larger value — the same rule the face's own
     * glyphs use — and the face's colour wins wherever its own ink covers.
     */
    private fun castShadow(
        pixels: IntArray, source: IntArray, width: Int, height: Int,
        dx: Float, dy: Float, steps: Int, secondary: Int
    ) {
        val offsets = IntArray(steps * 2)
        for (s in 1..steps) {
            offsets[(s - 1) * 2] = (dx * s).roundToInt()
            offsets[(s - 1) * 2 + 1] = (dy * s).roundToInt()
        }
        val deep = ClockColor.mixRgb(secondary, 0, 0.35f)
        for (y in 0 until height) {
            val row = y * width
            for (x in 0 until width) {
                var cast = 0
                var castStep = 0
                var s = 0
                while (s < steps) {
                    val sx = x - offsets[s * 2]
                    val sy = y - offsets[s * 2 + 1]
                    if (sx >= 0 && sy >= 0 && sx < width && sy < height) {
                        val a = source[sy * width + sx] ushr 24
                        if (a > cast) {
                            cast = a
                            castStep = s
                        }
                    }
                    s++
                }
                if (cast == 0) continue
                val p = pixels[row + x]
                val own = p ushr 24
                // Where the face's own ink covers, it keeps its colour; the
                // cast fades in across the edge rather than cutting it.
                val cover = smooth(((own / 255f) - 0.42f) / 0.16f)
                val shade = if (steps > 1) ClockColor.mixRgb(secondary, deep, castStep / (steps - 1f)) else secondary
                val rgb = ClockColor.mixRgb(shade, p, cover)
                pixels[row + x] = (max(own, cast) shl 24) or rgb
            }
        }
    }

    private fun smooth(t: Float): Float {
        val k = t.coerceIn(0f, 1f)
        return k * k * (3f - 2f * k)
    }

    private const val ALPHA = 0xFF shl 24
    private const val RGB = 0x00FFFFFF
}
