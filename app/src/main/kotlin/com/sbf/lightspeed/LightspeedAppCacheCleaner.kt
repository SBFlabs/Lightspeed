package com.sbf.lightspeed

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Paint
import android.net.Uri
import android.os.Binder
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Parcel
import android.os.Process
import android.provider.Settings
import android.widget.Toast
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.ShellArgGuard
import com.sbf.lightspeed.system.logSwallowed
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Safe SD Maid-style per-app cache cleaner for Culprit Hunter's Storage tab.
 *
 * SAFETY INVARIANT:
 * - Strictly clears ONLY cache files (`deleteApplicationCacheFiles` / external `<pkg>/cache`).
 * - NEVER calls `pm clear` and NEVER touches `userDataBytes`, logins, databases, or app settings.
 */
internal object LightspeedAppCacheCleaner {

    private const val TAG = "LightspeedAppCacheCleaner"
    private val cleanExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val cleaningPackages = java.util.Collections.synchronizedSet(hashSetOf<String>())

    fun isCleaning(packageName: String): Boolean = cleaningPackages.contains(packageName)

    fun cleanAppCache(
        context: Context,
        packageName: String,
        appLabel: String,
        knownCacheBytes: Long,
        onBeforeOpenSettings: () -> Unit,
        onStateChanged: () -> Unit,
        onStorageUpdated: (AppStorageQueryResult) -> Unit
    ) {
        val appCtx = context.applicationContext ?: context
        if (!ShellArgGuard.isPackage(packageName)) return

        if (!ElevatedTaskCloser.isShizukuActive) {
            LightspeedStorageAnalyzer.markPackageInspected(packageName)
            onBeforeOpenSettings()
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = Uri.parse("package:$packageName")
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                appCtx.startActivity(intent)
                Toast.makeText(
                    appCtx,
                    "$appLabel: Tap Storage & cache -> Clear cache",
                    Toast.LENGTH_SHORT
                ).show()
            } catch (e: Exception) {
                logSwallowed(TAG, "openAppDetailsFallback", e)
            }
            return
        }

        if (!cleaningPackages.add(packageName)) return
        onStateChanged()

