package com.sbf.lightspeed.system

/** Compact long-span duration formatting: `45m`, `5h 12m`, `2d 22h`, `3w 2d`, `2mo 1w`, `1y 2mo` (max two units). */
object UsageDurationFormatter {

    private const val MIN = 60_000L
    private const val HOUR = 60 * MIN
    private const val DAY = 24 * HOUR
    private const val WEEK = 7 * DAY
    private const val MONTH = 30 * DAY
    private const val YEAR = 365 * DAY

    fun format(millis: Long): String {
        val ms = millis.coerceAtLeast(0L)
        return when {
            ms < HOUR -> "${ms / MIN}m"
            ms < DAY -> pair(ms / HOUR, "h", (ms % HOUR) / MIN, "m")
            ms < WEEK -> pair(ms / DAY, "d", (ms % DAY) / HOUR, "h")
            ms < MONTH -> pair(ms / WEEK, "w", (ms % WEEK) / DAY, "d")
            ms < YEAR -> pair(ms / MONTH, "mo", (ms % MONTH) / WEEK, "w")
            else -> pair(ms / YEAR, "y", (ms % YEAR) / MONTH, "mo")
        }
    }

    private fun pair(major: Long, majorUnit: String, minor: Long, minorUnit: String): String =
        if (minor > 0L) "$major$majorUnit $minor$minorUnit" else "$major$majorUnit"
}
