package com.sbf.lightspeed.system.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.util.Log
import com.sbf.lightspeed.search.ActionItemStore
import com.sbf.lightspeed.search.SearchNotesRepo
import com.sbf.lightspeed.search.SearchNotesStore
import com.sbf.lightspeed.search.SearchReminderReceiver
import com.sbf.lightspeed.system.LightspeedBackupEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedUsageStats
import com.sbf.lightspeed.system.defaultPrefs
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Domain sync workers for [LightspeedSafSyncEngine]:
 * 1. Search Hub Notes (.md + explicit _tombstones.json + Scratchpad LWW + _pinned.txt + _order.json + trash)
 * 2. Search Hub Actions (LWW + tombstones + content deduplication)
 * 3. Screen Time Config & Multi-Device Daily Usage Snapshots (isolated from transient remote file EIO/412)
 * 4. Config Vault
 */
internal object SafSyncDomainWorkers {

    private const val TAG = "SafSyncEngine"
    const val SYNC_ROOT_DIR = "LightspeedSync"
    const val NOTES_DIR = "notes"
    const val TRASH_DIR = "trash"
    private const val FILE_PINNED = "_pinned.txt"
    private const val FILE_ORDER = "_order.json"
    private const val FILE_NOTES_TOMBSTONES = "_tombstones.json"
    private const val FILE_SCRATCHPAD_SYNC = "_scratchpad_sync.json"
    const val FILE_ACTIONS = "actions.json"
    const val FILE_ACTION_TOMBSTONES = "actions_tombstones.json"
    const val FILE_SCREENTIME_CONFIG = "screentime_config.json"
    const val FILE_SCREENTIME_USAGE_PREFIX = "screentime_usage_"
    const val FILE_CONFIG_VAULT = "config_vault.json"

    private suspend fun readDocTextWithFreshRetry(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        fileName: String,
        initialDocId: String
    ): String? {
        return try {
            SafSyncIoHelpers.readDocText(resolver, treeUri, initialDocId)
        } catch (e: SecurityException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Transient read failure for '$fileName' (${e.message}); refreshing children and retrying once")
            val refreshed = SafSyncIoHelpers.listChildren(resolver, treeUri, parentDocId)
                .firstOrNull { !it.isDir && it.name == fileName } ?: return null
            SafSyncIoHelpers.readDocText(resolver, treeUri, refreshed.docId)
        }
    }

    // -------------------------------------------------------------------------
    // Domain 1: Search Hub Notes (.md + tombstones + Scratchpad + trash + pins + order)
    // -------------------------------------------------------------------------

    suspend fun syncNotes(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String,
        deviceId: String
    ): Boolean {
        val localDir = File(context.filesDir, SearchNotesStore.DIR).apply { mkdirs() }
        val remoteNotesDirId = SafSyncIoHelpers.ensureDir(resolver, treeUri, syncRootId, NOTES_DIR)
            ?: throw IOException("Cannot create $NOTES_DIR directory")
        val remoteTrashDirId = SafSyncIoHelpers.ensureDir(resolver, treeUri, remoteNotesDirId, TRASH_DIR)

        val localNotes = SafSyncIoHelpers.readLocalNotesMap(localDir)
        val remoteChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, remoteNotesDirId)

        val localTombstones = SafSyncIoHelpers.readLocalNotesTombstones(context)
        val remoteTombChild = remoteChildren.firstOrNull { !it.isDir && it.name == FILE_NOTES_TOMBSTONES }
        val remoteTombstones = if (remoteTombChild != null) {
            val raw = readDocTextWithFreshRetry(resolver, treeUri, remoteNotesDirId, FILE_NOTES_TOMBSTONES, remoteTombChild.docId)
            SafSyncIoHelpers.parseTombstonesJson(raw)
        } else {
            emptyMap()
        }

        val mergedTombstones = LinkedHashMap<String, Long>()
        for ((k, ts) in localTombstones) mergedTombstones[k] = maxOf(mergedTombstones[k] ?: 0L, ts)
        for ((k, ts) in remoteTombstones) mergedTombstones[k] = maxOf(mergedTombstones[k] ?: 0L, ts)

