package com.sbf.lightspeed.system.sync

import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionRecurrenceMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Locale

/**
 * Pure, framework-free conflict-safe merge logic for Lightspeed Multi-Device SAF Sync.
 * Handles Notes (.md + conflict copies + tombstones + Scratchpad LWW),
 * Actions (item-level LWW + tombstones + unioned habit dates + content-based deduplication),
 * tree-access permission classification, and Screen Time config without touching Calendar.
 */
object SafSyncMergeLogic {

    sealed class TreeAccessResult {
        data class Accessible(val folderLabel: String) : TreeAccessResult()
        data class PermissionRevoked(val detail: String? = null) : TreeAccessResult()
        data class ProviderUnavailable(val detail: String? = null) : TreeAccessResult()
    }

    /**
     * Classifies a SAF root probe so transient provider states (cold-start NPE in KoofrDocumentProvider,
     * concurrent WebDAV activity, query timeout, or empty cursor) never trigger false [TreeAccessResult.PermissionRevoked].
     */
    fun classifyTreeProbe(
        hasPersistedRwGrant: Boolean,
        folderDisplayName: String? = null,
        isDirectoryMime: Boolean = false,
        thrown: Throwable? = null,
        timedOut: Boolean = false
    ): TreeAccessResult {
        if (!hasPersistedRwGrant) {
            return TreeAccessResult.PermissionRevoked("Folder permission not granted")
        }
        if (thrown is SecurityException) {
            return TreeAccessResult.PermissionRevoked(thrown.message?.take(120) ?: "Folder permission revoked")
        }
        if (timedOut) {
            return TreeAccessResult.ProviderUnavailable("Sync provider timed out")
        }
        if (thrown != null) {
            return TreeAccessResult.ProviderUnavailable(thrown.message?.take(120) ?: thrown.javaClass.simpleName)
        }
        if (folderDisplayName == null || !isDirectoryMime) {
            return TreeAccessResult.ProviderUnavailable("Sync provider warming up")
        }
        return TreeAccessResult.Accessible(folderDisplayName.ifBlank { "Sync Folder" })
    }

    data class NoteSnapshot(
        val fileName: String,
        val content: String,
        val sha256: String = sha256Hex(content),
        val lastModifiedMs: Long = 0L
    )

    sealed class NoteSyncOp {
        data class WriteLocal(val fileName: String, val content: String) : NoteSyncOp()
        data class WriteRemote(val fileName: String, val content: String) : NoteSyncOp()
        data class ConflictPreserve(
            val conflictFileName: String,
            val localContent: String,
            val fileName: String,
            val remoteContent: String
        ) : NoteSyncOp()
        data class DeleteLocal(val fileName: String) : NoteSyncOp()
        data class DeleteRemote(val fileName: String) : NoteSyncOp()
    }

    data class ScratchpadSnapshot(
        val content: String,
        val updatedAtMs: Long,
        val clearedAtMs: Long = 0L
    ) {
        val latestEventMs: Long get() = maxOf(updatedAtMs, clearedAtMs)
        val effectiveContent: String get() = if (clearedAtMs > updatedAtMs) "" else content
    }

    data class ScratchpadMergeResult(
        val snapshot: ScratchpadSnapshot,
        val changedLocal: Boolean,
        val changedRemote: Boolean
    )

    data class ActionsMergeResult(
        val items: List<ActionItem>,
        val tombstones: Map<String, Long>,
        val changedLocal: Boolean,
        val changedRemote: Boolean,
        val deduplicatedLoserIds: Set<String> = emptySet()
    )

    data class ScreenTimeConfigMergeResult(
        val ignoredPackages: Set<String>,
        val weekCycleMode: String,
        val updatedAtMs: Long,
        val airlockWindowMode: String = ""
    )

