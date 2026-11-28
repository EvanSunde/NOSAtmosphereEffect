package com.app.nosatmosphereeffect.clock

/** Layers for the Adaptive face; the colon and date stay in front. */
enum class ClockDepthLayers(val id: String) {
    FRONT("front"),
    AUTO("auto"),
    HOURS_BEHIND("hours_behind"),
    MINUTES_BEHIND("minutes_behind"),
    BOTH_BEHIND("both_behind");

    /**
     * [wasHidden] is the last answer: Auto enters "behind" above one overlap
     * and leaves below a lower one, so a mask that wobbles around a single
     * threshold (a scroll, a refit) cannot make the half flicker between
     * layers.
     */
    fun hidesHours(hourCoverage: Float, minuteCoverage: Float, wasHidden: Boolean = false): Boolean = when (this) {
        HOURS_BEHIND, BOTH_BEHIND -> true
        AUTO -> hourCoverage >= threshold(wasHidden) &&
            (minuteCoverage < threshold(wasHidden) || hourCoverage <= minuteCoverage)
        else -> false
    }

    fun hidesMinutes(hourCoverage: Float, minuteCoverage: Float, wasHidden: Boolean = false): Boolean = when (this) {
        MINUTES_BEHIND, BOTH_BEHIND -> true
        AUTO -> minuteCoverage >= threshold(wasHidden) &&
            (hourCoverage < threshold(wasHidden) || minuteCoverage < hourCoverage)
        else -> false
    }

    private fun threshold(wasHidden: Boolean) = if (wasHidden) LEAVE_BEHIND else ENTER_BEHIND

    companion object {
        const val MIN_VISIBLE_PERCENT = 42
        /** A digit already behind stays there until less than this much shows. */
        const val KEEP_VISIBLE_PERCENT = 34
        /** A digit in front goes behind only when at least this much would show. */
        const val ENTER_VISIBLE_PERCENT = 48
        private const val ENTER_BEHIND = 0.075f
        private const val LEAVE_BEHIND = 0.045f
        fun fromId(id: String?): ClockDepthLayers = entries.firstOrNull { it.id == id } ?: FRONT
    }
}
