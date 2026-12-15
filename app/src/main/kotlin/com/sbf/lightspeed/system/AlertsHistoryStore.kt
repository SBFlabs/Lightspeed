package com.sbf.lightspeed.system

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/**
 * Reliable, atomic-persisting store for Notifications & Toast history.
 *
 * Handles:
 * - Rich notification text extraction (BigText, MessagingStyle, InboxStyle, Title/Text/Ticker)
 * - Embedded URL extraction for tappable links
 * - Live PendingIntent caching for tap-to-open notification actions (with app launch fallback)
 * - Fast 1.5s debounced + atomic temp-file-rename JSON persistence + synchronous teardown flush
 */
object AlertsHistoryStore {

    private const val TAG = "AlertsHistoryStore"
    private const val MAX_ALERT_HISTORY = 1500
    private const val MAX_LIVE_INTENTS = 200
    private const val MAX_SUMMARY_CHARS = 240
    private const val MAX_FULL_TEXT_CHARS = 2000
    private const val ALERT_RETENTION_MS = 365L * 24L * 3_600_000L
    private const val PERSIST_DEBOUNCE_MS = 1_500L
    private const val ALERTS_HISTORY_FILE = "alerts_history.json"
    private const val ALERTS_HISTORY_TMP = "alerts_history.json.tmp"

    private val URL_REGEX = Regex(
        """(?i)\b((?:https?://|www\.)[^\s<>()\[\]{"']+)"""
    )

    val recentAlerts = CopyOnWriteArrayList<LightspeedNotificationListener.RecentAlertEntry>()
    private val liveContentIntents = ConcurrentHashMap<String, PendingIntent>()
    private val liveIntentOrder = ArrayDeque<String>()