    data class SyncTriggerConfig(
        val appOpen: Boolean = true,
        val screenUnlock: Boolean = true,
        val onEdit: Boolean = true,
        val folderWatcher: Boolean = true,
        val updatedAtMs: Long = 0L
    ) {
        fun sameFlagsAs(other: SyncTriggerConfig): Boolean =
            appOpen == other.appOpen &&
                screenUnlock == other.screenUnlock &&
                onEdit == other.onEdit &&
                folderWatcher == other.folderWatcher

        val enabledCount: Int
            get() = (if (appOpen) 1 else 0) +
                (if (screenUnlock) 1 else 0) +
                (if (onEdit) 1 else 0) +
                (if (folderWatcher) 1 else 0)
    }

    data class SyncTriggerMergeResult(
        val config: SyncTriggerConfig,
        val changedLocal: Boolean,
        val changedRemote: Boolean
    )

    enum class SyncCategory {
        NOTES,
        ACTIONS,
        SCREEN_TIME,
        CONFIG_VAULT
    }

    data class SyncScope(
        val notes: Boolean = true,
        val actions: Boolean = true,
        val screenTime: Boolean = true,
        val configVault: Boolean = false
    ) {
        fun isEnabled(category: SyncCategory): Boolean = when (category) {
            SyncCategory.NOTES -> notes
            SyncCategory.ACTIONS -> actions
            SyncCategory.SCREEN_TIME -> screenTime
            SyncCategory.CONFIG_VAULT -> configVault
        }

        fun withCategory(category: SyncCategory, enabled: Boolean): SyncScope = when (category) {
            SyncCategory.NOTES -> copy(notes = enabled)
            SyncCategory.ACTIONS -> copy(actions = enabled)
            SyncCategory.SCREEN_TIME -> copy(screenTime = enabled)
            SyncCategory.CONFIG_VAULT -> copy(configVault = enabled)
        }

        fun enabledCategories(): List<SyncCategory> = SyncCategory.values().filter { isEnabled(it) }

        fun disabledCategories(): List<SyncCategory> = SyncCategory.values().filterNot { isEnabled(it) }

        fun hasAnyEnabled(): Boolean = notes || actions || screenTime || configVault
    }

    data class ScreenTimeSpanBucket(
        val totalForegroundMs: Long,
        val topApps: Map<String, Long>
    )

    data class DailyScreenTimeSnapshot(
        val deviceId: String,
        val dateKey: String,
        val totalForegroundMs: Long,
        val topApps: Map<String, Long>,
        val updatedAtMs: Long,
        val deviceName: String = "",
        val spans: Map<String, ScreenTimeSpanBucket> = emptyMap(),
        val opens1d: Map<String, Int> = emptyMap(),
        val opens24h: Map<String, Int> = emptyMap(),
        val localIgnoredPackages: Set<String> = emptySet()
    ) {
        fun resolveSpan(spanKey: String): Pair<Long, Map<String, Long>> {
            val bucket = spans[spanKey]
            return if (bucket != null) {
                bucket.totalForegroundMs to bucket.topApps
            } else {
                totalForegroundMs to topApps
            }
        }

        fun resolveOpens(rolling24h: Boolean): Map<String, Int> =
            if (rolling24h) opens24h.ifEmpty { opens1d } else opens1d
    }

    const val MAX_REMOTE_24H_SNAPSHOT_AGE_MS = 12L * 60L * 60L * 1000L

    /**
     * Returns `true` only for canonical per-device Screen Time snapshot filenames
     * (`screentime_usage_<deviceId>.json`), rejecting Syncthing/Nextcloud/Koofr/WebDAV
     * conflict copies such as `screentime_usage_ls-abc.sync-conflict-...json` or
     * `screentime_usage_ls-abc (1).json`.
     */
    fun isCanonicalScreenTimeUsageFileName(fileName: String): Boolean {
        if (!fileName.startsWith("screentime_usage_") || !fileName.endsWith(".json")) return false
        val stem = fileName.removePrefix("screentime_usage_").removeSuffix(".json")
        if (stem.isBlank()) return false
        if (stem.contains("conflict", ignoreCase = true)) return false
        return stem.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    }