        val remoteNotes = LinkedHashMap<String, SafSyncMergeLogic.NoteSnapshot>()
        for (child in remoteChildren) {
            if (!child.isDir && child.name.endsWith(".md") && child.name != SearchNotesRepo.DRAFT_FILE) {
                val content = readDocTextWithFreshRetry(resolver, treeUri, remoteNotesDirId, child.name, child.docId)
                    ?: continue
                remoteNotes[child.name] = SafSyncMergeLogic.NoteSnapshot(
                    fileName = child.name,
                    content = content,
                    lastModifiedMs = child.lastModified
                )
            }
        }

        val manifest = SafSyncIoHelpers.readLocalManifest(context).toMutableMap()
        val ops = SafSyncMergeLogic.planNotesSync(
            localNotes = localNotes,
            remoteNotes = remoteNotes,
            lastSyncedManifest = manifest,
            deviceTag = deviceId,
            localTombstones = localTombstones,
            remoteTombstones = remoteTombstones
        )
        var localChanged = false
        val activeLocalNames = localNotes.keys.toMutableSet()
        val activeRemoteNames = remoteNotes.keys.toMutableSet()

        for (op in ops) {
            when (op) {
                is SafSyncMergeLogic.NoteSyncOp.WriteLocal -> {
                    File(localDir, op.fileName).writeText(op.content, StandardCharsets.UTF_8)
                    manifest[op.fileName] = SafSyncMergeLogic.sha256Hex(op.content)
                    mergedTombstones.remove(op.fileName)
                    activeLocalNames.add(op.fileName)
                    localChanged = true
                }
                is SafSyncMergeLogic.NoteSyncOp.WriteRemote -> {
                    SafSyncIoHelpers.writeDocText(resolver, treeUri, remoteNotesDirId, op.fileName, "text/markdown", op.content)
                    manifest[op.fileName] = SafSyncMergeLogic.sha256Hex(op.content)
                    mergedTombstones.remove(op.fileName)
                    activeRemoteNames.add(op.fileName)
                }
                is SafSyncMergeLogic.NoteSyncOp.ConflictPreserve -> {
                    File(localDir, op.conflictFileName).writeText(op.localContent, StandardCharsets.UTF_8)
                    SafSyncIoHelpers.writeDocText(resolver, treeUri, remoteNotesDirId, op.conflictFileName, "text/markdown", op.localContent)
                    File(localDir, op.fileName).writeText(op.remoteContent, StandardCharsets.UTF_8)
                    manifest[op.conflictFileName] = SafSyncMergeLogic.sha256Hex(op.localContent)
                    manifest[op.fileName] = SafSyncMergeLogic.sha256Hex(op.remoteContent)
                    mergedTombstones.remove(op.fileName)
                    activeLocalNames.add(op.conflictFileName)
                    activeLocalNames.add(op.fileName)
                    activeRemoteNames.add(op.conflictFileName)
                    localChanged = true
                }
                is SafSyncMergeLogic.NoteSyncOp.DeleteLocal -> {
                    File(localDir, op.fileName).delete()
                    manifest.remove(op.fileName)
                    activeLocalNames.remove(op.fileName)
                    localChanged = true
                }
                is SafSyncMergeLogic.NoteSyncOp.DeleteRemote -> {
                    remoteChildren.firstOrNull { it.name == op.fileName }?.let {
                        SafSyncIoHelpers.deleteDoc(resolver, treeUri, it.docId)
                    }
                    manifest.remove(op.fileName)
                    activeRemoteNames.remove(op.fileName)
                    if (mergedTombstones[op.fileName] == null) {
                        mergedTombstones[op.fileName] = System.currentTimeMillis()
                    }
                }
            }
        }
        for ((name, snap) in localNotes) {
            if (remoteNotes[name]?.sha256 == snap.sha256) {
                manifest[name] = snap.sha256
            }
        }
        SafSyncIoHelpers.writeLocalManifest(context, manifest)
        if (mergedTombstones != localTombstones) {
            SafSyncIoHelpers.writeLocalNotesTombstones(context, mergedTombstones)
        }
        if (mergedTombstones != remoteTombstones || (mergedTombstones.isNotEmpty() && remoteTombChild == null)) {
            SafSyncIoHelpers.writeDocText(
                resolver,
                treeUri,
                remoteNotesDirId,
                FILE_NOTES_TOMBSTONES,
                "application/json",
                SafSyncIoHelpers.serializeTombstonesJson(mergedTombstones)
            )
        }

