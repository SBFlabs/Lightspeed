package com.sbf.lightspeed.system.sync

import android.content.Context
import android.content.Intent
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.util.Log
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.UUID
import java.util.concurrent.atomic.AtomicLong

/**
 * 100% offline, zero-INTERNET multi-device SAF Live Sync Engine (Infinity-gated).
 * Compatible with Syncthing / Nextcloud / Koofr / WebDAV-mounted SAF folders.
 * Syncs Notes (.md + Scratchpad LWW), Actions (Tasks/Habits/Reminders), Screen Time, and Config Vault.
 * Explicitly skips Calendar. Zero periodic timers and zero WakeLocks.
 */
object LightspeedSafSyncEngine {

    private const val TAG = "SafSyncEngine"

    private const val SAF_QUERY_TIMEOUT_MS = 8_000L
    private const val SAF_SYNC_TIMEOUT_MS = 60_000L
    const val AUTO_PULL_COOLDOWN_MS = 60_000L
    const val AUTO_PULL_INTERACTIVE_COOLDOWN_MS = 15_000L
    const val SCREEN_UNLOCK_DEBOUNCE_MS = 1_200L
    private const val AUTO_PULL_OBSERVER_COOLDOWN_MS = 5_000L
    private const val AUTO_PULL_INFLIGHT_GUARD_MS = 4_000L
    private const val SCREEN_TIME_PULL_COOLDOWN_MS = 30_000L
    private val TREE_WARMUP_BACKOFF_MS = longArrayOf(0L, 350L, 900L)

    enum class PullSource {
        APP_OPEN,
        SCREEN_UNLOCK,
        FOLDER_WATCHER
    }

    enum class SyncState {
        DISABLED,
        READY,
        SYNCING,
        SYNCED,
        NEEDS_RECONNECT,
        ERROR
    }

    data class SyncStatusInfo(
        val state: SyncState,
        val folderLabel: String? = null,
        val lastSyncMs: Long = 0L,
        val detail: String? = null
    )

