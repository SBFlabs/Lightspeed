package com.sbf.lightspeed.system.sync

import android.content.ContentResolver
import android.content.Context
import android.database.ContentObserver
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.util.Log
import com.sbf.lightspeed.search.ActionItem
import com.sbf.lightspeed.search.ActionItemStore
import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.charset.StandardCharsets
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * DocumentFile-free SAF I/O with non-blocking cancellable watchdog execution (`CancellationSignal` +
 * `ParcelFileDescriptor` close), `DocumentsContract.EXTRA_LOADING` cloud-provider cursor waiting,
 * and local sync bookkeeping files (strictly excluded from Config Vault backups).
 */
internal object SafSyncIoHelpers {

    private const val TAG = "SafSyncEngine"
    const val LOCAL_MANIFEST_FILE = "saf_notes_manifest.json"
    const val LOCAL_NOTES_TOMBSTONES_FILE = "saf_notes_tombstones.json"
    const val LOCAL_SCRATCHPAD_META_FILE = "saf_scratchpad_meta.json"
    const val LOCAL_TOMBSTONES_FILE = "saf_actions_tombstones.json"
    const val LOCAL_VAULT_REMOTE_TS_FILE = "saf_vault_last_remote_ts.txt"
    const val LOCAL_VAULT_SLICE_STATE_FILE = "saf_vault_slice_state.json"
    const val LOCAL_REMOTE_SCREENTIME_FILE = "saf_remote_screentime.json"

    val LOCAL_ONLY_SYNC_METADATA_FILES: Set<String> = setOf(
        LOCAL_MANIFEST_FILE,
        LOCAL_NOTES_TOMBSTONES_FILE,
        LOCAL_SCRATCHPAD_META_FILE,
        LOCAL_TOMBSTONES_FILE,
        LOCAL_VAULT_REMOTE_TS_FILE,
        LOCAL_VAULT_SLICE_STATE_FILE,
        LOCAL_REMOTE_SCREENTIME_FILE
    )

    fun isLocalOnlySyncMetadataFile(fileName: String): Boolean =
        fileName in LOCAL_ONLY_SYNC_METADATA_FILES

    const val SAF_OP_TIMEOUT_MS = 12_000L
    private const val EXTRA_LOADING_MAX_WAIT_MS = 6_000L
    private const val EXTRA_LOADING_POLL_STEP_MS = 1_500L
    private const val MAX_CONCURRENT_BLOCKED_SAF_WORKERS = 4

    private val workerCounter = AtomicInteger(0)
    private val inFlightSafWorkers = AtomicInteger(0)
    private val safIoExecutor = Executors.newCachedThreadPool { r ->
        Thread(r, "ls-saf-io-${workerCounter.incrementAndGet()}").apply { isDaemon = true }
    }

    class SafTimeoutException(message: String) : IOException(message)

    class IoAbortHandle {
        val signal = CancellationSignal()
        @Volatile var activePfd: ParcelFileDescriptor? = null
        @Volatile var aborted: Boolean = false

        fun abort() {
            aborted = true
            try {
                signal.cancel()
            } catch (_: Throwable) {
            }
            try {
                activePfd?.close()
            } catch (_: Throwable) {
            }
        }
    }

    /**
     * Executes blocking SAF Binder/FUSE I/O off the caller's coroutine continuation so [withTimeoutOrNull]
     * can always detach at the exact deadline even if an AppFuse / WebDAV kernel `read()` wedges indefinitely.
     */
    suspend fun <T> runSafIo(
        opName: String,
        timeoutMs: Long = SAF_OP_TIMEOUT_MS,
        block: (IoAbortHandle) -> T
    ): T {
        if (inFlightSafWorkers.get() >= MAX_CONCURRENT_BLOCKED_SAF_WORKERS) {
            throw SafTimeoutException("SAF provider still wedged from prior request ($opName)")
        }
        val handle = IoAbortHandle()
        val deferred = CompletableDeferred<T>()
        inFlightSafWorkers.incrementAndGet()
        try {
            safIoExecutor.execute {
                try {
                    val res = block(handle)
                    deferred.complete(res)
                } catch (t: Throwable) {
                    deferred.completeExceptionally(t)
                } finally {
                    inFlightSafWorkers.decrementAndGet()
                }
            }
        } catch (t: Throwable) {
            inFlightSafWorkers.decrementAndGet()
            throw IOException("Failed scheduling SAF operation $opName", t)
        }

        return try {
            val awaited = withTimeoutOrNull(timeoutMs) {
                deferred.await()
            }
            if (awaited == null && !deferred.isCompleted) {
                handle.abort()
                throw SafTimeoutException("SAF $opName timed out (${timeoutMs / 1000}s)")
            }
            @Suppress("UNCHECKED_CAST")
            awaited as T
        } catch (t: Throwable) {
            handle.abort()
            throw t
        }
    }

