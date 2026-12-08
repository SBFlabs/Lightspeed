package com.sbf.lightspeed.system

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Process
import android.os.storage.StorageManager
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * True per-app storage size from [StorageStatsManager] (requires Usage Access).
 *
 * Strict rule: **no APK file-size fallback**. When Usage Access is missing or the query fails, the size is
 * `null` and callers show `--` (or omit the chip) instead of a misleading `sourceDir` length.
 * `dataBytes` already includes `cacheBytes` on Android, so total = appBytes + dataBytes (cache is not added twice).
 */
object LightspeedAppStorageStats {
    private const val TTL_MS = 180_000L
    private data class Cached(val bytes: Long?, val atMs: Long)

    private val cache = ConcurrentHashMap<String, Cached>()
    private val inFlight = ConcurrentHashMap.newKeySet<String>()

    /** Cache-only read for draw code. Null = unknown, unavailable or not yet queried. */
    fun peek(packageName: String): Long? = cache[packageName]?.bytes

    fun clear() = cache.clear()

    /** Blocking query: call off the main thread. */
    fun queryBlocking(context: Context, packageName: String): Long? {
        val appCtx = context.applicationContext ?: context
        if (!LightspeedUsageStats.hasUsageAccess(appCtx)) return null
        return try {
            val ssm = appCtx.getSystemService(Context.STORAGE_STATS_SERVICE) as? StorageStatsManager ?: return null
            val ai = appCtx.packageManager.getApplicationInfo(packageName, 0)
            val uuid = ai.storageUuid ?: StorageManager.UUID_DEFAULT
            val stats = ssm.queryStatsForPackage(uuid, packageName, Process.myUserHandle())
            (stats.appBytes.coerceAtLeast(0L) + stats.dataBytes.coerceAtLeast(0L)).takeIf { it > 0L }
        } catch (e: Throwable) {
            logSwallowed("LightspeedAppStorageStats", "query", e)
            null
        }
    }

    /** Starts a background query unless a fresh value exists. [onDone] runs on the worker thread. */
    fun ensureAsync(context: Context, packageName: String, onDone: (() -> Unit)? = null) {
        val c = cache[packageName]
        if (c != null && System.currentTimeMillis() - c.atMs < TTL_MS) return
        if (!inFlight.add(packageName)) return
        thread(name = "AppStorageStats", isDaemon = true) {
            try {
                cache[packageName] = Cached(queryBlocking(context, packageName), System.currentTimeMillis())
            } finally {
                inFlight.remove(packageName)
                onDone?.invoke()
            }
        }
    }
}