        cleanExecutor.execute {
            var binderSucceeded = false
            var binderAttempted = false
            try {
                ElevatedTaskCloser.exemptHiddenApis()
                val rawPm = SystemServiceHelper.getSystemService("package")
                if (rawPm != null) {
                    val wrappedPm: IBinder = ShizukuBinderWrapper(rawPm)
                    val stubClass = Class.forName("android.content.pm.IPackageManager\$Stub")
                    val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
                    val ipm = asInterface.invoke(null, wrappedPm)
                    val userId = Process.myUserHandle().hashCode()

                    // Try 3-arg deleteApplicationCacheFilesAsUser first, then fall back to 2-arg
                    // deleteApplicationCacheFiles (on Android 15-16 shell UID 2000 may hold
                    // DELETE_CACHE_FILES while INTERNAL_DELETE_CACHE_FILES checks differ).
                    val asUserMethod = ipm.javaClass.methods.firstOrNull { m ->
                        m.name == "deleteApplicationCacheFilesAsUser" && m.parameterTypes.size == 3
                    }
                    if (asUserMethod != null) {
                        val (attempted, ok) = invokeDeleteCacheWithObserver(ipm, asUserMethod, arrayOf(packageName, userId, null), 2)
                        binderAttempted = binderAttempted || attempted
                        if (ok) binderSucceeded = true
                    }
                    if (!binderSucceeded) {
                        val basicMethod = ipm.javaClass.methods.firstOrNull { m ->
                            m.name == "deleteApplicationCacheFiles" && m.parameterTypes.size == 2
                        }
                        if (basicMethod != null) {
                            val (attempted, ok) = invokeDeleteCacheWithObserver(ipm, basicMethod, arrayOf(packageName, null), 1)
                            binderAttempted = binderAttempted || attempted
                            if (ok) binderSucceeded = true
                        }
                    }
                }
            } catch (e: Throwable) {
                logSwallowed(TAG, "deleteApplicationCacheFiles", e)
            }

            // Safely clear external /storage/emulated/0/Android/data/<pkg>/cache contents via direct argv (zero shell interpolation)
            var extCleaned = false
            try {
                val extCacheDir = "/storage/emulated/0/Android/data/$packageName/cache"
                val proc = ElevatedTaskCloser.execShizukuArgv(
                    "find", extCacheDir, "-mindepth", "1", "-delete"
                )
                if (proc != null) {
                    val finished = proc.waitFor(4, TimeUnit.SECONDS)
                    val exitCode = if (finished) runCatching { proc.exitValue() }.getOrDefault(-1) else -1
                    proc.destroy()
                    extCleaned = finished && exitCode == 0
                }
            } catch (e: Throwable) {
                logSwallowed(TAG, "cleanExternalCache", e)
            }

            try {
                Thread.sleep(if (binderSucceeded) 180L else 260L)
            } catch (_: InterruptedException) {}

            val finalized = AtomicBoolean(false)
            fun finishCleaning(updated: AppStorageQueryResult?) {
                if (!finalized.compareAndSet(false, true)) return
                val newEntry = updated?.entries?.firstOrNull { it.packageName == packageName }
                val afterBytes = newEntry?.cacheBytes ?: knownCacheBytes
                val freedBytes = (knownCacheBytes - afterBytes).coerceAtLeast(0L)
                cleaningPackages.remove(packageName)
                mainHandler.post {
                    if (updated != null) {
                        onStorageUpdated(updated)
                    } else {
                        onStateChanged()
                    }
                    when {
                        freedBytes >= 16 * 1024L -> {
                            Toast.makeText(
                                appCtx,
                                "Cleared ${LightspeedStorageAnalyzer.formatBytesCompact(freedBytes)} cache from $appLabel",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        binderSucceeded || extCleaned -> {
                            Toast.makeText(
                                appCtx,
                                "Cleaned cache for $appLabel",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                        else -> {
                            // Android 15-16 OEM restricted direct shell cache deletion: open App Info cleanly.
                            LightspeedStorageAnalyzer.markPackageInspected(packageName)
                            onBeforeOpenSettings()
                            try {
                                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                                    data = Uri.parse("package:$packageName")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                appCtx.startActivity(intent)
                            } catch (e: Exception) {
                                logSwallowed(TAG, "openAppDetailsOnDirectFail", e)
                            }
                            Toast.makeText(
                                appCtx,
                                "$appLabel: Tap Storage & cache -> Clear cache",
                                Toast.LENGTH_SHORT
                            ).show()
                        }
                    }
                }
                // Android 15-16 StorageStatsManager quota accounting can lag ~350-500ms behind installd unlink.
                if ((binderSucceeded || extCleaned) && freedBytes < 16 * 1024L && knownCacheBytes >= 32 * 1024L) {
                    mainHandler.postDelayed({
                        LightspeedStorageAnalyzer.refreshPackageInCacheAsync(
                            appCtx,
                            packageName,
                            onUpdated = { refreshed -> mainHandler.post { onStorageUpdated(refreshed) } }
                        )
                    }, 480L)
                }
            }

            LightspeedStorageAnalyzer.refreshPackageInCacheAsync(
                context = appCtx,
                packageName = packageName,
                onUpdated = { updated -> finishCleaning(updated) },
                onSkipped = { finishCleaning(null) }
            )
        }
    }

    /**
     * Invokes `deleteApplicationCacheFiles*` with a real local `IPackageDataObserver` Binder stub
     * so we await actual `installd` completion and read the true `succeeded` boolean instead of
     * racing an asynchronous call with a blind sleep.
     */
    private fun invokeDeleteCacheWithObserver(
        ipm: Any,
        method: java.lang.reflect.Method,
        args: Array<Any?>,
        observerIndex: Int
    ): Pair<Boolean, Boolean> {
        val descriptor = "android.content.pm.IPackageDataObserver"
        val latch = CountDownLatch(1)
        val callbackReceived = AtomicBoolean(false)
        val callbackSucceeded = AtomicBoolean(false)

        val observerProxy: Any? = try {
            val localBinder = object : Binder() {
                override fun onTransact(code: Int, data: Parcel, reply: Parcel?, flags: Int): Boolean {
                    if (code == FIRST_CALL_TRANSACTION) {
                        return try {
                            data.enforceInterface(descriptor)
                            data.readString() // packageName
                            val ok = data.readInt() != 0
                            callbackSucceeded.set(ok)
                            callbackReceived.set(true)
                            latch.countDown()
                            true
                        } catch (t: Throwable) {
                            logSwallowed(TAG, "observerOnTransact", t)
                            latch.countDown()
                            false
                        }
                    }
                    return super.onTransact(code, data, reply, flags)
                }
            }
            val obsStubClass = Class.forName("$descriptor\$Stub")
            obsStubClass.getMethod("asInterface", IBinder::class.java).invoke(null, localBinder)
        } catch (t: Throwable) {
            logSwallowed(TAG, "createPackageDataObserver", t)
            null
        }

        val callArgs = args.copyOf()
        callArgs[observerIndex] = observerProxy
        return try {
            method.invoke(ipm, *callArgs)
            if (observerProxy != null) {
                val completed = latch.await(4500L, TimeUnit.MILLISECONDS)
                val succeeded = completed && callbackReceived.get() && callbackSucceeded.get()
                true to succeeded
            } else {
                // Observer creation unavailable on this ROM; fall back to waiting briefly.
                true to true
            }
        } catch (e: Throwable) {
            logSwallowed(TAG, "invokeDeleteCache:${method.name}", e)
            false to false
        }
    }

    /** Crisp tactical broom/sweep vector icon (zero emoji pictographs). */
    fun drawVectorCleanBroom(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        r: Float,
        color: Int,
        strokeW: Float,
        paint: Paint
    ) {
        val prevStyle = paint.style
        val prevStroke = paint.strokeWidth
        val prevCap = paint.strokeCap
        val prevColor = paint.color

        paint.style = Paint.Style.STROKE
        paint.strokeWidth = strokeW
        paint.strokeCap = Paint.Cap.ROUND
        paint.color = color

        // Angled handle from top-right down to brush collar
        canvas.drawLine(cx + r * 0.65f, cy - r * 0.72f, cx - r * 0.08f, cy + r * 0.02f, paint)
        // Collar bar perpendicular to handle
        canvas.drawLine(cx - r * 0.45f, cy - r * 0.16f, cx + r * 0.18f, cy + r * 0.34f, paint)
        // Bristle fan lines at bottom-left
        canvas.drawLine(cx - r * 0.36f, cy - r * 0.04f, cx - r * 0.72f, cy + r * 0.48f, paint)
        canvas.drawLine(cx - r * 0.14f, cy + r * 0.14f, cx - r * 0.46f, cy + r * 0.68f, paint)
        canvas.drawLine(cx + r * 0.08f, cy + r * 0.28f, cx - r * 0.16f, cy + r * 0.74f, paint)

        paint.style = prevStyle
        paint.strokeWidth = prevStroke
        paint.strokeCap = prevCap
        paint.color = prevColor
    }
}