    data class DocEntry(
        val docId: String,
        val name: String,
        val isDir: Boolean,
        val lastModified: Long
    )

    suspend fun listChildren(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        timeoutMs: Long = SAF_OP_TIMEOUT_MS
    ): List<DocEntry> = runSafIo("listChildren", timeoutMs) { handle ->
        listChildrenBlocking(resolver, treeUri, parentDocId, handle)
    }

    private fun listChildrenBlocking(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        handle: IoAbortHandle
    ): List<DocEntry> {
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED
        )
        val deadlineMs = System.currentTimeMillis() + EXTRA_LOADING_MAX_WAIT_MS
        while (true) {
            handle.signal.throwIfCanceled()
            val result = mutableListOf<DocEntry>()
            var isLoading = false
            val latch = CountDownLatch(1)
            val observer = object : ContentObserver(null) {
                override fun onChange(selfChange: Boolean) {
                    latch.countDown()
                }
            }
            val cursor = resolver.query(childrenUri, projection, null, null, null, handle.signal)
                ?: throw IOException("SAF provider returned null cursor for $parentDocId")
            cursor.use { c ->
                isLoading = c.extras?.getBoolean(DocumentsContract.EXTRA_LOADING, false) == true
                if (isLoading) {
                    try {
                        c.registerContentObserver(observer)
                    } catch (_: Throwable) {
                    }
                }
                while (c.moveToNext()) {
                    val id = c.getString(0) ?: continue
                    val name = c.getString(1) ?: continue
                    val mime = c.getString(2) ?: ""
                    val mod = c.getLong(3)
                    result.add(DocEntry(id, name, mime == DocumentsContract.Document.MIME_TYPE_DIR, mod))
                }
                if (isLoading && System.currentTimeMillis() < deadlineMs) {
                    val remain = (deadlineMs - System.currentTimeMillis()).coerceIn(150L, EXTRA_LOADING_POLL_STEP_MS)
                    try {
                        latch.await(remain, TimeUnit.MILLISECONDS)
                    } catch (_: InterruptedException) {
                        Thread.currentThread().interrupt()
                    }
                }
            }
            if (!isLoading) {
                return result
            }
            if (System.currentTimeMillis() >= deadlineMs) {
                throw IOException("SAF folder metadata still loading for $parentDocId")
            }
        }
    }

    suspend fun ensureDir(resolver: ContentResolver, treeUri: Uri, parentDocId: String, name: String): String? =
        runSafIo("ensureDir:$name") { handle ->
            val existing = listChildrenBlocking(resolver, treeUri, parentDocId, handle)
                .firstOrNull { it.isDir && it.name == name }
            if (existing != null) return@runSafIo existing.docId
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            val createdUri = try {
                DocumentsContract.createDocument(resolver, parentUri, DocumentsContract.Document.MIME_TYPE_DIR, name)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "createDocument dir '$name' failed (${e.javaClass.simpleName}); re-checking children", e)
                null
            }
            if (createdUri != null) {
                return@runSafIo DocumentsContract.getDocumentId(createdUri)
            }
            listChildrenBlocking(resolver, treeUri, parentDocId, handle)
                .firstOrNull { it.isDir && it.name == name }?.docId
        }

    suspend fun readDocText(resolver: ContentResolver, treeUri: Uri, docId: String): String? =
        runSafIo("readDocText") { handle ->
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            val pfd = resolver.openFileDescriptor(docUri, "r", handle.signal) ?: return@runSafIo null
            handle.activePfd = pfd
            try {
                pfd.use { fd ->
                    FileInputStream(fd.fileDescriptor).bufferedReader(StandardCharsets.UTF_8).readText()
                }
            } finally {
                handle.activePfd = null
            }
        }

    suspend fun writeDocText(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        fileName: String,
        mimeType: String,
        content: String
    ) = runSafIo("writeDocText:$fileName") { handle ->
        val existing = listChildrenBlocking(resolver, treeUri, parentDocId, handle)
            .firstOrNull { !it.isDir && it.name == fileName }
        val targetUri = if (existing != null) {
            DocumentsContract.buildDocumentUriUsingTree(treeUri, existing.docId)
        } else {
            val parentUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, parentDocId)
            var created = try {
                DocumentsContract.createDocument(resolver, parentUri, mimeType, fileName)
            } catch (e: SecurityException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "createDocument '$fileName' ($mimeType) failed; checking concurrent/fallback", e)
                null
            }
            if (created == null) {
                created = listChildrenBlocking(resolver, treeUri, parentDocId, handle)
                    .firstOrNull { !it.isDir && it.name == fileName }
                    ?.let { DocumentsContract.buildDocumentUriUsingTree(treeUri, it.docId) }
            }
            if (created == null && mimeType == "text/markdown") {
                created = try {
                    DocumentsContract.createDocument(resolver, parentUri, "text/plain", fileName)
                } catch (e: SecurityException) {
                    throw e
                } catch (_: Exception) {
                    null
                }
            }
            val finalCreated = created ?: throw IOException("Failed to create $fileName")
            ensureExactDisplayNameBlocking(resolver, finalCreated, fileName, handle)
        }

        val bytes = content.toByteArray(StandardCharsets.UTF_8)
        val pfd = try {
            resolver.openFileDescriptor(targetUri, "wt", handle.signal)
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            null
        } ?: try {
            resolver.openFileDescriptor(targetUri, "w", handle.signal)
        } catch (e: SecurityException) {
            throw e
        } catch (_: Exception) {
            null
        }

        if (pfd != null) {
            handle.activePfd = pfd
            try {
                pfd.use { fd ->
                    FileOutputStream(fd.fileDescriptor).use { fos ->
                        fos.write(bytes)
                        fos.flush()
                        try {
                            fd.fileDescriptor.sync()
                        } catch (_: Exception) {
                        }
                    }
                }
            } finally {
                handle.activePfd = null
            }
        } else {
            val stream = try {
                resolver.openOutputStream(targetUri, "wt")
            } catch (_: Exception) {
                null
            } ?: resolver.openOutputStream(targetUri, "w")
                ?: throw IOException("Failed to open output stream for $fileName")
            stream.use { out ->
                out.write(bytes)
                out.flush()
            }
        }
    }

    private fun ensureExactDisplayNameBlocking(
        resolver: ContentResolver,
        docUri: Uri,
        expectedName: String,
        handle: IoAbortHandle
    ): Uri {
        return try {
            val actualName = resolver.query(
                docUri,
                arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME),
                null,
                null,
                null,
                handle.signal
            )?.use { c ->
                if (c.moveToFirst()) c.getString(0) else null
            }
            if (!actualName.isNullOrBlank() && actualName != expectedName) {
                DocumentsContract.renameDocument(resolver, docUri, expectedName) ?: docUri
            } else {
                docUri
            }
        } catch (_: Exception) {
            docUri
        }
    }

    suspend fun deleteDoc(resolver: ContentResolver, treeUri: Uri, docId: String) =
        runSafIo("deleteDoc") {
            val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
            DocumentsContract.deleteDocument(resolver, docUri)
        }

    fun clearLocalSyncBookkeeping(
        context: Context,
        resetManifest: Boolean,
        resetTombstones: Boolean,
        resetVaultTs: Boolean
    ) {
        if (resetManifest) {
            File(context.filesDir, LOCAL_MANIFEST_FILE).delete()
            File(context.filesDir, LOCAL_NOTES_TOMBSTONES_FILE).delete()
            File(context.filesDir, LOCAL_SCRATCHPAD_META_FILE).delete()
        }
        if (resetTombstones) File(context.filesDir, LOCAL_TOMBSTONES_FILE).delete()
        if (resetVaultTs) {
            File(context.filesDir, LOCAL_VAULT_REMOTE_TS_FILE).delete()
            File(context.filesDir, LOCAL_VAULT_SLICE_STATE_FILE).delete()
        }
    }

    fun readLocalNotesMap(dir: File): Map<String, SafSyncMergeLogic.NoteSnapshot> {
        val files = dir.listFiles { f -> f.isFile && f.name.endsWith(".md") && f.name != "_scratchpad_draft.md" }
            ?: return emptyMap()
        val map = LinkedHashMap<String, SafSyncMergeLogic.NoteSnapshot>(files.size)
        for (f in files) {
            val text = f.readText(StandardCharsets.UTF_8)
            map[f.name] = SafSyncMergeLogic.NoteSnapshot(f.name, text, lastModifiedMs = f.lastModified())
        }
        return map
    }

    fun readLocalManifest(context: Context): Map<String, String> {
        val f = File(context.filesDir, LOCAL_MANIFEST_FILE)
        if (!f.exists()) return emptyMap()
        return try {
            val obj = JSONObject(f.readText(StandardCharsets.UTF_8))
            val map = LinkedHashMap<String, String>()
            for (k in obj.keys()) map[k] = obj.optString(k, "")
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun writeLocalManifest(context: Context, manifest: Map<String, String>) {
        val obj = JSONObject()
        for ((k, v) in manifest) obj.put(k, v)
        File(context.filesDir, LOCAL_MANIFEST_FILE).writeText(obj.toString(), StandardCharsets.UTF_8)
    }

    fun readLocalNotesTombstones(context: Context): Map<String, Long> {
        val f = File(context.filesDir, LOCAL_NOTES_TOMBSTONES_FILE)
        if (!f.exists()) return emptyMap()
        return parseTombstonesJson(f.readText(StandardCharsets.UTF_8))
    }

    fun writeLocalNotesTombstones(context: Context, tombstones: Map<String, Long>) {
        File(context.filesDir, LOCAL_NOTES_TOMBSTONES_FILE)
            .writeText(serializeTombstonesJson(tombstones), StandardCharsets.UTF_8)
    }

    fun readLocalScratchpadMeta(context: Context): Pair<Long, Long> {
        val f = File(context.filesDir, LOCAL_SCRATCHPAD_META_FILE)
        if (!f.exists()) return 0L to 0L
        return try {
            val obj = JSONObject(f.readText(StandardCharsets.UTF_8))
            obj.optLong("updatedAtMs", 0L) to obj.optLong("clearedAtMs", 0L)
        } catch (_: Exception) {
            0L to 0L
        }
    }

    fun writeLocalScratchpadMeta(context: Context, updatedAtMs: Long, clearedAtMs: Long) {
        val obj = JSONObject().apply {
            put("updatedAtMs", updatedAtMs)
            put("clearedAtMs", clearedAtMs)
        }
        File(context.filesDir, LOCAL_SCRATCHPAD_META_FILE).writeText(obj.toString(), StandardCharsets.UTF_8)
    }

    fun parseScratchpadSyncJson(raw: String?): SafSyncMergeLogic.ScratchpadSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            SafSyncMergeLogic.ScratchpadSnapshot(
                content = obj.optString("content", ""),
                updatedAtMs = obj.optLong("updatedAtMs", 0L),
                clearedAtMs = obj.optLong("clearedAtMs", 0L)
            )
        } catch (_: Exception) {
            null
        }
    }

    fun serializeScratchpadSyncJson(snapshot: SafSyncMergeLogic.ScratchpadSnapshot): String =
        JSONObject().apply {
            put("content", snapshot.effectiveContent)
            put("updatedAtMs", snapshot.updatedAtMs)
            put("clearedAtMs", snapshot.clearedAtMs)
        }.toString()

    fun readLocalActionTombstones(context: Context): Map<String, Long> {
        val f = File(context.filesDir, LOCAL_TOMBSTONES_FILE)
        if (!f.exists()) return emptyMap()
        return parseTombstonesJson(f.readText(StandardCharsets.UTF_8))
    }

    fun writeLocalActionTombstones(context: Context, tombstones: Map<String, Long>) {
        File(context.filesDir, LOCAL_TOMBSTONES_FILE).writeText(serializeTombstonesJson(tombstones), StandardCharsets.UTF_8)
    }

    fun readLastRemoteVaultTs(context: Context): Long {
        val f = File(context.filesDir, LOCAL_VAULT_REMOTE_TS_FILE)
        if (!f.exists()) return 0L
        return f.readText(StandardCharsets.UTF_8).trim().toLongOrNull() ?: 0L
    }

    fun writeLastRemoteVaultTs(context: Context, ts: Long) {
        File(context.filesDir, LOCAL_VAULT_REMOTE_TS_FILE).writeText(ts.toString(), StandardCharsets.UTF_8)
    }

    fun readVaultSliceState(context: Context): Map<String, SafSyncGranularVaultLogic.SliceBookkeeping> {
        val f = File(context.filesDir, LOCAL_VAULT_SLICE_STATE_FILE)
        if (!f.exists()) return emptyMap()
        return try {
            val root = JSONObject(f.readText(StandardCharsets.UTF_8))
            val out = LinkedHashMap<String, SafSyncGranularVaultLogic.SliceBookkeeping>()
            for (sliceId in root.keys()) {
                val obj = root.optJSONObject(sliceId) ?: continue
                out[sliceId] = SafSyncGranularVaultLogic.SliceBookkeeping(
                    lastAppliedRemoteTs = obj.optLong("lastAppliedRemoteTs", 0L),
                    lastSyncedHash = obj.optString("lastSyncedHash", "")
                )
            }
            out
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun writeVaultSliceState(context: Context, state: Map<String, SafSyncGranularVaultLogic.SliceBookkeeping>) {
        val root = JSONObject()
        for ((sliceId, bk) in state) {
            root.put(sliceId, JSONObject().apply {
                put("lastAppliedRemoteTs", bk.lastAppliedRemoteTs)
                put("lastSyncedHash", bk.lastSyncedHash)
            })
        }
        File(context.filesDir, LOCAL_VAULT_SLICE_STATE_FILE).writeText(root.toString(), StandardCharsets.UTF_8)
    }

    fun parseStringArray(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(raw)
            List(arr.length()) { arr.optString(it) }.filter { it.isNotBlank() }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun parseTombstonesJson(raw: String?): Map<String, Long> {
        if (raw.isNullOrBlank()) return emptyMap()
        return try {
            val obj = JSONObject(raw)
            val map = LinkedHashMap<String, Long>()
            for (k in obj.keys()) map[k] = obj.optLong(k, 0L)
            map
        } catch (_: Exception) {
            emptyMap()
        }
    }

    fun serializeTombstonesJson(map: Map<String, Long>): String {
        val obj = JSONObject()
        for ((k, v) in map) obj.put(k, v)
        return obj.toString()
    }

    fun parseActionsJson(raw: String?): List<ActionItem> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            ActionItemStore.parseJsonArray(JSONArray(raw))
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun serializeActionsJson(items: List<ActionItem>): String =
        ActionItemStore.toJsonArray(items).toString()

    fun parseDailyScreenTimeSnapshot(raw: String): SafSyncMergeLogic.DailyScreenTimeSnapshot? {
        return try {
            val obj = JSONObject(raw)
            val deviceId = obj.optString("deviceId", "").ifBlank { return null }
            val dateKey = obj.optString("dateKey", "").ifBlank { return null }
            val deviceName = obj.optString("deviceName", deviceId).ifBlank { deviceId }
            val totalMs = obj.optLong("totalForegroundMs", 0L)
            val updatedAtMs = obj.optLong("updatedAtMs", 0L)
            val topObj = obj.optJSONObject("topApps")
            val topApps = LinkedHashMap<String, Long>()
            if (topObj != null) {
                for (k in topObj.keys()) {
                    val v = topObj.optLong(k, 0L)
                    if (v > 0L) topApps[k] = v
                }
            }
            val spansObj = obj.optJSONObject("spans")
            val spans = LinkedHashMap<String, SafSyncMergeLogic.ScreenTimeSpanBucket>()
            if (spansObj != null) {
                for (spanKey in spansObj.keys()) {
                    val bObj = spansObj.optJSONObject(spanKey) ?: continue
                    val bTotal = bObj.optLong("totalForegroundMs", 0L)
                    val bTopObj = bObj.optJSONObject("topApps")
                    val bTop = LinkedHashMap<String, Long>()
                    if (bTopObj != null) {
                        for (k in bTopObj.keys()) {
                            val v = bTopObj.optLong(k, 0L)
                            if (v > 0L) bTop[k] = v
                        }
                    }
                    spans[spanKey] = SafSyncMergeLogic.ScreenTimeSpanBucket(bTotal, bTop)
                }
            }
            fun parseIntMap(key: String): Map<String, Int> {
                val mapObj = obj.optJSONObject(key) ?: return emptyMap()
                val res = LinkedHashMap<String, Int>()
                for (k in mapObj.keys()) {
                    val v = mapObj.optInt(k, 0)
                    if (v > 0) res[k] = v
                }
                return res
            }
            val localIgnoredSet = linkedSetOf<String>()
            obj.optJSONArray("localIgnoredPackages")?.let { arr ->
                for (i in 0 until arr.length()) {
                    val pkg = arr.optString(i, "").trim()
                    if (pkg.isNotEmpty()) localIgnoredSet.add(pkg)
                }
            }
            SafSyncMergeLogic.DailyScreenTimeSnapshot(
                deviceId = deviceId,
                dateKey = dateKey,
                totalForegroundMs = totalMs,
                topApps = topApps,
                updatedAtMs = updatedAtMs,
                deviceName = deviceName,
                spans = spans,
                opens1d = parseIntMap("opens1d"),
                opens24h = parseIntMap("opens24h"),
                localIgnoredPackages = localIgnoredSet
            )
        } catch (_: Exception) {
            null
        }
    }

    fun writeCachedRemoteScreenTimeSnapshots(
        context: Context,
        snapshots: List<SafSyncMergeLogic.DailyScreenTimeSnapshot>
    ) {
        try {
            val arr = JSONArray()
            for (s in snapshots) {
                val topObj = JSONObject()
                for ((k, v) in s.topApps) topObj.put(k, v)
                val spansJson = JSONObject()
                for ((spanKey, bucket) in s.spans) {
                    val bTop = JSONObject()
                    for ((k, v) in bucket.topApps) bTop.put(k, v)
                    spansJson.put(spanKey, JSONObject().apply {
                        put("totalForegroundMs", bucket.totalForegroundMs)
                        put("topApps", bTop)
                    })
                }
                val opens1dObj = JSONObject()
                for ((k, v) in s.opens1d) opens1dObj.put(k, v)
                val opens24hObj = JSONObject()
                for ((k, v) in s.opens24h) opens24hObj.put(k, v)
                arr.put(JSONObject().apply {
                    put("deviceId", s.deviceId)
                    put("deviceName", s.deviceName)
                    put("dateKey", s.dateKey)
                    put("totalForegroundMs", s.totalForegroundMs)
                    put("topApps", topObj)
                    if (s.spans.isNotEmpty()) put("spans", spansJson)
                    if (s.opens1d.isNotEmpty()) put("opens1d", opens1dObj)
                    if (s.opens24h.isNotEmpty()) put("opens24h", opens24hObj)
                    if (s.localIgnoredPackages.isNotEmpty()) {
                        put("localIgnoredPackages", JSONArray(s.localIgnoredPackages.toList()))
                    }
                    put("updatedAtMs", s.updatedAtMs)
                })
            }
            File(context.filesDir, LOCAL_REMOTE_SCREENTIME_FILE).writeText(arr.toString(), StandardCharsets.UTF_8)
        } catch (_: Exception) {}
    }

    fun readCachedRemoteScreenTimeSnapshots(context: Context): List<SafSyncMergeLogic.DailyScreenTimeSnapshot> {
        val f = File(context.filesDir, LOCAL_REMOTE_SCREENTIME_FILE)
        if (!f.exists()) return emptyList()
        return try {
            val arr = JSONArray(f.readText(StandardCharsets.UTF_8))
            val list = ArrayList<SafSyncMergeLogic.DailyScreenTimeSnapshot>(arr.length())
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                parseDailyScreenTimeSnapshot(obj.toString())?.let { list.add(it) }
            }
            list
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun slicePrefKey(sliceId: String): String {
        val gearSetId = SafSyncGranularVaultLogic.parseGearSetIdFromSliceId(sliceId)
        return if (gearSetId != null) {
            com.sbf.lightspeed.system.LightspeedPreferences.KEY_SAF_SYNC_GEAR_SET_PREFIX + gearSetId
        } else {
            com.sbf.lightspeed.system.LightspeedPreferences.KEY_SAF_SYNC_SLICE_PREFIX + sliceId
        }
    }

    fun discoverGearSetIds(context: Context, remoteGearSetIds: Set<String>): List<String> {
        val prefs = context.defaultPrefs()
        val ids = linkedSetOf<String>()
        for (isLeft in listOf(false, true)) {
            ids.addAll(com.sbf.lightspeed.system.CockpitGearRepository.getGearSetsOrder(context, isLeft))
        }
        for (key in prefs.all.keys) {
            if (key.startsWith("gear_set_")) {
                val id = key.removePrefix("gear_set_").substringBefore("_")
                if (id.isNotBlank() && id.all { it.isLetterOrDigit() || it == '-' }) ids.add(id)
            }
        }
        ids.addAll(remoteGearSetIds)
        if (ids.isEmpty()) { ids.add("0"); ids.add("1") }
        return ids.sortedWith(compareBy<String>({ it.toIntOrNull() ?: Int.MAX_VALUE }, { it }))
    }

    fun recordLocalActionDeletions(context: Context, deletedIds: Collection<String>, nowMs: Long) {
        if (deletedIds.isEmpty()) return
        try {
            val map = readLocalActionTombstones(context).toMutableMap()
            for (id in deletedIds) map[id] = maxOf(map[id] ?: 0L, nowMs)
            writeLocalActionTombstones(context, map)
        } catch (e: Exception) {
            Log.w(TAG, "Failed recording action tombstones", e)
        }
    }

    fun recordLocalNoteDeletions(context: Context, fileNames: Collection<String>, nowMs: Long) {
        if (fileNames.isEmpty()) return
        try {
            val map = readLocalNotesTombstones(context).toMutableMap()
            for (name in fileNames) map[name] = maxOf(map[name] ?: 0L, nowMs)
            writeLocalNotesTombstones(context, map)
        } catch (e: Exception) {
            Log.w(TAG, "Failed recording note tombstones", e)
        }
    }

    fun clearLocalNoteDeletion(context: Context, fileName: String) {
        try {
            val map = readLocalNotesTombstones(context).toMutableMap()
            if (map.remove(fileName) != null) writeLocalNotesTombstones(context, map)
        } catch (e: Exception) {
            Log.w(TAG, "Failed clearing note tombstone", e)
        }
    }

    fun recordScratchpadFlush(context: Context, content: String, cleared: Boolean, nowMs: Long) {
        try {
            val (prevUpdated, prevCleared) = readLocalScratchpadMeta(context)
            if (cleared || content.trim().isEmpty()) {
                writeLocalScratchpadMeta(context, prevUpdated, maxOf(prevCleared, nowMs))
            } else {
                writeLocalScratchpadMeta(context, maxOf(prevUpdated, nowMs), prevCleared)
            }
        } catch (e: Exception) {
            Log.w(TAG, "Failed recording scratchpad metadata", e)
        }
    }
}