        // Sync Scratchpad Draft (`_scratchpad_draft.md` <-> `notes/_scratchpad_sync.json`) via LWW
        if (syncScratchpadDraft(context, resolver, treeUri, localDir, remoteNotesDirId, remoteChildren)) {
            localChanged = true
        }

        // Sync _pinned.txt (union)
        val localPinnedFile = File(localDir, FILE_PINNED)
        val localPins = if (localPinnedFile.exists()) {
            localPinnedFile.readLines(StandardCharsets.UTF_8).map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        } else emptySet()
        val remotePinnedChild = remoteChildren.firstOrNull { it.name == FILE_PINNED }
        val remotePins = if (remotePinnedChild != null) {
            (readDocTextWithFreshRetry(resolver, treeUri, remoteNotesDirId, FILE_PINNED, remotePinnedChild.docId) ?: "")
                .lines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
        } else emptySet()
        val mergedPins = SafSyncMergeLogic.mergePinnedSets(localPins, remotePins)
        val pinsText = mergedPins.joinToString("\n")
        if (mergedPins != localPins) {
            localPinnedFile.writeText(pinsText, StandardCharsets.UTF_8)
            localChanged = true
        }
        if (mergedPins != remotePins) {
            SafSyncIoHelpers.writeDocText(resolver, treeUri, remoteNotesDirId, FILE_PINNED, "text/plain", pinsText)
        }

        // Sync _order.json (distinct union)
        val localOrder = SearchNotesStore.readCustomOrder(context)
        val remoteOrderChild = remoteChildren.firstOrNull { it.name == FILE_ORDER }
        val remoteOrder = if (remoteOrderChild != null) {
            val raw = readDocTextWithFreshRetry(resolver, treeUri, remoteNotesDirId, FILE_ORDER, remoteOrderChild.docId)
            SafSyncIoHelpers.parseStringArray(raw)
        } else emptyList()
        val mergedOrder = SafSyncMergeLogic.mergeOrderLists(localOrder, remoteOrder)
        if (mergedOrder != localOrder) {
            context.defaultPrefs().edit()
                .putString(LightspeedPreferences.KEY_SEARCH_NOTES_CUSTOM_ORDER, JSONArray(mergedOrder).toString())
                .apply()
            localChanged = true
        }
        if (mergedOrder != remoteOrder) {
            SafSyncIoHelpers.writeDocText(resolver, treeUri, remoteNotesDirId, FILE_ORDER, "application/json", JSONArray(mergedOrder).toString())
        }

