package com.app.nosatmosphereeffect.clock

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** A bounded horizontal warp, in digit-width units, shared by a lane's glyphs. */
internal data class ClockContour(
    val top: Float = 0f,
    val middle: Float = 0f,
    val bottom: Float = 0f,
    val width: Float = 1f,
    val weight: Float = 1f
) {
    fun shift(fraction: Float): Float {
        val t = fraction.coerceIn(0f, 1f)
        val inverse = 1f - t
        return inverse * inverse * top + 2f * inverse * t * middle + t * t * bottom
    }

    // Keep ink from different lanes apart, even when they bend towards each other.
    fun rowWidth(shift: Float, laneWidth: Float): Float =
        min(width, 1f + 2f * (MAX_OVERHANG - abs(shift)) / laneWidth)

    fun mix(other: ClockContour, progress: Float): ClockContour = ClockContour(
        top + (other.top - top) * progress,
        middle + (other.middle - middle) * progress,
        bottom + (other.bottom - bottom) * progress,
        width + (other.width - width) * progress,
        weight + (other.weight - weight) * progress
    )

    /**
     * The same bend, [factor] times as strong (0.5 subtle, 1 as fitted, >1
     * expressive), never beyond the fitted maximum so ink stays in its lane.
     */
    fun scaledBy(factor: Float): ClockContour {
        if (factor == 1f || this == NEUTRAL) return this
        val k = factor.coerceIn(0f, 2f)
        fun bend(value: Float) = (value * k).coerceIn(-MAX_BEND, MAX_BEND)
        return ClockContour(
            top = bend(top),
            middle = bend(middle),
            bottom = bend(bottom),
            width = (1f + (width - 1f) * k).coerceIn(0.6f, 1.4f),
            weight = (1f + (weight - 1f) * k).coerceIn(0.6f, 1.5f)
        )
    }

    companion object {
        val NEUTRAL = ClockContour()
        const val MAX_OVERHANG = 0.09f
        private const val MAX_BEND = 0.21f

        /** Coordinates passed to the samplers are relative to the whole clock, in digit widths. */
        fun fit(
            center: Float,
            laneWidth: Float,
            length: Float,
            subjectAt: (Float, Float) -> Float,
            lightAt: ((Float, Float) -> Float)?
        ): ClockContour {
            val narrow = laneWidth.coerceAtMost(1f)
            val lines = FloatArray(3)
            val forces = FloatArray(3)
            var maxPressure = 0f
            var maxContrast = 0f
            var validLines = 0
            var edgeSign = 0f
            var coherent = true
            for (section in 0..2) {
                val y = length * (0.15f + section * 0.36f)
                var left = 0f
                var right = 0f
                for (row in 0..2) {
                    for (column in 0..2) {
                        val dx = laneWidth * (0.28f + 0.15f * column)
                        val sy = y + (row - 1) * 0.28f + 0.32f
                        left += subjectAt(center - dx, sy)
                        right += subjectAt(center + dx, sy)
                    }
                }
                forces[section] = ((left - right) / 9f * 0.40f).coerceIn(-MAX_BEND, MAX_BEND)
                maxPressure = max(maxPressure, max(left, right) / 9f)
                if (lightAt == null) continue
                var best = 0f
                var bestPosition = 0f
                for (column in -4..4) {
                    val offset = column * 0.18f * narrow
                    var gradient = 0f
                    for (row in -1..1) {
                        val sy = y + row * 0.13f
                        val x = center + offset
                        gradient += lightAt(x + 0.14f, sy) - lightAt(x - 0.14f, sy)
                    }
                    gradient /= 3f
                    val merit = abs(gradient) * (1f - abs(column) * 0.07f)
                    if (merit > abs(best)) {
                        best = if (gradient < 0f) -merit else merit
                        bestPosition = offset
                    }
                }
                maxContrast = max(maxContrast, abs(best))
                if (abs(best) >= 0.13f) {
                    if (edgeSign != 0f && edgeSign * best < 0f) coherent = false
                    edgeSign = best
                    lines[section] = bestPosition
                    validLines++
                }
            }

            // Follow only a line that persists from top to bottom. Flat scenes
            // and isolated texture edges leave the digit's skeleton alone.
            val follow = if (coherent && validLines == 3 &&
                abs(lines[1] - lines[0]) <= narrow * 0.55f &&
                abs(lines[2] - lines[1]) <= narrow * 0.55f
            ) (0.85f - maxPressure).coerceAtLeast(0f) else 0f
            val average = (lines[0] + lines[1] + lines[2]) / 3f
            fun offset(index: Int): Float = (forces[index] * narrow +
                (lines[index] - average) * follow).coerceIn(-MAX_BEND * narrow, MAX_BEND * narrow)

            return ClockContour(
                top = offset(0), middle = offset(1), bottom = offset(2),
                width = 1f + follow * 0.09f - maxPressure * 0.14f,
                weight = 1f + ((maxContrast - 0.13f) * 0.25f).coerceIn(0f, 0.14f)
            )
        }
    }
}