    /**
     * Deduplicates remote snapshots by [DailyScreenTimeSnapshot.deviceId] (keeping the newest
     * [DailyScreenTimeSnapshot.updatedAtMs] per device), excludes [ownDeviceId] if provided,
     * and optionally filters out stale snapshots across midnight or past [maxAgeMs].
     */
    fun deduplicateAndFilterRemoteSnapshots(
        snapshots: List<DailyScreenTimeSnapshot>,
        ownDeviceId: String = "",
        requiredDateKey: String = "",
        nowMs: Long = 0L,
        maxAgeMs: Long = 0L
    ): List<DailyScreenTimeSnapshot> {
        if (snapshots.isEmpty()) return emptyList()
        val latestByDevice = LinkedHashMap<String, DailyScreenTimeSnapshot>()
        for (snap in snapshots) {
            if (snap.deviceId.isBlank()) continue
            if (ownDeviceId.isNotBlank() && snap.deviceId == ownDeviceId) continue
            if (requiredDateKey.isNotBlank() && snap.dateKey != requiredDateKey) continue
            if (nowMs > 0L && maxAgeMs > 0L && snap.updatedAtMs > 0L) {
                val ageMs = nowMs - snap.updatedAtMs
                if (ageMs > maxAgeMs) continue
            }
            val existing = latestByDevice[snap.deviceId]
            if (existing == null || snap.updatedAtMs >= existing.updatedAtMs) {
                latestByDevice[snap.deviceId] = snap
            }
        }
        return latestByDevice.values.toList()
    }

    fun aggregateAppOpens(
        snapshots: List<DailyScreenTimeSnapshot>,
        targetPkg: String,
        rolling24h: Boolean,
        todayDateKey: String = "",
        nowMs: Long = 0L,
        max24hSnapshotAgeMs: Long = MAX_REMOTE_24H_SNAPSHOT_AGE_MS
    ): Int {
        if (targetPkg.isBlank()) return 0
        val filtered = deduplicateAndFilterRemoteSnapshots(
            snapshots = snapshots,
            requiredDateKey = if (rolling24h) "" else todayDateKey,
            nowMs = if (rolling24h) nowMs else 0L,
            maxAgeMs = if (rolling24h) max24hSnapshotAgeMs else 0L
        )
        var sum = 0
        for (snap in filtered) {
            sum += (snap.resolveOpens(rolling24h)[targetPkg] ?: 0).coerceAtLeast(0)
        }
        return sum
    }

    fun aggregateScreenTimeSnapshots(
        snapshots: List<DailyScreenTimeSnapshot>,
        ignoredPackages: Set<String>,
        spanKey: String = "1d"
    ): Pair<Long, Map<String, Long>> {
        val mergedApps = LinkedHashMap<String, Long>()
        var total = 0L
        for (snap in snapshots) {
            val (spanTotalMs, spanApps) = snap.resolveSpan(spanKey)
            var snapNonIgnoredSum = 0L
            for ((pkg, ms) in spanApps) {
                if (ms > 0L && pkg !in ignoredPackages) {
                    mergedApps[pkg] = (mergedApps[pkg] ?: 0L) + ms
                    snapNonIgnoredSum += ms
                }
            }
            total += if (ignoredPackages.isEmpty()) maxOf(spanTotalMs, snapNonIgnoredSum) else snapNonIgnoredSum
        }
        val sorted = mergedApps.entries
            .sortedByDescending { it.value }
            .associate { it.key to it.value }
        return total to sorted
    }

    data class RemoteClearPlan(
        val deleteNotesDir: Boolean,
        val deleteActionsFiles: Boolean,
        val deleteScreenTimeFiles: Boolean,
        val deleteConfigVaultFile: Boolean,
        val deleteSyncRootDir: Boolean,
        val resetLocalNotesManifest: Boolean,
        val resetLocalActionTombstones: Boolean,
        val resetLocalVaultTs: Boolean,
        val touchesLocalUserData: Boolean = false
    )

