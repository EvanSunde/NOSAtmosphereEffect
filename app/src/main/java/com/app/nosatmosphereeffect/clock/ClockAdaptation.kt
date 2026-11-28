package com.app.nosatmosphereeffect.clock

/**
 * How boldly the clock adapts to the photo, and how big it prefers to be.
 * Stored as one string ([encode]/[decode]), e.g. "balanced;medium".
 */
data class ClockAdaptation(
    val level: Level = Level.BALANCED,
    val size: Size = Size.MEDIUM
) {
    enum class Level(
        val id: String,
        val label: String,
        /** Largest growth auto placement may try into open space. */
        val maxGrow: Float,
        /** Scales how far the Adaptive digits bend; see [ClockContour.scaledBy]. */
        val bend: Float,
        /** Whether the Adaptive face may switch between one row and stacked. */
        val reshapes: Boolean
    ) {
        SUBTLE("subtle", "Subtle", maxGrow = 1f, bend = 0.5f, reshapes = false),
        BALANCED("balanced", "Balanced", maxGrow = 1.3f, bend = 1f, reshapes = true),
        EXPRESSIVE("expressive", "Expressive", maxGrow = 1.6f, bend = 1.35f, reshapes = true)
    }

    enum class Size(val id: String, val label: String, val scale: Float) {
        SMALL("small", "Small", 0.78f),
        MEDIUM("medium", "Medium", 1f),
        LARGE("large", "Large", 1.3f)
    }

    /** Auto placement may grow the clock at all. */
    val grows: Boolean get() = level.maxGrow > 1f

    fun encode(): String = "${level.id};${size.id}"

    /** The preferred auto placement: the default spot at this size. */
    fun preferred(base: ClockPlacement): ClockPlacement =
        if (size.scale == 1f) base else base.copy(height = base.height * size.scale)

    companion object {
        val DEFAULT = ClockAdaptation()

        fun decode(raw: String?): ClockAdaptation {
            if (raw.isNullOrBlank()) return DEFAULT
            val parts = raw.split(';')
            return ClockAdaptation(
                Level.entries.firstOrNull { it.id == parts.getOrNull(0) } ?: Level.BALANCED,
                Size.entries.firstOrNull { it.id == parts.getOrNull(1) } ?: Size.MEDIUM
            )
        }
    }
}
