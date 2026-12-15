package com.sbf.lightspeed.system

/**
 * Pure mapping between the persisted Screen Time span tokens and the two user-facing controls:
 * Span (Day / Week / Month / Year) and Mode (Fixed calendar window / Rolling look-back).
 *
 * Persisted tokens are unchanged: fixed = `1d`/`cwk`/`cmo`/`cyr`, rolling = `24h`/`7d`/`30d`/`365d`.
 */
object ScreenTimeSpanModel {
    enum class Span(val fixedToken: String, val rollingToken: String, val rollingDays: Int) {
        DAY("1d", "24h", 1),
        WEEK("cwk", "7d", 7),
        MONTH("cmo", "30d", 30),
        YEAR("cyr", "365d", 365)
    }

    data class Parsed(val span: Span, val rolling: Boolean)

    fun parse(token: String): Parsed {
        for (s in Span.entries) {
            if (token == s.fixedToken) return Parsed(s, false)
            if (token == s.rollingToken) return Parsed(s, true)
        }
        return Parsed(Span.DAY, false)
    }

    fun token(span: Span, rolling: Boolean): String = if (rolling) span.rollingToken else span.fixedToken

    /** Next span (DAY -> WEEK -> MONTH -> YEAR -> DAY) keeping the Rolling/Fixed mode. */
    fun cycleSpan(token: String): String {
        val p = parse(token)
        val next = Span.entries[(p.span.ordinal + 1) % Span.entries.size]
        return token(next, p.rolling)
    }

    fun toggleMode(token: String): String {
        val p = parse(token)
        return token(p.span, !p.rolling)
    }

    /**
     * Days of history needed for the window to be complete. Rolling windows need their full length;
     * fixed windows need everything since the start of the calendar window ([dayOfMonth] / [dayOfYear]).
     */
    fun requiredDays(token: String, dayOfMonth: Int, dayOfYear: Int): Int {
        val p = parse(token)
        if (p.rolling) return p.span.rollingDays
        return when (p.span) {
            Span.DAY -> 1
            Span.WEEK -> 7
            Span.MONTH -> dayOfMonth.coerceAtLeast(1)
            Span.YEAR -> dayOfYear.coerceAtLeast(1)
        }
    }

    /** True when the recorded history is shorter than the window ([recordedDays] < required). */
    fun isPartial(token: String, recordedDays: Int, dayOfMonth: Int, dayOfYear: Int): Boolean =
        recordedDays < requiredDays(token, dayOfMonth, dayOfYear)
}