    fun planRemoteClear(categories: Set<SyncCategory>, clearAll: Boolean): RemoteClearPlan {
        val notes = clearAll || SyncCategory.NOTES in categories
        val actions = clearAll || SyncCategory.ACTIONS in categories
        val screenTime = clearAll || SyncCategory.SCREEN_TIME in categories
        val vault = clearAll || SyncCategory.CONFIG_VAULT in categories
        return RemoteClearPlan(
            deleteNotesDir = notes,
            deleteActionsFiles = actions,
            deleteScreenTimeFiles = screenTime,
            deleteConfigVaultFile = vault,
            deleteSyncRootDir = clearAll,
            resetLocalNotesManifest = notes,
            resetLocalActionTombstones = actions,
            resetLocalVaultTs = vault,
            touchesLocalUserData = false
        )
    }

    fun buildDailyScreenTimeSnapshot(
        deviceId: String,
        dateKey: String,
        usageByPackage: Map<String, Long>,
        ignoredPackages: Set<String>,
        updatedAtMs: Long,
        maxApps: Int = 15,
        deviceName: String = ""
    ): DailyScreenTimeSnapshot {
        val filtered = usageByPackage.entries
            .asSequence()
            .filter { (pkg, ms) -> ms > 0L && pkg !in ignoredPackages }
            .sortedByDescending { it.value }
            .toList()
        val totalMs = filtered.sumOf { it.value }
        val topMap = LinkedHashMap<String, Long>(minOf(filtered.size, maxApps))
        for (entry in filtered.take(maxApps)) {
            topMap[entry.key] = entry.value
        }
        return DailyScreenTimeSnapshot(
            deviceId = deviceId,
            dateKey = dateKey,
            totalForegroundMs = totalMs,
            topApps = topMap,
            updatedAtMs = updatedAtMs,
            deviceName = deviceName
        )
    }

    fun sha256Hex(content: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(content.toByteArray(StandardCharsets.UTF_8))
        val sb = StringBuilder(digest.size * 2)
        for (b in digest) {
            sb.append(String.format("%02x", b.toInt() and 0xFF))
        }
        return sb.toString()
    }

    fun buildConflictFileName(fileName: String, deviceTag: String): String {
        val safeTag = deviceTag.replace(Regex("[^A-Za-z0-9_-]"), "").ifBlank { "device" }.take(12)
        val dotIdx = fileName.lastIndexOf('.')
        return if (dotIdx > 0) {
            val base = fileName.substring(0, dotIdx)
            val ext = fileName.substring(dotIdx)
            "$base.conflict-$safeTag$ext"
        } else {
            "$fileName.conflict-$safeTag"
        }
    }

