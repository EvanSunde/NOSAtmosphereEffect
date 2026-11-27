package com.app.nosatmosphereeffect.clock

/** Layers for the Adaptive face; the colon and date stay in front. */
enum class ClockDepthLayers(val id: String) {
    FRONT("front"),
    AUTO("auto"),
    HOURS_BEHIND("hours_behind"),
    MINUTES_BEHIND("minutes_behind"),
    BOTH_BEHIND("both_behind");

    fun hidesHours(hourCoverage: Float, minuteCoverage: Float): Boolean = when (this) {
        HOURS_BEHIND, BOTH_BEHIND -> true
        AUTO -> hourCoverage >= 0.06f && (minuteCoverage < 0.06f || hourCoverage <= minuteCoverage)
        else -> false
    }

    fun hidesMinutes(hourCoverage: Float, minuteCoverage: Float): Boolean = when (this) {
        MINUTES_BEHIND, BOTH_BEHIND -> true
        AUTO -> minuteCoverage >= 0.06f && (hourCoverage < 0.06f || minuteCoverage < hourCoverage)
        else -> false
    }

    companion object {
        const val MIN_VISIBLE_PERCENT = 42
        fun fromId(id: String?): ClockDepthLayers = entries.firstOrNull { it.id == id } ?: FRONT
    }
}