    data class RemoteFolderInventory(
        val hasSyncRoot: Boolean = false,
        val hasNotes: Boolean = false,
        val notesCount: Int = 0,
        val hasActions: Boolean = false,
        val hasScreenTime: Boolean = false,
        val hasConfigVault: Boolean = false,
        val vaultSliceCount: Int = 0,
        val remoteGearSetIds: Set<String> = emptySet()
    ) {
        val hasAnyData: Boolean get() = hasNotes || hasActions || hasScreenTime || hasConfigVault
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val runLock = Any()
    private val runIdGenerator = AtomicLong(0L)
    @Volatile private var activeRunId: Long = 0L
    @Volatile private var activeRunStartMs: Long = 0L
    @Volatile private var activeRunJob: Job? = null
    private var debounceJob: Job? = null
    @Volatile private var pendingCoalescedMode: SafSyncMergeLogic.SyncPassMode? = null
    @Volatile private var lastAutoPullSuccessMs = 0L
    @Volatile private var lastActionsPullSuccessMs = 0L
    @Volatile private var lastAutoPullDispatchMs = 0L
    @Volatile private var lastActionsPullDispatchMs = 0L
    @Volatile private var lastScreenTimePullMs = 0L

    private val observerLock = Any()
    private var registeredTreeObserver: ContentObserver? = null
    private var registeredObserverUri: Uri? = null

    private val _status = MutableStateFlow(SyncStatusInfo(SyncState.DISABLED))
    val status: StateFlow<SyncStatusInfo> = _status.asStateFlow()

    private val _remoteInventory = MutableStateFlow(RemoteFolderInventory())
    val remoteInventory: StateFlow<RemoteFolderInventory> = _remoteInventory.asStateFlow()

    private val _syncDataEpoch = MutableStateFlow(0L)
    val syncDataEpoch: StateFlow<Long> = _syncDataEpoch.asStateFlow()

    private val _remoteScreenTimeSnapshots = MutableStateFlow<List<SafSyncMergeLogic.DailyScreenTimeSnapshot>>(emptyList())
    val remoteScreenTimeSnapshots: StateFlow<List<SafSyncMergeLogic.DailyScreenTimeSnapshot>> =
        _remoteScreenTimeSnapshots.asStateFlow()

    fun getSyncScope(context: Context): SafSyncMergeLogic.SyncScope {
        val prefs = context.defaultPrefs()
        return SafSyncMergeLogic.SyncScope(
            notes = prefs.getBoolean(LightspeedPreferences.KEY_SAF_SYNC_NOTES_ENABLED, true),
            actions = prefs.getBoolean(LightspeedPreferences.KEY_SAF_SYNC_ACTIONS_ENABLED, true),
            screenTime = prefs.getBoolean(LightspeedPreferences.KEY_SAF_SYNC_SCREENTIME_ENABLED, true),
            configVault = prefs.getBoolean(LightspeedPreferences.KEY_SAF_SYNC_VAULT_ENABLED, false)
        )
    }

    fun setCategoryEnabled(context: Context, category: SafSyncMergeLogic.SyncCategory, enabled: Boolean) {
        val key = when (category) {
            SafSyncMergeLogic.SyncCategory.NOTES -> LightspeedPreferences.KEY_SAF_SYNC_NOTES_ENABLED
            SafSyncMergeLogic.SyncCategory.ACTIONS -> LightspeedPreferences.KEY_SAF_SYNC_ACTIONS_ENABLED
            SafSyncMergeLogic.SyncCategory.SCREEN_TIME -> LightspeedPreferences.KEY_SAF_SYNC_SCREENTIME_ENABLED
            SafSyncMergeLogic.SyncCategory.CONFIG_VAULT -> LightspeedPreferences.KEY_SAF_SYNC_VAULT_ENABLED
        }
        context.defaultPrefs().edit().putBoolean(key, enabled).apply()
    }

    fun setSyncScope(context: Context, syncScope: SafSyncMergeLogic.SyncScope) {
        context.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_NOTES_ENABLED, syncScope.notes)
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_ACTIONS_ENABLED, syncScope.actions)
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_SCREENTIME_ENABLED, syncScope.screenTime)
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_VAULT_ENABLED, syncScope.configVault)
            .apply()
    }

    fun slicePrefKey(sliceId: String): String = SafSyncIoHelpers.slicePrefKey(sliceId)

    fun isVaultSliceEnabled(context: Context, sliceId: String): Boolean =
        context.defaultPrefs().getBoolean(slicePrefKey(sliceId), false)

    fun setVaultSliceEnabled(context: Context, sliceId: String, enabled: Boolean) {
        context.defaultPrefs().edit().putBoolean(slicePrefKey(sliceId), enabled).apply()
    }

    fun discoverGearSetIds(context: Context): List<String> =
        SafSyncIoHelpers.discoverGearSetIds(context, _remoteInventory.value.remoteGearSetIds)

    fun getEnabledVaultSlices(
        context: Context,
        gearSetIds: Collection<String> = discoverGearSetIds(context)
    ): Set<String> {
        val prefs = context.defaultPrefs()
        val out = linkedSetOf<String>()
        for (slice in SafSyncGranularVaultLogic.VaultSlice.entries) {
            if (prefs.getBoolean(slicePrefKey(slice.id), false)) {
                out.add(slice.id)
            }
        }
        for (setId in gearSetIds) {
            val sliceId = SafSyncGranularVaultLogic.gearSetSliceId(setId)
            if (prefs.getBoolean(slicePrefKey(sliceId), false)) {
                out.add(sliceId)
            }
        }
        return out
    }

    fun hasAnySyncTargetEnabled(context: Context): Boolean {
        val s = getSyncScope(context)
        return s.notes || s.actions || s.screenTime || getEnabledVaultSlices(context).isNotEmpty()
    }

    fun getOrCreateDeviceId(context: Context): String {
        val prefs = context.defaultPrefs()
        val existing = prefs.getString(LightspeedPreferences.KEY_SAF_SYNC_DEVICE_ID, null)
        if (!existing.isNullOrBlank()) return existing
        val created = "ls-${UUID.randomUUID().toString().take(8)}"
        prefs.edit().putString(LightspeedPreferences.KEY_SAF_SYNC_DEVICE_ID, created).apply()
        return created
    }

    fun isSyncEnabled(context: Context): Boolean =
        context.defaultPrefs().getBoolean(LightspeedPreferences.KEY_SAF_SYNC_ENABLED, false)

    fun getSyncTriggers(context: Context): SafSyncMergeLogic.SyncTriggerConfig {
        val prefs = context.defaultPrefs()
        return SafSyncMergeLogic.SyncTriggerConfig(
            appOpen = prefs.getBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_APP_OPEN, true),
            screenUnlock = prefs.getBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_SCREEN_UNLOCK, true),
            onEdit = prefs.getBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_ON_EDIT, true),
            folderWatcher = prefs.getBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_FOLDER_WATCHER, true),
            updatedAtMs = prefs.getLong(LightspeedPreferences.KEY_SYNC_TRIGGERS_UPDATED_AT, 0L)
        )
    }

    fun updateSyncTriggers(
        context: Context,
        transform: (SafSyncMergeLogic.SyncTriggerConfig) -> SafSyncMergeLogic.SyncTriggerConfig
    ): SafSyncMergeLogic.SyncTriggerConfig {
        val appCtx = context.applicationContext
        val current = getSyncTriggers(appCtx)
        val next = transform(current).copy(updatedAtMs = System.currentTimeMillis())
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_APP_OPEN, next.appOpen)
            .putBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_SCREEN_UNLOCK, next.screenUnlock)
            .putBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_ON_EDIT, next.onEdit)
            .putBoolean(LightspeedPreferences.KEY_SYNC_TRIGGER_FOLDER_WATCHER, next.folderWatcher)
            .putLong(LightspeedPreferences.KEY_SYNC_TRIGGERS_UPDATED_AT, next.updatedAtMs)
            .apply()
        setScreenInteractive(appCtx, true)
        scheduleDebouncedSync(appCtx, delayMs = 600L, bypassOnEditGate = true)
        return next
    }

    /** Synchronously marks unsynced local changes (e.g. notification "Mark Done") so Screen Unlock flushes them even if Doze kills a background receiver. */
    fun markPendingDirtySync(context: Context) {
        val appCtx = context.applicationContext
        if (!isSyncEnabled(appCtx) || getTreeUri(appCtx) == null) return
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, true)
            .commit()
    }

    /** Clears pending-dirty flag synchronously after an awaited notification Mark Done push succeeds. */
    fun clearPendingDirtySync(context: Context) {
        val appCtx = context.applicationContext
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, false)
            .commit()
    }

    /** Lightweight, debounced/coalesced Screen Unlock entry point (`ACTION_USER_PRESENT` or unlocked `ACTION_SCREEN_ON`). */
    fun onScreenUnlocked(context: Context) {
        val appCtx = context.applicationContext
        setScreenInteractive(appCtx, true)
        scheduleAutoPull(
            context = appCtx,
            minIntervalMs = AUTO_PULL_INTERACTIVE_COOLDOWN_MS,
            source = PullSource.SCREEN_UNLOCK
        )
    }

    fun getTreeUri(context: Context): Uri? {
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SAF_SYNC_TREE_URI, null)
        if (raw.isNullOrBlank()) return null
        return try {
            Uri.parse(raw)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Registers a passive zero-wakelock [ContentObserver] on the SAF tree ONLY while the device screen
     * is interactive and unlocked; immediately unregisters on `ACTION_SCREEN_OFF` or folder disconnect.
     */
    fun setScreenInteractive(context: Context, interactive: Boolean) {
        val appCtx = context.applicationContext
        synchronized(observerLock) {
            if (!interactive || !isSyncEnabled(appCtx) || !LightspeedInfinityManager.isUnlocked(appCtx) ||
                !getSyncTriggers(appCtx).folderWatcher
            ) {
                unregisterTreeObserverLocked(appCtx)
                return
            }
            val uri = getTreeUri(appCtx)
            if (uri == null) {
                unregisterTreeObserverLocked(appCtx)
                return
            }
            if (registeredTreeObserver != null && registeredObserverUri == uri) return
            unregisterTreeObserverLocked(appCtx)
            val obs = object : ContentObserver(Handler(Looper.getMainLooper())) {
                override fun onChange(selfChange: Boolean) {
                    if (!selfChange) {
                        scheduleAutoPull(
                            context = appCtx,
                            minIntervalMs = AUTO_PULL_OBSERVER_COOLDOWN_MS,
                            source = PullSource.FOLDER_WATCHER
                        )
                    }
                }
            }
            try {
                appCtx.contentResolver.registerContentObserver(uri, true, obs)
                registeredTreeObserver = obs
                registeredObserverUri = uri
            } catch (e: Exception) {
                Log.w(TAG, "Unable to register passive SAF tree observer", e)
            }
        }
    }

    private fun unregisterTreeObserverLocked(context: Context) {
        val obs = registeredTreeObserver ?: return
        registeredTreeObserver = null
        registeredObserverUri = null
        try {
            context.contentResolver.unregisterContentObserver(obs)
        } catch (_: Exception) {
        }
    }

    suspend fun onTreePicked(context: Context, treeUri: Uri, autoSync: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            try {
                val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                appCtx.contentResolver.takePersistableUriPermission(treeUri, flags)
                appCtx.defaultPrefs().edit()
                    .putString(LightspeedPreferences.KEY_SAF_SYNC_TREE_URI, treeUri.toString())
                    .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_ENABLED, true)
                    .apply()
                setScreenInteractive(appCtx, true)
                refreshStatus(appCtx)
                if (autoSync) {
                    scheduleDebouncedSync(appCtx, delayMs = 200L)
                }
                true
            } catch (e: Exception) {
                Log.w(TAG, "Failed to persist SAF tree URI", e)
                _status.value = SyncStatusInfo(SyncState.NEEDS_RECONNECT, detail = e.message)
                false
            }
        }

    fun setSyncEnabled(context: Context, enabled: Boolean) {
        val appCtx = context.applicationContext
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_ENABLED, enabled)
            .apply()
        setScreenInteractive(appCtx, enabled)
        scope.launch {
            refreshStatus(appCtx)
            if (enabled) {
                scheduleDebouncedSync(appCtx, delayMs = 250L)
            }
        }
    }

    fun disconnectFolder(context: Context) {
        val appCtx = context.applicationContext
        val oldUri = getTreeUri(appCtx)
        synchronized(observerLock) {
            unregisterTreeObserverLocked(appCtx)
        }
        synchronized(runLock) {
            activeRunId = runIdGenerator.incrementAndGet()
            activeRunJob?.cancel()
            activeRunJob = null
            pendingCoalescedMode = null
        }
        appCtx.defaultPrefs().edit()
            .remove(LightspeedPreferences.KEY_SAF_SYNC_TREE_URI)
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_ENABLED, false)
            .apply()
        _remoteInventory.value = RemoteFolderInventory()
        _remoteScreenTimeSnapshots.value = emptyList()
        _status.value = SyncStatusInfo(
            SyncState.DISABLED,
            lastSyncMs = appCtx.defaultPrefs().getLong(LightspeedPreferences.KEY_SAF_SYNC_LAST_TS, 0L)
        )
        if (oldUri != null) {
            scope.launch {
                try {
                    SafSyncIoHelpers.runSafIo("releasePermission", SAF_QUERY_TIMEOUT_MS) {
                        appCtx.contentResolver.releasePersistableUriPermission(
                            oldUri,
                            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                        )
                    }
                } catch (_: Exception) {
                }
            }
        }
    }

    suspend fun refreshStatus(context: Context): SyncStatusInfo = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val lastTs = prefs.getLong(LightspeedPreferences.KEY_SAF_SYNC_LAST_TS, 0L)
        val uri = getTreeUri(appCtx)
        if (!isSyncEnabled(appCtx) || uri == null) {
            val info = SyncStatusInfo(SyncState.DISABLED, lastSyncMs = lastTs)
            _status.value = info
            return@withContext info
        }
        val info = when (val access = probeTreeAccess(appCtx, uri)) {
            is SafSyncMergeLogic.TreeAccessResult.Accessible -> {
                val lastStatus = prefs.getString(LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS, null).orEmpty()
                if (lastStatus.startsWith("error:")) {
                    val rawReason = lastStatus.removePrefix("error:").trim()
                    val detail = when {
                        rawReason.equals("Timeout", ignoreCase = true) ->
                            "Sync timed out (${SAF_SYNC_TIMEOUT_MS / 1000}s)"
                        rawReason.isNotBlank() -> rawReason
                        else -> "Sync error"
                    }
                    SyncStatusInfo(
                        state = SyncState.ERROR,
                        folderLabel = access.folderLabel,
                        lastSyncMs = lastTs,
                        detail = detail
                    )
                } else {
                    val state = if (lastTs > 0L) SyncState.SYNCED else SyncState.READY
                    SyncStatusInfo(state, folderLabel = access.folderLabel, lastSyncMs = lastTs)
                }
            }
            is SafSyncMergeLogic.TreeAccessResult.PermissionRevoked -> {
                SyncStatusInfo(SyncState.NEEDS_RECONNECT, lastSyncMs = lastTs, detail = access.detail)
            }
            is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable -> {
                SyncStatusInfo(
                    state = if (lastTs > 0L) SyncState.ERROR else SyncState.READY,
                    folderLabel = _status.value.folderLabel,
                    lastSyncMs = lastTs,
                    detail = access.detail ?: "Sync provider busy; tap Sync Now to retry"
                )
            }
        }
        _status.value = info
        info
    }

    /**
     * Probes SAF tree access with warm-up backoff retries so cold-starting cloud providers
     * (`KoofrDocumentProvider` initializing `AKoofrApp.preferences` or transient WebDAV contention)
     * resolve cleanly or classify as [SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable] rather than
     * false [SafSyncMergeLogic.TreeAccessResult.PermissionRevoked].
     */
    suspend fun probeTreeAccess(context: Context, treeUri: Uri): SafSyncMergeLogic.TreeAccessResult =
        withContext(Dispatchers.IO) {
            val appCtx = context.applicationContext
            val hasPerm = try {
                appCtx.contentResolver.persistedUriPermissions.any {
                    it.uri == treeUri && it.isReadPermission && it.isWritePermission
                }
            } catch (e: SecurityException) {
                return@withContext SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = false, thrown = e)
            }
            if (!hasPerm) {
                return@withContext SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = false)
            }

            var lastUnavailable: SafSyncMergeLogic.TreeAccessResult =
                SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable("Sync provider unavailable")

            for (backoffMs in TREE_WARMUP_BACKOFF_MS) {
                if (backoffMs > 0L) delay(backoffMs)
                val attemptResult = try {
                    SafSyncIoHelpers.runSafIo("validateTreeAccess", SAF_QUERY_TIMEOUT_MS) { handle ->
                        val docId = DocumentsContract.getTreeDocumentId(treeUri)
                        val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                        appCtx.contentResolver.query(
                            docUri,
                            arrayOf(
                                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                                DocumentsContract.Document.COLUMN_MIME_TYPE
                            ),
                            null,
                            null,
                            null,
                            handle.signal
                        )?.use { cursor ->
                            if (!cursor.moveToFirst()) {
                                SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = true)
                            } else {
                                val name = cursor.getString(0) ?: "Sync Folder"
                                val mime = cursor.getString(1)
                                SafSyncMergeLogic.classifyTreeProbe(
                                    hasPersistedRwGrant = true,
                                    folderDisplayName = name,
                                    isDirectoryMime = (mime == DocumentsContract.Document.MIME_TYPE_DIR)
                                )
                            }
                        } ?: SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = true)
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SAF tree permission revoked", e)
                    return@withContext SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = true, thrown = e)
                } catch (e: SafSyncIoHelpers.SafTimeoutException) {
                    Log.w(TAG, "SAF tree probe timed out", e)
                    SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = true, timedOut = true)
                } catch (e: Exception) {
                    Log.w(TAG, "SAF tree transiently unavailable (${e.javaClass.simpleName})", e)
                    SafSyncMergeLogic.classifyTreeProbe(hasPersistedRwGrant = true, thrown = e)
                }

                when (attemptResult) {
                    is SafSyncMergeLogic.TreeAccessResult.Accessible -> return@withContext attemptResult
                    is SafSyncMergeLogic.TreeAccessResult.PermissionRevoked -> return@withContext attemptResult
                    is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable -> lastUnavailable = attemptResult
                }
            }
            lastUnavailable
        }

    /** Convenience wrapper returning folder display name when accessible, or null otherwise. */
    suspend fun validateTreeAccess(context: Context, treeUri: Uri): String? =
        (probeTreeAccess(context, treeUri) as? SafSyncMergeLogic.TreeAccessResult.Accessible)?.folderLabel

    fun recordLocalActionDeletions(context: Context, deletedIds: Collection<String>, nowMs: Long = System.currentTimeMillis()) =
        SafSyncIoHelpers.recordLocalActionDeletions(context, deletedIds, nowMs)

    fun recordLocalNoteDeletions(context: Context, fileNames: Collection<String>, nowMs: Long = System.currentTimeMillis()) =
        SafSyncIoHelpers.recordLocalNoteDeletions(context, fileNames, nowMs)

    fun clearLocalNoteDeletion(context: Context, fileName: String) =
        SafSyncIoHelpers.clearLocalNoteDeletion(context, fileName)

    fun recordScratchpadFlush(
        context: Context,
        content: String,
        cleared: Boolean = false,
        nowMs: Long = System.currentTimeMillis()
    ) = SafSyncIoHelpers.recordScratchpadFlush(context, content, cleared, nowMs)

    private fun isSyncActivelyRunning(): Boolean = synchronized(runLock) {
        val job = activeRunJob
        job != null && job.isActive && (System.currentTimeMillis() - activeRunStartMs) < SAF_SYNC_TIMEOUT_MS
    }

    private fun enqueueCoalescedMode(mode: SafSyncMergeLogic.SyncPassMode) {
        synchronized(runLock) {
            pendingCoalescedMode = SafSyncMergeLogic.coalesceSyncPassMode(pendingCoalescedMode, mode)
        }
    }

    private suspend fun drainCoalescedIfNeeded(
        appCtx: Context,
        uri: Uri,
        isBackgroundAutoPull: Boolean
    ) {
        val nextMode = synchronized(runLock) {
            val m = pendingCoalescedMode
            pendingCoalescedMode = null
            m
        } ?: return
        executeSyncPass(appCtx, uri, isBackgroundAutoPull = isBackgroundAutoPull, mode = nextMode)
    }

    fun scheduleDebouncedSync(
        context: Context,
        delayMs: Long = 1500L,
        bypassOnEditGate: Boolean = false
    ) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) return
        if (!isSyncEnabled(appCtx)) return
        val uri = getTreeUri(appCtx) ?: return
        appCtx.defaultPrefs().edit()
            .putBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, true)
            .apply()
        if (!bypassOnEditGate && !getSyncTriggers(appCtx).onEdit) return
        if (isSyncActivelyRunning()) {
            enqueueCoalescedMode(SafSyncMergeLogic.SyncPassMode.FULL)
            return
        }
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(delayMs)
            executeSyncPass(appCtx, uri, isBackgroundAutoPull = false, mode = SafSyncMergeLogic.SyncPassMode.FULL)
            drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = false)
        }
    }

    /**
     * Throttled automatic pull/sync for foreground/unlock/Search Hub/Screen Time open.
     * Coalesces with active syncs and only enforces full [minIntervalMs] cooldown after a successful full sync
     * so partial passes (Screen Time / Actions) and cold-start provider retries never penalize full pulls.
     */
    fun scheduleAutoPull(
        context: Context,
        minIntervalMs: Long = AUTO_PULL_COOLDOWN_MS,
        source: PullSource = PullSource.APP_OPEN
    ) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) return
        if (!isSyncEnabled(appCtx)) return
        val uri = getTreeUri(appCtx) ?: return
        val triggers = getSyncTriggers(appCtx)
        val sourceEnabled = when (source) {
            PullSource.APP_OPEN -> triggers.appOpen
            PullSource.SCREEN_UNLOCK -> triggers.screenUnlock
            PullSource.FOLDER_WATCHER -> triggers.folderWatcher
        }
        val now = System.currentTimeMillis()
        val hasPendingDirty = appCtx.defaultPrefs().getBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, false)
        if (!SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = sourceEnabled,
                hasPendingDirty = hasPendingDirty,
                nowMs = now,
                lastSuccessMs = lastAutoPullSuccessMs,
                lastDispatchMs = lastAutoPullDispatchMs,
                cooldownMs = minIntervalMs,
                inFlightGuardMs = AUTO_PULL_INFLIGHT_GUARD_MS
            )
        ) {
            return
        }
        if (isSyncActivelyRunning()) {
            enqueueCoalescedMode(SafSyncMergeLogic.SyncPassMode.FULL)
            return
        }
        lastAutoPullDispatchMs = now
        val initialDelayMs = if (source == PullSource.SCREEN_UNLOCK) SCREEN_UNLOCK_DEBOUNCE_MS else 250L
        debounceJob?.cancel()
        debounceJob = scope.launch {
            delay(initialDelayMs)
            executeSyncPass(appCtx, uri, isBackgroundAutoPull = true, mode = SafSyncMergeLogic.SyncPassMode.FULL)
            drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = true)
        }
    }

    /**
     * Lightweight Actions-only pull for Category Cruise and Search Hub Actions tab.
     * Uses its own cooldown independent of Screen-Time-only passes so cross-device "Mark Done"
     * dismissals always propagate rapidly without scanning Notes or Config Vault.
     */
    fun requestActionsPull(
        context: Context,
        minIntervalMs: Long = AUTO_PULL_INTERACTIVE_COOLDOWN_MS
    ) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) return
        if (!isSyncEnabled(appCtx)) return
        if (!getSyncScope(appCtx).actions) return
        val uri = getTreeUri(appCtx) ?: return
        val hasPendingDirty = appCtx.defaultPrefs().getBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, false)
        val triggerEnabled = getSyncTriggers(appCtx).appOpen || hasPendingDirty
        val now = System.currentTimeMillis()
        if (!SafSyncMergeLogic.shouldDispatchAutoPull(
                triggerEnabled = triggerEnabled,
                hasPendingDirty = hasPendingDirty,
                nowMs = now,
                lastSuccessMs = lastActionsPullSuccessMs,
                lastDispatchMs = lastActionsPullDispatchMs,
                cooldownMs = minIntervalMs,
                inFlightGuardMs = AUTO_PULL_INFLIGHT_GUARD_MS
            )
        ) {
            return
        }
        if (isSyncActivelyRunning()) {
            enqueueCoalescedMode(SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY)
            return
        }
        lastActionsPullDispatchMs = now
        scope.launch {
            executeSyncPass(appCtx, uri, isBackgroundAutoPull = true, mode = SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY)
            drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = true)
        }
    }

    /**
     * Awaited fast Actions-only push for notification "Mark Done" inside `BroadcastReceiver.goAsync()`.
     * Bypasses the `onEdit` trigger gate and skips Notes/Screen Time/Vault so `actions.json` is
     * flushed before Android drops the broadcast execution window.
     */
    suspend fun pushActionsNow(context: Context, timeoutMs: Long = 7_500L): Boolean = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) return@withContext false
        if (!isSyncEnabled(appCtx)) return@withContext false
        if (!getSyncScope(appCtx).actions) return@withContext false
        val uri = getTreeUri(appCtx) ?: return@withContext false
        debounceJob?.cancel()
        val pushed = withTimeoutOrNull(timeoutMs) {
            val runningJob = synchronized(runLock) { activeRunJob }
            if (runningJob != null && runningJob.isActive) {
                try {
                    runningJob.join()
                } catch (_: Exception) {
                }
            }
            val result = executeSyncPass(
                context = appCtx,
                treeUri = uri,
                isBackgroundAutoPull = false,
                mode = SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY
            )
            result.state == SyncState.SYNCED
        } ?: false
        if (pushed) {
            scope.launch { drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = true) }
        }
        pushed
    }

    /**
     * Light trigger for Category Cruise enter-view: one Screen-Time-only pass (no notes/actions/vault),
     * throttled to [SCREEN_TIME_PULL_COOLDOWN_MS], fire-and-forget on IO. Never poisons full/Actions cooldown
     * and always drains any coalesced sync queued while it was running.
     */
    fun requestScreenTimePull(context: Context) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) return
        if (!isSyncEnabled(appCtx)) return
        if (!getSyncTriggers(appCtx).appOpen) return
        if (!getSyncScope(appCtx).screenTime) return
        val uri = getTreeUri(appCtx) ?: return
        val now = System.currentTimeMillis()
        if (now - lastScreenTimePullMs < SCREEN_TIME_PULL_COOLDOWN_MS) return
        if (isSyncActivelyRunning()) {
            enqueueCoalescedMode(SafSyncMergeLogic.SyncPassMode.SCREEN_TIME_ONLY)
            return
        }
        lastScreenTimePullMs = now
        scope.launch {
            executeSyncPass(appCtx, uri, isBackgroundAutoPull = true, mode = SafSyncMergeLogic.SyncPassMode.SCREEN_TIME_ONLY)
            drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = true)
        }
    }

    suspend fun syncNow(context: Context): SyncStatusInfo = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        if (!LightspeedInfinityManager.isUnlocked(appCtx)) {
            return@withContext refreshStatus(appCtx)
        }
        val uri = getTreeUri(appCtx) ?: return@withContext refreshStatus(appCtx)
        debounceJob?.cancel()
        val res = executeSyncPass(appCtx, uri, isBackgroundAutoPull = false, mode = SafSyncMergeLogic.SyncPassMode.FULL)
        drainCoalescedIfNeeded(appCtx, uri, isBackgroundAutoPull = false)
        res
    }

    private suspend fun executeSyncPass(
        context: Context,
        treeUri: Uri,
        isBackgroundAutoPull: Boolean,
        mode: SafSyncMergeLogic.SyncPassMode = SafSyncMergeLogic.SyncPassMode.FULL
    ): SyncStatusInfo = withContext(Dispatchers.IO) {
        val currentJob = coroutineContext[Job]
        val myRunId: Long
        synchronized(runLock) {
            val now = System.currentTimeMillis()
            val existingJob = activeRunJob
            if (existingJob != null && existingJob.isActive && (now - activeRunStartMs) < SAF_SYNC_TIMEOUT_MS) {
                pendingCoalescedMode = SafSyncMergeLogic.coalesceSyncPassMode(pendingCoalescedMode, mode)
                return@withContext _status.value
            }
            myRunId = runIdGenerator.incrementAndGet()
            activeRunId = myRunId
            activeRunStartMs = now
            activeRunJob = currentJob
        }

        val lastSavedTs = context.defaultPrefs().getLong(LightspeedPreferences.KEY_SAF_SYNC_LAST_TS, 0L)
        val folderName = when (val access = probeTreeAccess(context, treeUri)) {
            is SafSyncMergeLogic.TreeAccessResult.Accessible -> access.folderLabel
            is SafSyncMergeLogic.TreeAccessResult.PermissionRevoked -> {
                val info = SyncStatusInfo(
                    state = SyncState.NEEDS_RECONNECT,
                    lastSyncMs = lastSavedTs,
                    detail = access.detail ?: "Folder permission revoked"
                )
                updateStatusIfCurrent(myRunId, info)
                return@withContext info
            }
            is SafSyncMergeLogic.TreeAccessResult.ProviderUnavailable -> {
                val info = if (isBackgroundAutoPull && lastSavedTs > 0L && _status.value.state == SyncState.SYNCED) {
                    _status.value
                } else {
                    SyncStatusInfo(
                        state = SyncState.ERROR,
                        folderLabel = _status.value.folderLabel,
                        lastSyncMs = lastSavedTs,
                        detail = access.detail ?: "Sync provider busy; tap Sync Now to retry"
                    )
                }
                updateStatusIfCurrent(myRunId, info)
                return@withContext info
            }
        }

        updateStatusIfCurrent(
            myRunId,
            SyncStatusInfo(SyncState.SYNCING, folderLabel = folderName, lastSyncMs = lastSavedTs)
        )

        var anyLocalChange = false

        try {
            val timedResult = withTimeoutOrNull(SAF_SYNC_TIMEOUT_MS) {
                try {
                    val resolver = context.contentResolver
                    val rootDocId = DocumentsContract.getTreeDocumentId(treeUri)
                    val syncScope = getSyncScope(context)
                    val enabledVaultSlices = getEnabledVaultSlices(context)
                    if (!syncScope.notes && !syncScope.actions && !syncScope.screenTime && enabledVaultSlices.isEmpty()) {
                        val inv = SafSyncDomainWorkers.inspectRemoteFolderLocked(resolver, treeUri)
                        if (activeRunId == myRunId) _remoteInventory.value = inv
                        val ready = SyncStatusInfo(SyncState.READY, folderLabel = folderName, lastSyncMs = lastSavedTs)
                        updateStatusIfCurrent(myRunId, ready)
                        return@withTimeoutOrNull ready
                    }
                    val syncRootId = SafSyncIoHelpers.ensureDir(resolver, treeUri, rootDocId, SafSyncDomainWorkers.SYNC_ROOT_DIR)
                        ?: throw IllegalStateException("Cannot create ${SafSyncDomainWorkers.SYNC_ROOT_DIR}")
                    val deviceId = getOrCreateDeviceId(context)
                    val domainErrors = mutableListOf<String>()

                    val isFull = (mode == SafSyncMergeLogic.SyncPassMode.FULL)
                    val runActions = (mode == SafSyncMergeLogic.SyncPassMode.FULL || mode == SafSyncMergeLogic.SyncPassMode.ACTIONS_ONLY)
                    val runScreenTime = (mode == SafSyncMergeLogic.SyncPassMode.FULL || mode == SafSyncMergeLogic.SyncPassMode.SCREEN_TIME_ONLY)

                    suspend fun runDomain(label: String, recordError: Boolean = true, block: suspend () -> Boolean) {
                        try {
                            if (block()) anyLocalChange = true
                        } catch (e: SecurityException) {
                            throw e
                        } catch (e: kotlinx.coroutines.CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            if (recordError) {
                                Log.e(TAG, "$label sync failed", e)
                                domainErrors.add("$label: ${e.message?.take(60) ?: e.javaClass.simpleName}")
                            } else {
                                Log.w(TAG, "$label sync skipped (${e.message})")
                            }
                        }
                    }

                    if (syncScope.notes && isFull) {
                        runDomain("Notes") { SafSyncDomainWorkers.syncNotes(context, resolver, treeUri, syncRootId, deviceId) }
                    }
                    if (syncScope.actions && runActions) {
                        runDomain("Actions") { SafSyncDomainWorkers.syncActions(context, resolver, treeUri, syncRootId) }
                    }
                    if (syncScope.screenTime && runScreenTime) {
                        runDomain("Screen Time") {
                            val cfgChanged = SafSyncDomainWorkers.syncScreenTimeConfig(context, resolver, treeUri, syncRootId)
                            val usageChanged = SafSyncDomainWorkers.syncDailyScreenTimeUsage(
                                context = context,
                                resolver = resolver,
                                treeUri = treeUri,
                                syncRootId = syncRootId,
                                deviceId = deviceId,
                                currentSnapshots = _remoteScreenTimeSnapshots.value,
                                onUpdateSnapshots = { updated ->
                                    if (activeRunId == myRunId) _remoteScreenTimeSnapshots.value = updated
                                }
                            )
                            cfgChanged || usageChanged
                        }
                    }
                    if (enabledVaultSlices.isNotEmpty() && isFull) {
                        runDomain("Vault") {
                            SafSyncDomainWorkers.syncConfigVault(
                                context = context,
                                resolver = resolver,
                                treeUri = treeUri,
                                syncRootId = syncRootId,
                                deviceId = deviceId,
                                enabledSliceIds = enabledVaultSlices
                            )
                        }
                    }
                    if (isFull) {
                        runDomain("Sync trigger prefs", recordError = false) {
                            SafSyncDomainWorkers.syncTriggerConfig(context, resolver, treeUri, syncRootId)
                        }
                    }

                    if (syncScope.screenTime && runScreenTime && activeRunId == myRunId) {
                        // Repaint any visible Screen Time HUD so freshly pulled remote snapshots show immediately.
                        com.sbf.lightspeed.LightspeedCruiseHudPods.onSnapshotUpdated?.invoke()
                    }

                    if (isFull) {
                        val inv = try {
                            SafSyncDomainWorkers.inspectRemoteFolderLocked(resolver, treeUri)
                        } catch (_: Exception) {
                            _remoteInventory.value
                        }
                        if (activeRunId == myRunId) _remoteInventory.value = inv
                    }

                    if (domainErrors.isNotEmpty()) {
                        val summary = domainErrors.joinToString("; ").take(140)
                        context.defaultPrefs().edit()
                            .putString(LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS, "error:$summary")
                            .apply()
                        val err = SyncStatusInfo(SyncState.ERROR, folderLabel = folderName, lastSyncMs = lastSavedTs, detail = summary)
                        updateStatusIfCurrent(myRunId, err)
                        err
                    } else {
                        val now = System.currentTimeMillis()
                        if (SafSyncMergeLogic.shouldUpdateFullPullTimestamp(mode)) {
                            lastAutoPullSuccessMs = now
                        }
                        if (syncScope.actions && runActions) {
                            lastActionsPullSuccessMs = now
                        }
                        context.defaultPrefs().edit()
                            .putLong(LightspeedPreferences.KEY_SAF_SYNC_LAST_TS, now)
                            .putString(LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS, "ok")
                            .apply {
                                if (isFull) {
                                    putBoolean(LightspeedPreferences.KEY_SAF_SYNC_PENDING_DIRTY, false)
                                }
                            }
                            .apply()

                        val done = SyncStatusInfo(SyncState.SYNCED, folderLabel = folderName, lastSyncMs = now)
                        updateStatusIfCurrent(myRunId, done)
                        done
                    }
                } catch (e: SecurityException) {
                    Log.w(TAG, "SAF permission lost during sync", e)
                    val info = SyncStatusInfo(SyncState.NEEDS_RECONNECT, folderLabel = folderName, lastSyncMs = lastSavedTs, detail = e.message)
                    updateStatusIfCurrent(myRunId, info)
                    info
                } catch (e: Exception) {
                    Log.e(TAG, "SAF sync failed", e)
                    val msg = e.message?.take(120) ?: e.javaClass.simpleName
                    context.defaultPrefs().edit()
                        .putString(LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS, "error:$msg")
                        .apply()
                    val err = SyncStatusInfo(SyncState.ERROR, folderLabel = folderName, lastSyncMs = lastSavedTs, detail = msg)
                    updateStatusIfCurrent(myRunId, err)
                    err
                }
            }

            if (timedResult != null) {
                timedResult
            } else {
                val msg = "Sync timed out (${SAF_SYNC_TIMEOUT_MS / 1000}s)"
                Log.w(TAG, msg)
                context.defaultPrefs().edit()
                    .putString(LightspeedPreferences.KEY_SAF_SYNC_LAST_STATUS, "error:Timeout")
                    .apply()
                val err = SyncStatusInfo(SyncState.ERROR, folderLabel = folderName, lastSyncMs = lastSavedTs, detail = msg)
                updateStatusIfCurrent(myRunId, err)
                err
            }
        } finally {
            if (anyLocalChange) {
                _syncDataEpoch.value = _syncDataEpoch.value + 1L
            }
            if (activeRunId == myRunId && _status.value.state == SyncState.SYNCING) {
                _status.value = SyncStatusInfo(
                    state = SyncState.ERROR,
                    folderLabel = folderName,
                    lastSyncMs = lastSavedTs,
                    detail = "Sync interrupted; tap Sync Now to retry"
                )
            }
            synchronized(runLock) {
                if (activeRunId == myRunId) {
                    activeRunJob = null
                }
            }
        }
    }

    private fun updateStatusIfCurrent(runId: Long, info: SyncStatusInfo) {
        if (activeRunId == runId) {
            _status.value = info
        }
    }

    fun getRemoteScreenTimeSnapshots(context: Context): List<SafSyncMergeLogic.DailyScreenTimeSnapshot> {
        val todayDateKey = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date(System.currentTimeMillis()))
        val ownDeviceId = getOrCreateDeviceId(context)
        val raw = _remoteScreenTimeSnapshots.value.ifEmpty {
            SafSyncIoHelpers.readCachedRemoteScreenTimeSnapshots(context)
        }
        val fresh = SafSyncMergeLogic.deduplicateAndFilterRemoteSnapshots(
            snapshots = raw,
            ownDeviceId = ownDeviceId,
            requiredDateKey = todayDateKey
        )
        if (fresh != _remoteScreenTimeSnapshots.value) {
            _remoteScreenTimeSnapshots.value = fresh
        }
        return fresh
    }

    suspend fun inspectRemoteFolder(
        context: Context,
        treeUri: Uri? = getTreeUri(context)
    ): RemoteFolderInventory = withContext(Dispatchers.IO) {
        if (treeUri == null || probeTreeAccess(context, treeUri) !is SafSyncMergeLogic.TreeAccessResult.Accessible) {
            if (treeUri == null || treeUri == getTreeUri(context)) {
                _remoteInventory.value = RemoteFolderInventory()
            }
            return@withContext RemoteFolderInventory()
        }
        val inventory = try {
            SafSyncDomainWorkers.inspectRemoteFolderLocked(context.contentResolver, treeUri)
        } catch (e: Exception) {
            Log.w(TAG, "Failed inspecting remote SAF folder", e)
            RemoteFolderInventory()
        }
        if (treeUri == getTreeUri(context)) {
            _remoteInventory.value = inventory
        }
        inventory
    }

    /**
     * Deletes ONLY the remote synced copy inside [SafSyncDomainWorkers.SYNC_ROOT_DIR] without touching local on-device data.
     * Clears only sync bookkeeping so a future sync never propagates remote deletion back to the device.
     */
    suspend fun clearRemoteData(
        context: Context,
        categories: Set<SafSyncMergeLogic.SyncCategory>,
        clearAll: Boolean
    ): Boolean = withContext(Dispatchers.IO) {
        val treeUri = getTreeUri(context) ?: return@withContext false
        if (probeTreeAccess(context, treeUri) !is SafSyncMergeLogic.TreeAccessResult.Accessible) return@withContext false
        val plan = SafSyncMergeLogic.planRemoteClear(categories, clearAll)
        try {
            _remoteInventory.value = SafSyncDomainWorkers.executeRemoteClear(context, context.contentResolver, treeUri, plan)
            refreshStatus(context)
            true
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing remote SAF sync data", e)
            false
        }
    }
}