    /**
     * 3-way manifest- and tombstone-aware planner for Markdown notes.
     * - Local deletions propagate remotely when recorded in [localTombstones] or when [lastSyncedManifest] matches unchanged remote.
     * - Remote deletions propagate locally ONLY when explicitly recorded in [remoteTombstones] (`deletedAt >= local.lastModifiedMs`).
     *   If remote `notes/` is empty or missing a file WITHOUT a remote tombstone, [NoteSyncOp.WriteRemote] re-pushes the local note
     *   so empty remote folders heal cleanly without ever wiping local notes.
     */
    fun planNotesSync(
        localNotes: Map<String, NoteSnapshot>,
        remoteNotes: Map<String, NoteSnapshot>,
        lastSyncedManifest: Map<String, String>,
        deviceTag: String,
        localTombstones: Map<String, Long> = emptyMap(),
        remoteTombstones: Map<String, Long> = emptyMap()
    ): List<NoteSyncOp> {
        val ops = mutableListOf<NoteSyncOp>()
        val allNames = (localNotes.keys + remoteNotes.keys).toSortedSet()

        for (name in allNames) {
            val local = localNotes[name]
            val remote = remoteNotes[name]
            val baseHash = lastSyncedManifest[name]
            val localTombAt = localTombstones[name] ?: 0L
            val remoteTombAt = remoteTombstones[name] ?: 0L

            when {
                local == null && remote != null -> {
                    val deletedLocally = (localTombAt > 0L && (remote.lastModifiedMs <= 0L || localTombAt >= remote.lastModifiedMs)) ||
                        (baseHash != null && baseHash == remote.sha256)
                    if (deletedLocally) {
                        ops.add(NoteSyncOp.DeleteRemote(name))
                    } else {
                        ops.add(NoteSyncOp.WriteLocal(name, remote.content))
                    }
                }
                local != null && remote == null -> {
                    val deletedRemotely = remoteTombAt > 0L &&
                        (local.lastModifiedMs <= 0L || remoteTombAt >= local.lastModifiedMs) &&
                        (baseHash == null || baseHash == local.sha256)
                    if (deletedRemotely) {
                        ops.add(NoteSyncOp.DeleteLocal(name))
                    } else {
                        // Brand-new local note, edited after remote delete, or missing on remote without tombstone -> push/re-seed remote
                        ops.add(NoteSyncOp.WriteRemote(name, local.content))
                    }
                }
                local != null && remote != null -> {
                    if (local.sha256 == remote.sha256) {
                        continue
                    }
                    when {
                        baseHash != null && local.sha256 == baseHash -> {
                            ops.add(NoteSyncOp.WriteLocal(name, remote.content))
                        }
                        baseHash != null && remote.sha256 == baseHash -> {
                            ops.add(NoteSyncOp.WriteRemote(name, local.content))
                        }
                        else -> {
                            val conflictName = buildConflictFileName(name, deviceTag)
                            ops.add(
                                NoteSyncOp.ConflictPreserve(
                                    conflictFileName = conflictName,
                                    localContent = local.content,
                                    fileName = name,
                                    remoteContent = remote.content
                                )
                            )
                        }
                    }
                }
            }
        }
        return ops
    }

    /**
     * LWW Scratchpad Draft (`_scratchpad_draft.md`) merge evaluated strictly on Search Hub / editor close.
     * Uninitialized blank devices (`latestEventMs == 0` and blank content) never overwrite an existing non-blank draft.
     */
    fun mergeScratchpadDraft(
        local: ScratchpadSnapshot,
        remote: ScratchpadSnapshot?
    ): ScratchpadMergeResult {
        val localText = local.effectiveContent
        if (remote == null) {
            val shouldPush = localText.isNotBlank() || local.clearedAtMs > 0L
            return ScratchpadMergeResult(
                snapshot = ScratchpadSnapshot(localText, local.updatedAtMs, local.clearedAtMs),
                changedLocal = false,
                changedRemote = shouldPush
            )
        }
        val remoteText = remote.effectiveContent
        val winner = when {
            local.latestEventMs == 0L && localText.isBlank() && remoteText.isNotBlank() ->
                ScratchpadSnapshot(remoteText, remote.updatedAtMs, remote.clearedAtMs)
            remote.latestEventMs == 0L && remoteText.isBlank() && localText.isNotBlank() ->
                ScratchpadSnapshot(localText, local.updatedAtMs, local.clearedAtMs)
            remote.latestEventMs > local.latestEventMs ->
                ScratchpadSnapshot(remoteText, remote.updatedAtMs, remote.clearedAtMs)
            local.latestEventMs > remote.latestEventMs ->
                ScratchpadSnapshot(localText, local.updatedAtMs, local.clearedAtMs)
            else -> {
                val chosen = if (remoteText.length >= localText.length) remote else local
                ScratchpadSnapshot(chosen.effectiveContent, chosen.updatedAtMs, chosen.clearedAtMs)
            }
        }
        val changedLocal = winner.effectiveContent != localText ||
            winner.updatedAtMs != local.updatedAtMs ||
            winner.clearedAtMs != local.clearedAtMs
        val changedRemote = winner.effectiveContent != remoteText ||
            winner.updatedAtMs != remote.updatedAtMs ||
            winner.clearedAtMs != remote.clearedAtMs
        return ScratchpadMergeResult(
            snapshot = winner,
            changedLocal = changedLocal,
            changedRemote = changedRemote
        )
    }

