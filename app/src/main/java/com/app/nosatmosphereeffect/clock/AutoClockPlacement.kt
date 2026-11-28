package com.app.nosatmosphereeffect.clock

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/** Fits visible content, including animation, before comparing candidate locations. */
internal object AutoClockPlacement {
    private const val SAFE_X = 0.028f
    private const val SAFE_TOP = 0.035f
    private const val SAFE_BOTTOM = 0.045f
    private const val DATE_GAP = 0.022f
    private val xPositions = floatArrayOf(0.26f, 0.5f, 0.74f)
    private val yPositions = floatArrayOf(0.11f, 0.19f, 0.30f, 0.43f, 0.57f, 0.72f)
    private val scales = floatArrayOf(1f, 0.86f, 0.72f)
    /**
     * With [choose]'s allowGrow the clock may also grow into empty space, as
     * the lock screens it is modelled on do: a big clock over open sky, a
     * smaller one when the subject leaves less room.
     */
    private val growScales = floatArrayOf(1.6f, 1.5f, 1.3f, 1.15f, 1f, 0.86f, 0.72f)
    /** How much a busy backdrop costs, per unit of luminance spread above calm. */
    private const val BUSY_WEIGHT = 0.9f
    /** Ink and backdrop closer than this in luminance start to cost. */
    private const val MIN_CONTRAST = 0.35f
    private const val CONTRAST_WEIGHT = 0.7f

    fun fit(
        placement: ClockPlacement,
        screenAspect: Float,
        contentAspect: Float,
        sideTravel: Float = 0f,
        topTravel: Float = 0f,
        bottomTravel: Float = 0f,
        minTop: Float = SAFE_TOP
    ): ClockPlacement {
        if (screenAspect <= 0f || contentAspect <= 0f) return placement
        val widthPerHeight = contentAspect * placement.widthScale / screenAspect
        if (widthPerHeight <= 0f) return placement
        val height = minOf(
            placement.height,
            (1f - 2f * SAFE_X) / (widthPerHeight * (1f + 2f * sideTravel)),
            (1f - SAFE_BOTTOM - minTop) / (1f + topTravel + bottomTravel)
        )
        val half = height * widthPerHeight * (0.5f + sideTravel)
        val lowX = SAFE_X + half
        val lowY = minTop + height * topTravel
        return placement.copy(
            height = height,
            centerX = placement.centerX.coerceIn(lowX, max(lowX, 1f - lowX)),
            top = placement.top.coerceIn(lowY, max(lowY, 1f - SAFE_BOTTOM - height * (1f + bottomTravel)))
        )
    }