        // Sync trash/*.md (union pull/push of trashed files using post-op active note sets)
        if (remoteTrashDirId != null) {
            val localTrashDir = File(localDir, TRASH_DIR).apply { mkdirs() }
            val localTrash = SafSyncIoHelpers.readLocalNotesMap(localTrashDir)
            val remoteTrashChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, remoteTrashDirId)
            val remoteTrashNames = remoteTrashChildren.filter { !it.isDir && it.name.endsWith(".md") }.map { it.name }.toSet()
            for ((name, snap) in localTrash) {
                if (name !in remoteTrashNames && name !in activeLocalNames && name !in activeRemoteNames) {
                    SafSyncIoHelpers.writeDocText(resolver, treeUri, remoteTrashDirId, name, "text/markdown", snap.content)
                }
            }
            for (child in remoteTrashChildren) {
                if (!child.isDir && child.name.endsWith(".md") && child.name !in localTrash && child.name !in activeLocalNames) {
                    readDocTextWithFreshRetry(resolver, treeUri, remoteTrashDirId, child.name, child.docId)?.let { content ->
                        File(localTrashDir, child.name).writeText(content, StandardCharsets.UTF_8)
                        localChanged = true
                    }
                }
            }
        }
        return localChanged
    }

    private suspend fun syncScratchpadDraft(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        localDir: File,
        remoteNotesDirId: String,
        remoteChildren: List<SafSyncIoHelpers.DocEntry>
    ): Boolean {
        val localDraftFile = File(localDir, SearchNotesRepo.DRAFT_FILE)
        val localText = if (localDraftFile.exists()) localDraftFile.readText(StandardCharsets.UTF_8) else ""
        val (metaUpdatedMs, metaClearedMs) = SafSyncIoHelpers.readLocalScratchpadMeta(context)
        val effectiveLocalUpdated = if (metaUpdatedMs > 0L) {
            metaUpdatedMs
        } else if (localText.trim().isNotEmpty()) {
            localDraftFile.lastModified().coerceAtLeast(1L)
        } else {
            0L
        }
        val localSnap = SafSyncMergeLogic.ScratchpadSnapshot(
            content = localText,
            updatedAtMs = effectiveLocalUpdated,
            clearedAtMs = metaClearedMs
        )

        val remoteChild = remoteChildren.firstOrNull { !it.isDir && it.name == FILE_SCRATCHPAD_SYNC }
        val remoteSnap = if (remoteChild != null) {
            val raw = readDocTextWithFreshRetry(resolver, treeUri, remoteNotesDirId, FILE_SCRATCHPAD_SYNC, remoteChild.docId)
            SafSyncIoHelpers.parseScratchpadSyncJson(raw)
        } else null

        val merged = SafSyncMergeLogic.mergeScratchpadDraft(localSnap, remoteSnap)
        var localChanged = false
        if (merged.changedLocal) {
            val targetText = merged.snapshot.effectiveContent
            if (targetText.trim().isEmpty()) {
                if (localDraftFile.exists()) localDraftFile.delete()
            } else {
                localDraftFile.writeText(targetText, StandardCharsets.UTF_8)
            }
            SafSyncIoHelpers.writeLocalScratchpadMeta(context, merged.snapshot.updatedAtMs, merged.snapshot.clearedAtMs)
            localChanged = true
        }
        if (merged.changedRemote) {
            SafSyncIoHelpers.writeDocText(
                resolver,
                treeUri,
                remoteNotesDirId,
                FILE_SCRATCHPAD_SYNC,
                "application/json",
                SafSyncIoHelpers.serializeScratchpadSyncJson(merged.snapshot)
            )
        }
        return localChanged
    }

    // -------------------------------------------------------------------------
    // Domain 2: Actions (Tasks / Habits / Reminders)
    // -------------------------------------------------------------------------

    suspend fun syncActions(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String
    ): Boolean {
        val localItems = ActionItemStore.load(context)
        val localTombstones = SafSyncIoHelpers.readLocalActionTombstones(context)

        val rootChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRootId)
        val remoteActionsChild = rootChildren.firstOrNull { !it.isDir && it.name == FILE_ACTIONS }
        val remoteTombChild = rootChildren.firstOrNull { !it.isDir && it.name == FILE_ACTION_TOMBSTONES }

        val remoteItems = if (remoteActionsChild != null) {
            val raw = readDocTextWithFreshRetry(resolver, treeUri, syncRootId, FILE_ACTIONS, remoteActionsChild.docId)
            SafSyncIoHelpers.parseActionsJson(raw)
        } else emptyList()
        val remoteTombstones = if (remoteTombChild != null) {
            val raw = readDocTextWithFreshRetry(resolver, treeUri, syncRootId, FILE_ACTION_TOMBSTONES, remoteTombChild.docId)
            SafSyncIoHelpers.parseTombstonesJson(raw)
        } else emptyMap()

        val result = SafSyncMergeLogic.mergeActions(localItems, remoteItems, localTombstones, remoteTombstones)
        if (result.deduplicatedLoserIds.isNotEmpty()) {
            for (loserId in result.deduplicatedLoserIds) {
                try {
                    SearchReminderReceiver.cancel(context, loserId)
                } catch (_: Exception) {
                }
            }
        }
        if (result.changedLocal) {
            val survivingIds = result.items.map { it.id }.toSet()
            for (old in localItems) {
                if (old.id !in survivingIds) {
                    try {
                        SearchReminderReceiver.cancel(context, old.id)
                    } catch (_: Exception) {
                    }
                }
            }
            ActionItemStore.saveWithoutTombstoneDiff(context, result.items)
            SafSyncIoHelpers.writeLocalActionTombstones(context, result.tombstones)
        }
        if (result.changedRemote || remoteActionsChild == null || (result.tombstones.isNotEmpty() && remoteTombChild == null)) {
            SafSyncIoHelpers.writeDocText(
                resolver,
                treeUri,
                syncRootId,
                FILE_ACTIONS,
                "application/json",
                SafSyncIoHelpers.serializeActionsJson(result.items)
            )
            SafSyncIoHelpers.writeDocText(
                resolver,
                treeUri,
                syncRootId,
                FILE_ACTION_TOMBSTONES,
                "application/json",
                SafSyncIoHelpers.serializeTombstonesJson(result.tombstones)
            )
        }
        return result.changedLocal
    }

    // -------------------------------------------------------------------------
    // Domain 3: Screen Time Config & Multi-Device Usage Snapshots
    // -------------------------------------------------------------------------

    suspend fun syncScreenTimeConfig(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String
    ): Boolean {
        val prefs = context.defaultPrefs()
        val localIgnored = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()
        val localCycle = prefs.getString(LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE, LightspeedPreferences.WEEK_CYCLE_SATURDAY)
            ?: LightspeedPreferences.WEEK_CYCLE_SATURDAY
        val localUpdatedAt = prefs.getLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, 0L)

        val rootChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRootId)
        val remoteChild = rootChildren.firstOrNull { !it.isDir && it.name == FILE_SCREENTIME_CONFIG }
        val remoteJson = remoteChild?.let {
            readDocTextWithFreshRetry(resolver, treeUri, syncRootId, FILE_SCREENTIME_CONFIG, it.docId)
        }?.let {
            try { JSONObject(it) } catch (_: Exception) { null }
        }

        val remoteIgnored = mutableSetOf<String>()
        remoteJson?.optJSONArray("ignoredPackages")?.let { arr ->
            for (i in 0 until arr.length()) remoteIgnored.add(arr.optString(i))
        }
        val remoteCycle = remoteJson?.optString("weekCycleMode", "") ?: ""
        val remoteUpdatedAt = remoteJson?.optLong("updatedAtMs", 0L) ?: 0L

        val merged = SafSyncMergeLogic.mergeScreenTimeConfig(
            localIgnored = localIgnored,
            remoteIgnored = remoteIgnored,
            localCycle = localCycle,
            remoteCycle = remoteCycle,
            localUpdatedAt = localUpdatedAt,
            remoteUpdatedAt = remoteUpdatedAt
        )

        var localChanged = false
        if (merged.ignoredPackages != localIgnored || merged.weekCycleMode != localCycle) {
            prefs.edit()
                .putStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, merged.ignoredPackages)
                .putString(LightspeedPreferences.KEY_SCREEN_TIME_WEEK_CYCLE_MODE, merged.weekCycleMode)
                .putLong(LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, merged.updatedAtMs.coerceAtLeast(System.currentTimeMillis()))
                .apply()
            localChanged = true
        }
        if (remoteChild == null || merged.ignoredPackages != remoteIgnored || merged.weekCycleMode != remoteCycle) {
            val out = JSONObject().apply {
                put("ignoredPackages", JSONArray(merged.ignoredPackages.toList()))
                put("weekCycleMode", merged.weekCycleMode)
                put("updatedAtMs", merged.updatedAtMs.coerceAtLeast(System.currentTimeMillis()))
            }
            SafSyncIoHelpers.writeDocText(resolver, treeUri, syncRootId, FILE_SCREENTIME_CONFIG, "application/json", out.toString())
        }
        return localChanged
    }

    suspend fun syncDailyScreenTimeUsage(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String,
        deviceId: String,
        currentSnapshots: List<SafSyncMergeLogic.DailyScreenTimeSnapshot>,
        onUpdateSnapshots: (List<SafSyncMergeLogic.DailyScreenTimeSnapshot>) -> Unit
    ): Boolean {
        val prefs = context.defaultPrefs()
        val now = System.currentTimeMillis()
        val dateKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(now))
        val deviceName = Build.MODEL?.takeIf { it.isNotBlank() } ?: deviceId

        if (LightspeedUsageStats.hasUsageAccess(context)) {
            val globalIgnored = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()
            val localIgnored = prefs.getStringSet(LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES, emptySet()) ?: emptySet()
            val allIgnored = globalIgnored + localIgnored
            val spanSpecs = listOf("1d" to 1, "7d" to 7, "30d" to 30, "365d" to 365)
            val spanBuckets = LinkedHashMap<String, SafSyncMergeLogic.ScreenTimeSpanBucket>(spanSpecs.size)
            for ((spanKey, days) in spanSpecs) {
                val map = LightspeedUsageStats.usageMillisByPackage(context, days = days)
                val built = SafSyncMergeLogic.buildDailyScreenTimeSnapshot(
                    deviceId = deviceId,
                    dateKey = dateKey,
                    usageByPackage = map,
                    ignoredPackages = allIgnored,
                    updatedAtMs = now,
                    maxApps = 25,
                    deviceName = deviceName
                )
                spanBuckets[spanKey] = SafSyncMergeLogic.ScreenTimeSpanBucket(
                    totalForegroundMs = built.totalForegroundMs,
                    topApps = built.topApps
                )
            }
            val dayBucket = spanBuckets["1d"]
            val hasAnyUsage = spanBuckets.values.any { it.totalForegroundMs > 0L }
            if (hasAnyUsage && dayBucket != null) {
                val topJson = JSONObject()
                for ((pkg, ms) in dayBucket.topApps) {
                    topJson.put(pkg, ms)
                }
                val spansJson = JSONObject()
                for ((spanKey, bucket) in spanBuckets) {
                    val bTop = JSONObject()
                    for ((pkg, ms) in bucket.topApps) {
                        bTop.put(pkg, ms)
                    }
                    spansJson.put(spanKey, JSONObject().apply {
                        put("totalForegroundMs", bucket.totalForegroundMs)
                        put("topApps", bTop)
                    })
                }
                val out = JSONObject().apply {
                    put("deviceId", deviceId)
                    put("deviceName", deviceName)
                    put("dateKey", dateKey)
                    put("totalForegroundMs", dayBucket.totalForegroundMs)
                    put("topApps", topJson)
                    put("spans", spansJson)
                    put("updatedAtMs", now)
                }
                try {
                    SafSyncIoHelpers.writeDocText(
                        resolver,
                        treeUri,
                        syncRootId,
                        "$FILE_SCREENTIME_USAGE_PREFIX$deviceId.json",
                        "application/json",
                        out.toString()
                    )
                } catch (e: SecurityException) {
                    throw e
                } catch (e: IOException) {
                    Log.w(TAG, "Skipping transient Screen Time snapshot upload failure", e)
                }
            }
        }

        val rootChildren = try {
            SafSyncIoHelpers.listChildren(resolver, treeUri, syncRootId)
        } catch (e: SecurityException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Skipping remote Screen Time snapshot listing due to transient I/O", e)
            return false
        }

        val remoteSnapshots = mutableListOf<SafSyncMergeLogic.DailyScreenTimeSnapshot>()
        for (child in rootChildren) {
            if (child.isDir || !child.name.startsWith(FILE_SCREENTIME_USAGE_PREFIX) || !child.name.endsWith(".json")) continue
            val text = try {
                readDocTextWithFreshRetry(resolver, treeUri, syncRootId, child.name, child.docId)
            } catch (e: SecurityException) {
                throw e
            } catch (e: IOException) {
                Log.w(TAG, "Skipping remote Screen Time file '${child.name}' due to transient EIO/412", e)
                continue
            } ?: continue
            val snap = SafSyncIoHelpers.parseDailyScreenTimeSnapshot(text) ?: continue
            if (snap.deviceId != deviceId && snap.dateKey == dateKey) {
                remoteSnapshots.add(snap)
            }
        }
        onUpdateSnapshots(remoteSnapshots)
        SafSyncIoHelpers.writeCachedRemoteScreenTimeSnapshots(context, remoteSnapshots)
        return currentSnapshots != remoteSnapshots
    }

    // -------------------------------------------------------------------------
    // Domain 4: Config Vault (gated by exportedAt + deviceId)
    // -------------------------------------------------------------------------

    suspend fun syncConfigVault(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String,
        deviceId: String
    ) {
        val rootChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRootId)
        val remoteChild = rootChildren.firstOrNull { !it.isDir && it.name == FILE_CONFIG_VAULT }
        val remoteText = remoteChild?.let {
            readDocTextWithFreshRetry(resolver, treeUri, syncRootId, FILE_CONFIG_VAULT, it.docId)
        }
        val lastAppliedRemoteTs = SafSyncIoHelpers.readLastRemoteVaultTs(context)

        if (remoteText != null) {
            try {
                val obj = JSONObject(remoteText)
                val remoteTs = obj.optLong("exportedAt", 0L)
                val remoteDev = obj.optString("syncDeviceId", "")
                if (remoteTs > lastAppliedRemoteTs && remoteDev.isNotBlank() && remoteDev != deviceId) {
                    LightspeedBackupEngine.importFromJson(context, remoteText)
                    SafSyncIoHelpers.writeLastRemoteVaultTs(context, remoteTs)
                    return
                }
            } catch (e: Exception) {
                Log.w(TAG, "Skipping malformed remote config_vault.json", e)
            }
        }

        val exported = JSONObject(LightspeedBackupEngine.exportToJson(context)).apply {
            put("syncDeviceId", deviceId)
        }
        SafSyncIoHelpers.writeDocText(resolver, treeUri, syncRootId, FILE_CONFIG_VAULT, "application/json", exported.toString())
    }

    suspend fun inspectRemoteFolderLocked(
        resolver: ContentResolver,
        treeUri: Uri
    ): LightspeedSafSyncEngine.RemoteFolderInventory {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val syncRoot = SafSyncIoHelpers.listChildren(resolver, treeUri, rootDocId)
            .firstOrNull { it.isDir && it.name == SYNC_ROOT_DIR }
            ?: return LightspeedSafSyncEngine.RemoteFolderInventory(hasSyncRoot = false)
        val children = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRoot.docId)
        val notesDir = children.firstOrNull { it.isDir && it.name == NOTES_DIR }
        val notesChildren = if (notesDir != null) {
            SafSyncIoHelpers.listChildren(resolver, treeUri, notesDir.docId)
        } else emptyList()
        val notesCount = notesChildren.count {
            !it.isDir && it.name.endsWith(".md") && it.name != SearchNotesRepo.DRAFT_FILE
        }
        val hasScratchpad = notesChildren.any { !it.isDir && it.name == FILE_SCRATCHPAD_SYNC }
        val hasNotes = notesDir != null && (notesCount > 0 || hasScratchpad || notesChildren.isNotEmpty())
        val hasActions = children.any { !it.isDir && (it.name == FILE_ACTIONS || it.name == FILE_ACTION_TOMBSTONES) }
        val hasScreenTime = children.any {
            !it.isDir && (it.name == FILE_SCREENTIME_CONFIG || it.name.startsWith(FILE_SCREENTIME_USAGE_PREFIX))
        }
        val hasConfigVault = children.any { !it.isDir && it.name == FILE_CONFIG_VAULT }
        return LightspeedSafSyncEngine.RemoteFolderInventory(
            hasSyncRoot = true,
            hasNotes = hasNotes,
            notesCount = notesCount,
            hasActions = hasActions,
            hasScreenTime = hasScreenTime,
            hasConfigVault = hasConfigVault
        )
    }

    suspend fun executeRemoteClear(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        plan: SafSyncMergeLogic.RemoteClearPlan
    ): LightspeedSafSyncEngine.RemoteFolderInventory {
        val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
        val syncRoot = SafSyncIoHelpers.listChildren(resolver, treeUri, rootDocId)
            .firstOrNull { it.isDir && it.name == SYNC_ROOT_DIR }
        if (syncRoot != null) {
            val children = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRoot.docId)
            if (plan.deleteSyncRootDir) {
                SafSyncIoHelpers.deleteDoc(resolver, treeUri, syncRoot.docId)
            } else {
                for (child in children) {
                    val shouldDelete = when {
                        plan.deleteNotesDir && child.isDir && child.name == NOTES_DIR -> true
                        plan.deleteActionsFiles && !child.isDir &&
                            (child.name == FILE_ACTIONS || child.name == FILE_ACTION_TOMBSTONES) -> true
                        plan.deleteScreenTimeFiles && !child.isDir &&
                            (child.name == FILE_SCREENTIME_CONFIG || child.name.startsWith(FILE_SCREENTIME_USAGE_PREFIX)) -> true
                        plan.deleteConfigVaultFile && !child.isDir && child.name == FILE_CONFIG_VAULT -> true
                        else -> false
                    }
                    if (shouldDelete) {
                        SafSyncIoHelpers.deleteDoc(resolver, treeUri, child.docId)
                    }
                }
            }
        }
        SafSyncIoHelpers.clearLocalSyncBookkeeping(
            context = context,
            resetManifest = plan.resetLocalNotesManifest,
            resetTombstones = plan.resetLocalActionTombstones,
            resetVaultTs = plan.resetLocalVaultTs
        )
        return inspectRemoteFolderLocked(resolver, treeUri)
    }
}