    fun mergePinnedSets(localPinned: Set<String>, remotePinned: Set<String>): Set<String> =
        (localPinned + remotePinned).toSortedSet()

    fun mergeOrderLists(localOrder: List<String>, remoteOrder: List<String>): List<String> =
        (localOrder + remoteOrder).distinct()

    private fun normalizeActionTitle(title: String): String =
        title.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)

    private fun recurringContentKey(item: ActionItem): String {
        val rec = item.effectiveRecurrence()
        return "rec:${rec.wire}|phase:${item.dayPhase.wire}|dow:${item.anchorDayOfWeek ?: -1}|" +
            "mo:${item.anchorMonth ?: -1}|dom:${item.anchorDayOfMonth ?: -1}|title:${normalizeActionTitle(item.title)}"
    }

    private fun oneTimeContentKey(item: ActionItem): String =
        "once|done:${item.done}|rem:${item.reminderAtMs ?: -1L}|title:${normalizeActionTitle(item.title)}"

    /**
     * Merges Actions (Tasks / Habits / Reminders) per-item by [ActionItem.id] plus safe content-based deduplication:
     * - Tombstones win if `deletedAt >= item.updatedAt` so deletions propagate cleanly.
     * - Recurring habits/actions with identical content signatures (even with distinct IDs created independently
     *   before first sync) collapse losslessly onto a deterministic survivor ID while tombstoning the duplicate ID.
     * - Cross-origin (`localOnly` vs `remoteOnly`) one-time tasks with identical title, completion state, and
     *   reminder timestamp also deduplicate on first merge without collapsing distinct dated reminders.
     */
    fun mergeActions(
        localItems: List<ActionItem>,
        remoteItems: List<ActionItem>,
        localTombstones: Map<String, Long>,
        remoteTombstones: Map<String, Long>
    ): ActionsMergeResult {
        val mergedTombstones = LinkedHashMap<String, Long>()
        for ((id, ts) in localTombstones) {
            mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
        }
        for ((id, ts) in remoteTombstones) {
            mergedTombstones[id] = maxOf(mergedTombstones[id] ?: 0L, ts)
        }

        val localById = localItems.associateBy { it.id }
        val remoteById = remoteItems.associateBy { it.id }
        val allIds = (localById.keys + remoteById.keys).distinct()

        val idMerged = ArrayList<ActionItem>(allIds.size)
        for (id in allIds) {
            val l = localById[id]
            val r = remoteById[id]
            val tombstoneAt = mergedTombstones[id] ?: 0L
            val maxItemUpdate = maxOf(l?.updatedAt ?: 0L, r?.updatedAt ?: 0L)

            if (tombstoneAt > 0L && tombstoneAt >= maxItemUpdate) {
                continue
            } else if (tombstoneAt > 0L && maxItemUpdate > tombstoneAt) {
                mergedTombstones.remove(id)
            }

            when {
                l != null && r == null -> idMerged.add(l)
                r != null && l == null -> idMerged.add(r)
                l != null && r != null -> {
                    val winner = if (l.updatedAt > r.updatedAt) l else r
                    val mergedDates = (l.completedDates + r.completedDates).distinct().sorted()
                    val mergedUpdatedAt = maxOf(l.updatedAt, r.updatedAt)
                    idMerged.add(
                        winner.copy(
                            completedDates = mergedDates,
                            updatedAt = mergedUpdatedAt
                        )
                    )
                }
            }
        }

        val deduplicatedLosers = LinkedHashSet<String>()
        val dedupedList = ArrayList<ActionItem>(idMerged.size)

        // 1. Deduplicate recurring items across any distinct IDs sharing identical normalized content signature
        val recurringItems = idMerged.filter { it.effectiveRecurrence() != ActionRecurrenceMode.ONE_TIME }
        for ((_, group) in recurringItems.groupBy(::recurringContentKey)) {
            if (group.size == 1) {
                dedupedList.add(group.first())
            } else {
                val collapsed = collapseDuplicateGroup(group, mergedTombstones, deduplicatedLosers)
                dedupedList.add(collapsed)
            }
        }

        // 2. Deduplicate ONE_TIME items strictly when distinct IDs came from opposite sides (localOnly vs remoteOnly)
        val oneTimeItems = idMerged.filter { it.effectiveRecurrence() == ActionRecurrenceMode.ONE_TIME }
        for ((_, group) in oneTimeItems.groupBy(::oneTimeContentKey)) {
            val hasLocalOnly = group.any { it.id in localById && it.id !in remoteById }
            val hasRemoteOnly = group.any { it.id in remoteById && it.id !in localById }
            if (group.size > 1 && hasLocalOnly && hasRemoteOnly) {
                val collapsed = collapseDuplicateGroup(group, mergedTombstones, deduplicatedLosers)
                dedupedList.add(collapsed)
            } else {
                dedupedList.addAll(group)
            }
        }

        val sortedMerged = dedupedList.sortedByDescending { it.updatedAt }
        val changedLocal = sortedMerged != localItems.sortedByDescending { it.updatedAt } || mergedTombstones != localTombstones
        val changedRemote = sortedMerged != remoteItems.sortedByDescending { it.updatedAt } || mergedTombstones != remoteTombstones
        return ActionsMergeResult(
            items = sortedMerged,
            tombstones = mergedTombstones,
            changedLocal = changedLocal,
            changedRemote = changedRemote,
            deduplicatedLoserIds = deduplicatedLosers
        )
    }

    /**
     * Returns surviving [ActionItem]s that transitioned to completed/done for [todayKey]
     * (or were newly imported already completed for [todayKey]) so their active local
     * reminder notifications can be dismissed immediately after SAF sync.
     */
    fun actionsNeedingNotificationDismissal(
        previousLocalItems: List<ActionItem>,
        mergedItems: List<ActionItem>,
        todayKey: String
    ): List<ActionItem> {
        val prevDoneById = previousLocalItems.associate { it.id to it.isDoneToday(todayKey) }
        return mergedItems.filter { item ->
            item.isDoneToday(todayKey) && prevDoneById[item.id] != true
        }
    }

    private fun collapseDuplicateGroup(
        group: List<ActionItem>,
        mergedTombstones: MutableMap<String, Long>,
        deduplicatedLosers: MutableSet<String>
    ): ActionItem {
        val winner = group.maxWith(compareBy<ActionItem> { it.updatedAt }.thenBy { it.id })
        val rec = winner.effectiveRecurrence()
        val unionDates = group.flatMap { it.completedDates }.distinct().sorted()
        val maxUpdated = group.maxOf { it.updatedAt }
        val anyPinned = group.any { it.pinned }
        val anyDone = if (rec == ActionRecurrenceMode.DAILY) false else group.any { it.done }
        val resolvedReminder = winner.reminderAtMs ?: group.firstNotNullOfOrNull { it.reminderAtMs }
        val tombstoneTs = maxOf(maxUpdated, 1L)
        for (item in group) {
            if (item.id != winner.id) {
                deduplicatedLosers.add(item.id)
                mergedTombstones[item.id] = maxOf(mergedTombstones[item.id] ?: 0L, tombstoneTs)
            }
        }
        return winner.copy(
            done = anyDone,
            completedDates = unionDates,
            pinned = anyPinned,
            reminderAtMs = resolvedReminder,
            updatedAt = maxUpdated
        )
    }

    fun mergeScreenTimeConfig(
        localIgnored: Set<String>,
        remoteIgnored: Set<String>,
        localCycle: String,
        remoteCycle: String,
        localUpdatedAt: Long,
        remoteUpdatedAt: Long,
        localAirlockWindowMode: String = "",
        remoteAirlockWindowMode: String = ""
    ): ScreenTimeConfigMergeResult {
        val mergedIgnored = (localIgnored + remoteIgnored).toSortedSet()
        val winnerCycle = if (remoteUpdatedAt >= localUpdatedAt && remoteCycle.isNotBlank()) {
            remoteCycle
        } else {
            localCycle
        }
        val winnerAirlockWindow = if (remoteUpdatedAt >= localUpdatedAt && remoteAirlockWindowMode.isNotBlank()) {
            remoteAirlockWindowMode
        } else {
            localAirlockWindowMode.ifBlank { remoteAirlockWindowMode }
        }
        return ScreenTimeConfigMergeResult(
            ignoredPackages = mergedIgnored,
            weekCycleMode = winnerCycle,
            updatedAtMs = maxOf(localUpdatedAt, remoteUpdatedAt),
            airlockWindowMode = winnerAirlockWindow
        )
    }

    /**
     * Last-Write-Wins merge for Fleet Sync trigger preferences (`sync_triggers.json`).
     * Converges cleanly with zero ping-pong across phones and tablets.
     */
    fun mergeSyncTriggerConfig(
        local: SyncTriggerConfig,
        remote: SyncTriggerConfig?
    ): SyncTriggerMergeResult {
        if (remote == null) {
            return SyncTriggerMergeResult(
                config = local,
                changedLocal = false,
                changedRemote = true
            )
        }
        if (local.sameFlagsAs(remote)) {
            val maxTs = maxOf(local.updatedAtMs, remote.updatedAtMs)
            return SyncTriggerMergeResult(
                config = local.copy(updatedAtMs = maxTs),
                changedLocal = maxTs != local.updatedAtMs,
                changedRemote = false
            )
        }
        return when {
            remote.updatedAtMs > local.updatedAtMs -> SyncTriggerMergeResult(
                config = remote,
                changedLocal = true,
                changedRemote = false
            )
            local.updatedAtMs > remote.updatedAtMs -> SyncTriggerMergeResult(
                config = local,
                changedLocal = false,
                changedRemote = true
            )
            else -> SyncTriggerMergeResult(
                config = remote,
                changedLocal = true,
                changedRemote = false
            )
        }
    }

    /**
     * Pure gate deciding whether a screen-unlock or auto-pull sync should dispatch now.
     * Bypasses cooldown when [hasPendingDirty] is true (e.g. a notification "Mark Done" happened
     * while the device was locked) while always respecting [inFlightGuardMs] to avoid burst loops.
     */
    fun shouldDispatchAutoPull(
        triggerEnabled: Boolean,
        hasPendingDirty: Boolean,
        nowMs: Long,
        lastSuccessMs: Long,
        lastDispatchMs: Long,
        cooldownMs: Long,
        inFlightGuardMs: Long
    ): Boolean {
        if (!triggerEnabled) return false
        if (nowMs - lastDispatchMs < inFlightGuardMs) return false
        if (!hasPendingDirty && nowMs - lastSuccessMs < cooldownMs) return false
        return true
    }

    enum class SyncPassMode {
        FULL,
        ACTIONS_ONLY,
        SCREEN_TIME_ONLY
    }

    /** Coalesces a queued sync mode with an incoming request without ever dropping a wider domain. */
    fun coalesceSyncPassMode(pending: SyncPassMode?, incoming: SyncPassMode): SyncPassMode = when {
        pending == null -> incoming
        pending == incoming -> pending
        else -> SyncPassMode.FULL
    }

    /** Partial passes (Screen Time only / Actions only) must never advance the full-sync cooldown timestamp. */
    fun shouldUpdateFullPullTimestamp(mode: SyncPassMode): Boolean = (mode == SyncPassMode.FULL)

    /**
     * Decides whether an active posted reminder notification for [item] should be dismissed on a
     * peer device after SAF sync. Handles same-day completions, cross-midnight completions (where
     * yesterday's reminder was marked done after midnight), and remotely deleted items (`item == null`).
     */
    fun shouldDismissActiveNotification(
        item: ActionItem?,
        targetDateKey: String?,
        postDateKey: String?,
        todayKey: String
    ): Boolean {
        if (item == null) return true
        val effectiveDate = targetDateKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: postDateKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: todayKey
        return item.isDoneToday(effectiveDate) || item.isDoneToday(todayKey)
    }
}
