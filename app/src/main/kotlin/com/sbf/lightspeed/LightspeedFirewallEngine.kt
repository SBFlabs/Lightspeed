package com.sbf.lightspeed

import android.content.Context
import android.widget.Toast
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.ShellArgGuard
import com.sbf.lightspeed.system.defaultPrefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Per-app Internet (Android 12+ / API 31+ `cmd connectivity`) and LAN (Android 17+ / API 37+
 * `ACCESS_LOCAL_NETWORK`) Shizuku firewall controller with verified shell exit codes and 1-tap restore.
 */
object LightspeedFirewallEngine {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun isNetFirewallSupported(sdkInt: Int = android.os.Build.VERSION.SDK_INT): Boolean = sdkInt >= 31

    fun isLanFirewallSupported(sdkInt: Int = android.os.Build.VERSION.SDK_INT): Boolean = sdkInt >= 37

    fun isAppFirewallBlocked(context: Context, packageName: String): Boolean {
        val blocked = context.defaultPrefs()
            .getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        return packageName in blocked
    }

    fun isAppLanBlocked(context: Context, packageName: String): Boolean {
        val blocked = context.defaultPrefs()
            .getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        return packageName in blocked
    }

    fun hasAnyFirewallRestrictions(context: Context): Boolean {
        val prefs = context.defaultPrefs()
        val net = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet())
        val lan = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet())
        return !net.isNullOrEmpty() || !lan.isNullOrEmpty()
    }

    private fun runShizukuExitCode(cmd: String): Int {
        return try {
            ElevatedTaskCloser.execShizuku(cmd)?.waitFor() ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    fun toggleAppLanFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) {
        if (packageName.isBlank() || packageName == context.packageName) return
        if (!isLanFirewallSupported()) {
            Toast.makeText(context, "LAN blocking requires Android 17+", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(context, "Start Shizuku to manage LAN access", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ShellArgGuard.isPackage(packageName)) return

        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val current = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val nowBlocked = !current.contains(packageName)

        scope.launch {
            val cmd = if (nowBlocked) {
                "pm revoke $packageName android.permission.ACCESS_LOCAL_NETWORK"
            } else {
                "pm grant $packageName android.permission.ACCESS_LOCAL_NETWORK"
            }
            val exitCode = runShizukuExitCode(cmd)
            withContext(Dispatchers.Main) {
                if (exitCode == 0) {
                    val updated = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet())
                        ?.toMutableSet() ?: mutableSetOf()
                    if (nowBlocked) updated.add(packageName) else updated.remove(packageName)
                    prefs.edit().putStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, updated).apply()
                    LightspeedPrivacyProfiler.invalidate(packageName)
                    val msg = if (nowBlocked) "LAN restricted: $appLabel" else "LAN allowed: $appLabel"
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                    onComplete?.invoke()
                } else {
                    Toast.makeText(appCtx, "LAN command failed ($exitCode): $appLabel", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun toggleAppFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) {
        if (packageName.isBlank() || packageName == context.packageName) return
        if (!isNetFirewallSupported()) {
            Toast.makeText(context, "Network firewall requires Android 12+", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(context, "Start Shizuku to manage network firewall", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ShellArgGuard.isPackage(packageName)) return

        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val current = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val nowBlocked = !current.contains(packageName)

        scope.launch {
            val exitCode = if (nowBlocked) {
                val chainExit = runShizukuExitCode("cmd connectivity set-chain3-enabled true")
                if (chainExit != 0) {
                    chainExit
                } else {
                    runShizukuExitCode("cmd connectivity set-package-networking-enabled false $packageName")
                }
            } else {
                runShizukuExitCode("cmd connectivity set-package-networking-enabled true $packageName")
            }
            withContext(Dispatchers.Main) {
                if (exitCode == 0) {
                    val updated = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet())
                        ?.toMutableSet() ?: mutableSetOf()
                    if (nowBlocked) updated.add(packageName) else updated.remove(packageName)
                    prefs.edit().putStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, updated).apply()
                    LightspeedPrivacyProfiler.invalidate(packageName)
                    val stateLabel = if (nowBlocked) "BLOCKED" else "ALLOWED"
                    Toast.makeText(appCtx, "Firewall [$stateLabel]: $appLabel", Toast.LENGTH_SHORT).show()
                    onComplete?.invoke()
                } else {
                    Toast.makeText(appCtx, "Firewall command failed ($exitCode): $appLabel", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    internal data class FirewallRestorePlan(
        val netPackagesToGrant: List<String>,
        val lanPackagesToGrant: List<String>,
        val invalidPackagesToDrop: Set<String>
    )

    internal fun buildFirewallRestorePlan(
        netBlocked: Set<String>,
        lanBlocked: Set<String>,
        netSupported: Boolean = isNetFirewallSupported(),
        lanSupported: Boolean = isLanFirewallSupported(),
        isPackageValid: (String) -> Boolean = ShellArgGuard::isPackage
    ): FirewallRestorePlan {
        val invalid = mutableSetOf<String>()
        val netList = mutableListOf<String>()
        val lanList = mutableListOf<String>()
        for (pkg in netBlocked) {
            if (!isPackageValid(pkg)) invalid.add(pkg)
            else if (netSupported) netList.add(pkg)
        }
        for (pkg in lanBlocked) {
            if (!isPackageValid(pkg)) invalid.add(pkg)
            else if (lanSupported) lanList.add(pkg)
        }
        return FirewallRestorePlan(netList, lanList, invalid)
    }

    fun restoreAllFirewallRules(
        context: Context,
        onComplete: (() -> Unit)? = null
    ) {
        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val netBlocked = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()
        val lanBlocked = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()
        if (netBlocked.isEmpty() && lanBlocked.isEmpty()) return

        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(appCtx, "Start Shizuku to restore blocked apps", Toast.LENGTH_SHORT).show()
            return
        }

        val plan = buildFirewallRestorePlan(netBlocked, lanBlocked)
        scope.launch {
            val remainingNet = netBlocked.toMutableSet().apply { removeAll(plan.invalidPackagesToDrop) }
            val remainingLan = lanBlocked.toMutableSet().apply { removeAll(plan.invalidPackagesToDrop) }
            val restoredPkgs = mutableSetOf<String>()

            if (isNetFirewallSupported()) {
                for (pkg in plan.netPackagesToGrant) {
                    if (runShizukuExitCode("cmd connectivity set-package-networking-enabled true $pkg") == 0) {
                        remainingNet.remove(pkg)
                        restoredPkgs.add(pkg)
                    }
                }
            } else {
                remainingNet.clear()
            }

            if (isLanFirewallSupported()) {
                for (pkg in plan.lanPackagesToGrant) {
                    if (runShizukuExitCode("pm grant $pkg android.permission.ACCESS_LOCAL_NETWORK") == 0) {
                        remainingLan.remove(pkg)
                        restoredPkgs.add(pkg)
                    }
                }
            } else {
                remainingLan.clear()
            }

            withContext(Dispatchers.Main) {
                prefs.edit()
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, remainingNet)
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, remainingLan)
                    .apply()
                for (pkg in restoredPkgs) {
                    LightspeedPrivacyProfiler.invalidate(pkg)
                }
                val msg = if (remainingNet.isEmpty() && remainingLan.isEmpty()) {
                    "Restored network access (${restoredPkgs.size})"
                } else {
                    "Restored ${restoredPkgs.size}; ${remainingNet.size + remainingLan.size} failed"
                }
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                onComplete?.invoke()
            }
        }
    }
}