    private val persistExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "LightspeedAlertsPersist").apply { isDaemon = true }
    }
    private val debounceHandler by lazy { Handler(Looper.getMainLooper()) }
    private val persistLock = Any()

    @Volatile private var alertsLoaded = false
    @Volatile private var dirty = false
    @Volatile private var persistScheduled = false
    @Volatile private var lastPersistUptimeMs = 0L

    data class ExtractedNotificationContent(
        val summary: String,
        val fullText: String,
        val links: List<String>
    )

    fun buildAlertId(kind: String, packageName: String, summary: String): String =
        "$kind|$packageName|${summary.hashCode()}"

    fun extractUrls(text: String): List<String> {
        if (text.isBlank()) return emptyList()
        val out = LinkedHashSet<String>()
        for (match in URL_REGEX.findAll(text)) {
            var raw = match.groupValues[1].trim()
            while (raw.isNotEmpty() && raw.last() in ".,;:!?)]}'\"") {
                raw = raw.dropLast(1)
            }
            if (raw.length < 4) continue
            val normalized = if (raw.startsWith("http://", ignoreCase = true) || raw.startsWith("https://", ignoreCase = true)) {
                raw
            } else {
                "https://$raw"
            }
            out.add(normalized)
            if (out.size >= 5) break
        }
        return out.toList()
    }

    fun formatCombinedText(
        title: String?,
        body: String?,
        lines: List<String> = emptyList(),
        fallback: String? = null
    ): ExtractedNotificationContent? {
        val cleanTitle = title?.trim().orEmpty()
        val cleanBody = body?.trim().orEmpty()
        val cleanLines = lines.map { it.trim() }.filter { it.isNotEmpty() }
        val cleanFallback = fallback?.trim().orEmpty()

        val bodyBlock = when {
            cleanBody.isNotEmpty() && cleanLines.isNotEmpty() -> {
                val joinedLines = cleanLines.joinToString("\n")
                if (joinedLines.contains(cleanBody)) joinedLines else "$cleanBody\n$joinedLines"
            }
            cleanBody.isNotEmpty() -> cleanBody
            cleanLines.isNotEmpty() -> cleanLines.joinToString("\n")
            else -> cleanFallback
        }

        val fullRaw = when {
            cleanTitle.isNotEmpty() && bodyBlock.isNotEmpty() -> {
                if (bodyBlock.startsWith(cleanTitle)) bodyBlock else "$cleanTitle\n$bodyBlock"
            }
            cleanTitle.isNotEmpty() -> cleanTitle
            bodyBlock.isNotEmpty() -> bodyBlock
            else -> ""
        }
        if (fullRaw.isBlank()) return null

        val fullText = fullRaw.take(MAX_FULL_TEXT_CHARS)
        val summarySingleLine = when {
            cleanTitle.isNotEmpty() && bodyBlock.isNotEmpty() -> {
                val flatBody = bodyBlock.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
                if (flatBody.startsWith(cleanTitle)) flatBody else "$cleanTitle: $flatBody"
            }
            else -> fullText.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        }.take(MAX_SUMMARY_CHARS)

        if (summarySingleLine.isBlank()) return null
        return ExtractedNotificationContent(
            summary = summarySingleLine,
            fullText = fullText,
            links = extractUrls(fullText)
        )
    }

    @Suppress("DEPRECATION")
    fun extractNotificationContent(notification: Notification): ExtractedNotificationContent? {
        val extras = notification.extras ?: Bundle.EMPTY
        val title = extras.getCharSequence(Notification.EXTRA_TITLE_BIG)?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.takeIf { it.isNotBlank() }
            ?: extras.getCharSequence(Notification.EXTRA_CONVERSATION_TITLE)?.toString()?.takeIf { it.isNotBlank() }

        val bigText = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        val subText = extras.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        val summaryText = extras.getCharSequence(Notification.EXTRA_SUMMARY_TEXT)?.toString()?.takeIf { it.isNotBlank() }
        val ticker = notification.tickerText?.toString()?.takeIf { it.isNotBlank() }

        val collectedLines = mutableListOf<String>()
        val textLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        if (textLines != null) {
            for (line in textLines) {
                val s = line?.toString()?.trim().orEmpty()
                if (s.isNotEmpty()) collectedLines.add(s)
            }
        }
        val msgParcelables = extras.getParcelableArray(Notification.EXTRA_MESSAGES)
        if (msgParcelables != null) {
            for (p in msgParcelables) {
                val b = p as? Bundle ?: continue
                val sender = b.getCharSequence("sender")?.toString()?.trim().orEmpty()
                val msgText = b.getCharSequence("text")?.toString()?.trim().orEmpty()
                if (msgText.isNotEmpty()) {
                    collectedLines.add(if (sender.isNotEmpty()) "$sender: $msgText" else msgText)
                }
            }
        }

        val primaryBody = bigText ?: text
        val fallback = subText ?: summaryText ?: ticker
        return formatCombinedText(
            title = title,
            body = primaryBody,
            lines = collectedLines,
            fallback = fallback
        )
    }

    internal fun squashAlerts(
        entries: List<LightspeedNotificationListener.RecentAlertEntry>
    ): List<LightspeedNotificationListener.RecentAlertEntry> {
        val map = LinkedHashMap<Triple<String, String, String>, LightspeedNotificationListener.RecentAlertEntry>(entries.size)
        for (entry in entries) {
            val key = Triple(entry.kind, entry.packageName, entry.summary)
            val existing = map[key]
            if (existing == null) {
                map[key] = entry
            } else {
                val bestFull = if (entry.fullText.length >= existing.fullText.length) entry.fullText else existing.fullText
                val mergedLinks = (existing.links + entry.links).distinct().take(5)
                map[key] = existing.copy(
                    timestampMs = maxOf(existing.timestampMs, entry.timestampMs),
                    firstTimestampMs = minOf(existing.firstTimestampMs, entry.firstTimestampMs),
                    count = existing.count + entry.count.coerceAtLeast(1),
                    fullText = bestFull,
                    links = mergedLinks
                )
            }
        }
        return map.values.sortedByDescending { it.timestampMs }
    }

    internal fun serializeEntries(entries: List<LightspeedNotificationListener.RecentAlertEntry>): String {
        val arr = JSONArray()
        for (entry in entries) {
            arr.put(JSONObject().apply {
                put("kind", entry.kind)
                put("pkg", entry.packageName)
                put("msg", entry.summary)
                if (entry.fullText != entry.summary) {
                    put("full", entry.fullText)
                }
                if (entry.links.isNotEmpty()) {
                    put("links", JSONArray(entry.links))
                }
                put("ts", entry.timestampMs)
                put("firstTs", entry.firstTimestampMs)
                put("count", entry.count)
            })
        }
        return arr.toString()
    }

    internal fun deserializeEntries(
        rawJson: String,
        cutoffMs: Long
    ): List<LightspeedNotificationListener.RecentAlertEntry> {
        val arr = JSONArray(rawJson)
        val loaded = ArrayList<LightspeedNotificationListener.RecentAlertEntry>(arr.length())
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val ts = obj.optLong("ts", 0L)
            if (ts < cutoffMs) continue
            val firstTs = obj.optLong("firstTs", ts).let { if (it <= 0L) ts else minOf(it, ts) }
            val cnt = obj.optInt("count", 1).coerceAtLeast(1)
            val kind = obj.optString("kind", "NOTIF")
            val pkg = obj.optString("pkg", "android")
            val summary = obj.optString("msg", "")
            if (summary.isBlank()) continue
            val fullText = obj.optString("full", "").ifBlank { summary }
            val linksArr = obj.optJSONArray("links")
            val links = if (linksArr != null && linksArr.length() > 0) {
                (0 until linksArr.length()).mapNotNull { linksArr.optString(it).takeIf { s -> s.isNotBlank() } }
            } else {
                extractUrls(fullText)
            }
            loaded.add(
                LightspeedNotificationListener.RecentAlertEntry(
                    kind = kind,
                    packageName = pkg,
                    summary = summary,
                    timestampMs = ts,
                    firstTimestampMs = firstTs,
                    count = cnt,
                    fullText = fullText,
                    links = links,
                    alertId = buildAlertId(kind, pkg, summary)
                )
            )
        }
        return loaded
    }

    fun ensureAlertsLoaded(context: Context) {
        if (alertsLoaded) return
        var needsPersist = false
        synchronized(recentAlerts) {
            if (alertsLoaded) return
            alertsLoaded = true
            val appDir = (context.applicationContext ?: context).filesDir
            val primary = File(appDir, ALERTS_HISTORY_FILE)
            val backup = File(appDir, ALERTS_HISTORY_TMP)
            val cutoff = System.currentTimeMillis() - ALERT_RETENTION_MS
            val loaded = readEntriesFromFile(primary, cutoff)
                ?: readEntriesFromFile(backup, cutoff)
                ?: emptyList()
            if (loaded.isNotEmpty()) {
                val squashed = squashAlerts(loaded).take(MAX_ALERT_HISTORY)
                needsPersist = squashed.size < loaded.size || !primary.exists()
                recentAlerts.addAll(squashed)
            }
        }
        if (needsPersist) schedulePersist(context, immediate = true)
    }

    private fun readEntriesFromFile(
        file: File,
        cutoffMs: Long
    ): List<LightspeedNotificationListener.RecentAlertEntry>? {
        if (!file.exists() || file.length() <= 0L) return null
        return try {
            deserializeEntries(file.readText(), cutoffMs)
        } catch (e: Exception) {
            logSwallowed(TAG, "readEntriesFromFile:${file.name}", e)
            null
        }
    }

    fun recordAlert(
        kind: String,
        packageName: String,
        summary: String,
        context: Context? = null,
        fullText: String? = null,
        contentIntent: PendingIntent? = null
    ) {
        if (context != null) ensureAlertsLoaded(context)
        val cleanFull = (fullText ?: summary).trim().take(MAX_FULL_TEXT_CHARS)
        val cleanSummary = summary.trim().replace('\n', ' ').replace(Regex("\\s+"), " ").take(MAX_SUMMARY_CHARS)
        if (cleanSummary.isEmpty()) return
        val links = extractUrls(cleanFull)
        val alertId = buildAlertId(kind, packageName, cleanSummary)
        val now = System.currentTimeMillis()

        if (contentIntent != null) {
            synchronized(liveIntentOrder) {
                liveContentIntents[alertId] = contentIntent
                liveIntentOrder.remove(alertId)
                liveIntentOrder.addLast(alertId)
                while (liveIntentOrder.size > MAX_LIVE_INTENTS) {
                    val oldest = liveIntentOrder.removeFirst()
                    liveContentIntents.remove(oldest)
                }
            }
        }

        synchronized(recentAlerts) {
            val idx = recentAlerts.indexOfFirst {
                it.kind == kind && it.packageName == packageName && it.summary == cleanSummary
            }
            if (idx >= 0) {
                val existing = recentAlerts.removeAt(idx)
                val bestFull = if (cleanFull.length >= existing.fullText.length) cleanFull else existing.fullText
                val mergedLinks = (existing.links + links).distinct().take(5)
                recentAlerts.add(
                    0,
                    existing.copy(
                        timestampMs = maxOf(existing.timestampMs, now),
                        firstTimestampMs = minOf(existing.firstTimestampMs, now),
                        count = existing.count + 1,
                        fullText = bestFull,
                        links = mergedLinks
                    )
                )
            } else {
                recentAlerts.add(
                    0,
                    LightspeedNotificationListener.RecentAlertEntry(
                        kind = kind,
                        packageName = packageName,
                        summary = cleanSummary,
                        timestampMs = now,
                        firstTimestampMs = now,
                        count = 1,
                        fullText = cleanFull.ifBlank { cleanSummary },
                        links = links,
                        alertId = alertId
                    )
                )
            }
            while (recentAlerts.size > MAX_ALERT_HISTORY) {
                try {
                    recentAlerts.removeAt(recentAlerts.lastIndex)
                } catch (_: Exception) {
                    break
                }
            }
            dirty = true
        }
        if (context != null) schedulePersist(context, immediate = false)
    }

    fun hasLiveContentIntent(entry: LightspeedNotificationListener.RecentAlertEntry): Boolean =
        liveContentIntents.containsKey(entry.alertId)

    fun openEntryIntentOrApp(
        context: Context,
        entry: LightspeedNotificationListener.RecentAlertEntry
    ): Boolean {
        val pi = liveContentIntents[entry.alertId]
        if (pi != null) {
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    val opts = ActivityOptions.makeBasic()
                        .setPendingIntentBackgroundActivityStartMode(
                            ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                    pi.send(context, 0, null, null, null, null, opts.toBundle())
                } else {
                    pi.send()
                }
                return true
            } catch (e: Exception) {
                liveContentIntents.remove(entry.alertId)
                logSwallowed(TAG, "openEntryIntentOrApp.pendingIntent", e)
            }
        }
        return try {
            val launch = context.packageManager.getLaunchIntentForPackage(entry.packageName) ?: return false
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
            true
        } catch (e: Exception) {
            logSwallowed(TAG, "openEntryIntentOrApp.launchApp", e)
            false
        }
    }

    fun openUrl(context: Context, url: String): Boolean {
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (e: Exception) {
            logSwallowed(TAG, "openUrl", e)
            false
        }
    }

    fun getAlertsInWindow(
        context: Context,
        windowMs: Long
    ): List<LightspeedNotificationListener.RecentAlertEntry> {
        ensureAlertsLoaded(context)
        val cutoff = System.currentTimeMillis() - windowMs
        return recentAlerts.filter { it.timestampMs >= cutoff }
    }

    private fun schedulePersist(context: Context, immediate: Boolean) {
        val appCtx = context.applicationContext ?: context
        val now = SystemClock.uptimeMillis()
        if (!immediate && lastPersistUptimeMs > 0L && (now - lastPersistUptimeMs) < PERSIST_DEBOUNCE_MS) {
            if (!persistScheduled) {
                persistScheduled = true
                val delay = (PERSIST_DEBOUNCE_MS - (now - lastPersistUptimeMs)).coerceIn(250L, PERSIST_DEBOUNCE_MS)
                debounceHandler.postDelayed({
                    persistScheduled = false
                    persistAsync(appCtx)
                }, delay)
            }
            return
        }
        persistAsync(appCtx)
    }

    private fun persistAsync(appCtx: Context) {
        lastPersistUptimeMs = SystemClock.uptimeMillis()
        persistExecutor.execute {
            writeSnapshotAtomically(appCtx)
        }
    }

    /**
     * Synchronously flushes any dirty in-memory alerts to disk.
     * Invoked on service teardown / listener disconnect so updates/redeploys never lose recent alerts.
     */
    fun flushSync(context: Context) {
        if (!dirty) return
        val appCtx = context.applicationContext ?: context
        debounceHandler.removeCallbacksAndMessages(null)
        persistScheduled = false
        writeSnapshotAtomically(appCtx)
    }

    internal fun writeTextAtomically(dir: File, targetName: String, tmpName: String, payload: String): File {
        val tmp = File(dir, tmpName)
        val target = File(dir, targetName)
        tmp.writeText(payload)
        if (!tmp.renameTo(target)) {
            target.writeText(payload)
            runCatching { tmp.delete() }
        }
        return target
    }

    internal fun writeSnapshotToDir(dir: File, snapshot: List<LightspeedNotificationListener.RecentAlertEntry>) {
        val payload = serializeEntries(snapshot)
        writeTextAtomically(dir, ALERTS_HISTORY_FILE, ALERTS_HISTORY_TMP, payload)
    }

    private fun writeSnapshotAtomically(appCtx: Context) {
        synchronized(persistLock) {
            try {
                val snapshot = synchronized(recentAlerts) {
                    dirty = false
                    recentAlerts.take(MAX_ALERT_HISTORY)
                }
                writeSnapshotToDir(appCtx.filesDir, snapshot)
            } catch (e: Exception) {
                dirty = true
                logSwallowed(TAG, "writeSnapshotAtomically", e)
            }
        }
    }
}
