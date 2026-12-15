package com.sbf.lightspeed.system

import android.content.Context
import android.os.Build
import android.os.IBinder
import android.util.Log
import rikka.shizuku.ShizukuBinderWrapper
import rikka.shizuku.SystemServiceHelper
import java.io.BufferedReader
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit

/**
 * Shizuku-elevated Wi-Fi Band Lock engine (Android 12+ / API 31+).
 *
 * Uses Android's `@SystemApi` `IWifiManager.setCoexUnsafeChannels()` via `ShizukuBinderWrapper`
 * (guarded by `WIFI_UPDATE_COEX_UNSAFE_CHANNELS`, granted to `com.android.shell`) with zero
 * manifest network permissions and zero root requirement.
 */
object LightspeedWifiBandEngine {

    private const val TAG = "WifiBandEngine"
    private const val WIFI_BAND_24_GHZ = 1
    private const val WIFI_BAND_5_GHZ = 2

    private val CHANNELS_24_GHZ = (1..14).toList()
    private val CHANNELS_5_GHZ = listOf(
        36, 40, 44, 48, 52, 56, 60, 64,
        100, 104, 108, 112, 116, 120, 124, 128, 132, 136, 140, 144,
        149, 153, 157, 161, 165
    )

    private val FREQ_REGEX = Regex("""Frequency:\s*(\d+)\s*MHz""")
    private val SSID_REGEX = Regex("""SSID:\s*"([^"]+)"""")

    data class ApplyResult(
        val success: Boolean,
        val detail: String? = null
    )

    data class LiveWifiBandInfo(
        val freqMhz: Int?,
        val ssid: String?
    ) {
        val bandLabel: String?
            get() = when (val f = freqMhz) {
                null -> null
                in 2400..2500 -> "2.4 GHz"
                in 4900..5900 -> "5 GHz"
                in 5925..7125 -> "6 GHz"
                else -> "${f} MHz"
            }
    }

    fun isSupported(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    fun getSavedMode(context: Context): String =
        context.defaultPrefs().getString(
            LightspeedPreferences.KEY_WIFI_BAND_LOCK_MODE,
            LightspeedPreferences.WIFI_BAND_MODE_AUTO
        ) ?: LightspeedPreferences.WIFI_BAND_MODE_AUTO

    fun saveMode(context: Context, mode: String) {
        context.defaultPrefs().edit()
            .putString(LightspeedPreferences.KEY_WIFI_BAND_LOCK_MODE, mode)
            .apply()
    }

    /**
     * Applies the requested Wi-Fi band policy via `IWifiManager.setCoexUnsafeChannels`.
     * Must be invoked on an IO/background thread.
     */
    fun applyMode(mode: String): ApplyResult {
        if (!isSupported()) {
            return ApplyResult(false, "Requires Android 12+")
        }
        if (!ElevatedTaskCloser.isShizukuActive) {
            return ApplyResult(false, "Shizuku offline")
        }
        return try {
            ShizukuExecHelper.exemptHiddenApis()
            val rawBinder = SystemServiceHelper.getSystemService("wifi")
                ?: return ApplyResult(false, "Wi-Fi service unavailable")
            val wrapped = ShizukuBinderWrapper(rawBinder)
            val stubClass = Class.forName("android.net.wifi.IWifiManager\$Stub")
            val asInterface = stubClass.getMethod("asInterface", IBinder::class.java)
            val wifiService = asInterface.invoke(null, wrapped)
                ?: return ApplyResult(false, "IWifiManager bind failed")

            val unsafeChannels: List<Any> = when (mode) {
                LightspeedPreferences.WIFI_BAND_MODE_5GHZ ->
                    buildCoexChannels(WIFI_BAND_24_GHZ, CHANNELS_24_GHZ)
                LightspeedPreferences.WIFI_BAND_MODE_24GHZ ->
                    buildCoexChannels(WIFI_BAND_5_GHZ, CHANNELS_5_GHZ)
                else -> emptyList()
            }

            val iWifiClass = Class.forName("android.net.wifi.IWifiManager")
            val setMethod = try {
                iWifiClass.getMethod("setCoexUnsafeChannels", List::class.java, Int::class.javaPrimitiveType)
            } catch (_: NoSuchMethodException) {
                wifiService.javaClass.methods.firstOrNull {
                    it.name == "setCoexUnsafeChannels" && it.parameterTypes.size == 2
                }
            } ?: return ApplyResult(false, "setCoexUnsafeChannels not found")

            setMethod.invoke(wifiService, unsafeChannels, 0)

            // Nudge Wi-Fi roam/scan evaluation when locking to a band
            if (mode != LightspeedPreferences.WIFI_BAND_MODE_AUTO) {
                try {
                    val proc = ElevatedTaskCloser.execShizukuArgv("cmd", "wifi", "start-scan")
                    proc?.waitFor(2, TimeUnit.SECONDS)
                    proc?.destroy()
                } catch (_: Exception) {
                }
            }
            ApplyResult(true)
        } catch (t: Throwable) {
            val root = t.cause ?: t
            Log.w(TAG, "applyMode($mode) failed", root)
            ApplyResult(false, root.message?.take(80) ?: root.javaClass.simpleName)
        }
    }

    /**
     * Reapplies a non-Auto saved band lock if Shizuku is active (e.g., after reboot/reconnect).
     */
    fun reapplyIfLocked(context: Context) {
        if (!NightlyFeatures.isWifiBandLockEnabled) return
        if (!isSupported() || !ElevatedTaskCloser.isShizukuActive) return
        val mode = getSavedMode(context)
        if (mode != LightspeedPreferences.WIFI_BAND_MODE_AUTO) {
            applyMode(mode)
        }
    }

    /**
     * Reads the current Wi-Fi frequency and SSID via `cmd wifi status` through Shizuku.
     * Must be invoked on an IO/background thread.
     */
    fun readLiveWifiBandInfo(): LiveWifiBandInfo {
        if (!ElevatedTaskCloser.isShizukuActive) return LiveWifiBandInfo(null, null)
        var proc: Process? = null
        return try {
            proc = ElevatedTaskCloser.execShizukuArgv("cmd", "wifi", "status")
            if (proc == null) return LiveWifiBandInfo(null, null)
            val output = BufferedReader(InputStreamReader(proc.inputStream)).use { reader ->
                buildString {
                    var lines = 0
                    while (lines < 12) {
                        val line = reader.readLine() ?: break
                        append(line).append('\n')
                        lines++
                    }
                }
            }
            proc.waitFor(2, TimeUnit.SECONDS)
            val freq = FREQ_REGEX.find(output)?.groupValues?.getOrNull(1)?.toIntOrNull()
            val ssid = SSID_REGEX.find(output)?.groupValues?.getOrNull(1)
            LiveWifiBandInfo(freq, ssid)
        } catch (e: Exception) {
            Log.w(TAG, "readLiveWifiBandInfo failed", e)
            LiveWifiBandInfo(null, null)
        } finally {
            try {
                proc?.destroy()
            } catch (_: Exception) {
            }
        }
    }

    private fun buildCoexChannels(band: Int, channels: List<Int>): List<Any> {
        val clazz = Class.forName("android.net.wifi.CoexUnsafeChannel")
        val ctor = clazz.getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
        return channels.map { ch -> ctor.newInstance(band, ch) }
    }
}