    fun choose(
        preferred: ClockPlacement,
        scene: ClockScene?,
        viewport: ClockSceneViewport,
        screenAspect: Float,
        contentAspect: Float,
        sideTravel: Float = 0f,
        topTravel: Float = 0f,
        bottomTravel: Float = 0f,
        reserveDate: Boolean = false,
        allowGrow: Boolean = false,
        /**
         * The ink's luminance when it is fixed, so spots it would not stand
         * out against cost more; null when the ink adapts to its backdrop.
         */
        inkLuma: Float? = null,
        /** Largest growth tried with [allowGrow]; 1.5 = half again as big. */
        maxGrow: Float = 1.5f
    ): ClockPlacement {
        if (screenAspect <= 0f || contentAspect <= 0f) return preferred
        val minTop = if (reserveDate) 0.102f else SAFE_TOP
        fun fitAt(x: Float, y: Float, size: Float) = fit(
            preferred.copy(centerX = x, top = y, height = size),
            screenAspect, contentAspect, sideTravel, topTravel, bottomTravel, minTop
        )
        val base = fitAt(preferred.centerX, preferred.top, preferred.height)
        if (scene?.subjectKnown != true) return base
        val known: ClockScene = scene
        // Beyond the subject: a spot that is visually busy, or one the ink
        // would not stand out against, also costs — measured on the scene's
        // light grid, which every photo has.
        fun backdropCost(box: ClockBoxRect): Float {
            if (!known.hasLight) return 0f
            val backdrop = ClockAutoLook.backdrop(
                samplesX = 7,
                samplesY = 5,
                x = { column -> viewport.u(box.left + (column + 0.5f) / 7f * box.width) },
                y = { row -> viewport.v(box.top + (row + 0.5f) / 5f * box.height) },
                lightAt = known::lightAt
            )
            val clutter = (backdrop.busyness - 0.06f).coerceAtLeast(0f) * BUSY_WEIGHT
            val weakContrast = inkLuma?.let { ink ->
                (MIN_CONTRAST - abs(ink - backdrop.luma)).coerceAtLeast(0f) * CONTRAST_WEIGHT
            } ?: 0f
            return clutter + weakContrast
        }
        fun cost(box: ClockBoxRect) = coverage(box, known, viewport) + backdropCost(box)
        var winner = base
        var best = cost(ClockBoxPlacement.contentBox(base, contentAspect, screenAspect))
        if (best <= 0.035f && !allowGrow) return base
        val sizes = if (allowGrow) growScales.filter { it <= maxGrow + 1e-3f } else scales.toList()
        for (scale in sizes) {
            val size = base.height * scale
            for (row in -1 until yPositions.size) for (col in -1 until xPositions.size) {
                val x = if (col == -1) base.centerX else xPositions[col]
                val y = if (row == -1) base.top else yPositions[row]
                val candidate = fitAt(x, y, size)
                val cost = cost(ClockBoxPlacement.contentBox(candidate, contentAspect, screenAspect)) +
                    abs(candidate.centerX - base.centerX) * 0.14f +
                    abs(candidate.top - base.top) * 0.25f + (1f - scale) * 0.36f
                if (cost < best - 0.002f) {
                    best = cost
                    winner = candidate
                }
            }
        }
        return winner
    }

    fun date(
        preferred: ClockPlacement,
        clock: ClockBoxRect,
        scene: ClockScene?,
        viewport: ClockSceneViewport,
        screenAspect: Float,
        dateAspect: Float,
        clockTopTravel: Float,
        clockBottomTravel: Float
    ): ClockPlacement {
        val size = (clock.height * 0.22f).coerceIn(0.020f, 0.035f)
        val upper = clock.top - clock.height * clockTopTravel - DATE_GAP
        val lower = clock.bottom + clock.height * clockBottomTravel + DATE_GAP
        var best: ClockPlacement? = null
        var bestCost = Float.POSITIVE_INFINITY
        for (side in 0..1) for (i in 0..2) {
            val center = when (i) {
                0 -> clock.centerX
                1 -> 0.28f
                else -> 0.72f
            }
            val candidate = fit(
                preferred.copy(centerX = center, top = if (side == 0) upper - size else lower, height = size),
                screenAspect, dateAspect
            )
            val box = ClockBoxPlacement.contentBox(candidate, dateAspect, screenAspect)
            if ((side == 0 && box.bottom > upper + 0.001f) ||
                (side == 1 && box.top < lower - 0.001f)) continue
            val cost = coverage(box, scene, viewport) + side * 0.12f +
                abs(box.centerX - clock.centerX) * 0.27f
            if (cost < bestCost) {
                bestCost = cost
                best = candidate
            }
        }
        return best ?: fit(preferred.copy(centerX = clock.centerX, top = SAFE_TOP, height = min(size, 0.024f)),
            screenAspect, dateAspect)
    }

    fun coverage(box: ClockBoxRect, scene: ClockScene?, viewport: ClockSceneViewport): Float {
        if (scene?.subjectKnown != true) return 0f
        var covered = 0f
        for (row in 0 until 5) for (column in 0 until 7) {
            val x = box.left + (column + 0.5f) / 7f * box.width
            val y = box.top + (row + 0.5f) / 5f * box.height
            covered += scene.subjectAt(viewport.u(x), viewport.v(y))
        }
        return covered / 35f
    }
}
