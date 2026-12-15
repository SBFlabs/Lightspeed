package com.sbf.lightspeed.system

import java.util.Calendar
import java.util.TimeZone

/**
 * Persistent Lightspeed Screen Time memory: per-calendar-day foreground ms by package.
 *
 * Survives app updates (stored in the app's private files dir, not SharedPreferences) so history stays available
 * after Android purges old UsageStats buckets. Capped at [maxDays] (default 400) and deliberately excluded from
 * Config Vault backups (it is machine-local telemetry, not a setting).
 *
 * Pure logic with an injectable [Persistence] so it is fully JVM-testable.
 */
class ScreenTimeStore(
    private val persistence: Persistence,
    private val maxDays: Int = DEFAULT_MAX_DAYS,
    private val todayProvider: () -> String
) : UsageWindowEngine.DayHistory {

    interface Persistence {
        fun read(): String?
        fun write(text: String)
    }

    private val lock = Any()
    private var loaded = false
    private val days = java.util.TreeMap<String, Map<String, Long>>()
    private var dirtyHistorical = false
    private var dirtyToday = false
    private var lastFlushMs = 0L

    private fun ensureLoaded() {
        if (loaded) return
        loaded = true
        val text = try { persistence.read() } catch (_: Exception) { null } ?: return
        val tmp = HashMap<String, HashMap<String, Long>>()
        for (line in text.lineSequence()) {
            if (line.isBlank() || line.startsWith("#")) continue
            val parts = line.split('\t')
            if (parts.size != 3) continue
            val ms = parts[2].toLongOrNull() ?: continue
            val m = tmp.getOrPut(parts[0]) { HashMap() }
            if (parts[1] != EMPTY_MARKER && ms > 0L) m[parts[1]] = ms
        }
        for ((k, v) in tmp) days[k] = v
    }

    override fun get(dateKey: String): Map<String, Long>? = synchronized(lock) {
        ensureLoaded()
        days[dateKey]
    }

    /** Stores [usage] for [dateKey] unless an existing entry already holds more time (purge protection). */
    override fun put(dateKey: String, usage: Map<String, Long>) {
        synchronized(lock) {
            ensureLoaded()
            val clean = usage.filterValues { it >= MIN_ENTRY_MS }
            val old = days[dateKey]
            if (old != null && old.values.sum() >= clean.values.sum()) return
            days[dateKey] = clean
            if (dateKey == todayProvider()) dirtyToday = true else dirtyHistorical = true
        }
    }

    fun dayCount(): Int = synchronized(lock) { ensureLoaded(); days.size }

    fun earliestDateKey(): String? = synchronized(lock) { ensureLoaded(); if (days.isEmpty()) null else days.firstKey() }

    /** Drops days older than [maxDays] before [todayKey]. */
    fun prune(todayKey: String) {
        synchronized(lock) {
            ensureLoaded()
            val cutoff = shiftDateKey(todayKey, -maxDays)
            val stale = days.headMap(cutoff, false).keys.toList()
            if (stale.isNotEmpty()) {
                stale.forEach { days.remove(it) }
                dirtyHistorical = true
            }
        }
    }

    /**
     * Writes to disk when historical days changed, or when only today changed and [TODAY_FLUSH_INTERVAL_MS] elapsed
     * (avoids rewriting the whole file every telemetry tick). Returns true when a write happened.
     */
    fun flushIfNeeded(nowMs: Long, force: Boolean = false): Boolean {
        val text: String
        synchronized(lock) {
            ensureLoaded()
            val due = dirtyHistorical || (dirtyToday && nowMs - lastFlushMs >= TODAY_FLUSH_INTERVAL_MS)
            if (!force && !due) return false
            if (!dirtyHistorical && !dirtyToday && !force) return false
            text = serializeLocked()
            dirtyHistorical = false
            dirtyToday = false
            lastFlushMs = nowMs
        }
        return try { persistence.write(text); true } catch (_: Exception) { false }
    }

    private fun serializeLocked(): String {
        val sb = StringBuilder("# lightspeed-screen-time-v1\n")
        for ((date, map) in days) {
            if (map.isEmpty()) sb.append(date).append('\t').append(EMPTY_MARKER).append("\t0\n")
            else for ((pkg, ms) in map) sb.append(date).append('\t').append(pkg).append('\t').append(ms).append('\n')
        }
        return sb.toString()
    }

    companion object {
        const val DEFAULT_MAX_DAYS = 400
        const val TODAY_FLUSH_INTERVAL_MS = 5L * 60_000L
        private const val MIN_ENTRY_MS = 1_000L
        private const val EMPTY_MARKER = "-"

        /** Shifts a `yyyy-MM-dd` key by [deltaDays] (UTC arithmetic, DST-proof). */
        fun shiftDateKey(dateKey: String, deltaDays: Int): String {
            val p = dateKey.split('-')
            if (p.size != 3) return dateKey
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                clear()
                set(p[0].toInt(), p[1].toInt() - 1, p[2].toInt())
                add(Calendar.DAY_OF_YEAR, deltaDays)
            }
            return String.format(
                java.util.Locale.US, "%04d-%02d-%02d",
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
            )
        }
    }
}
