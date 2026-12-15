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

    fun isBgDataFirewallSupported(context: Context): Boolean =
        LightspeedNetworkUsageAnalyzer.hasCellularCapability(context)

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

    fun isAppBgDataBlocked(context: Context, packageName: String): Boolean {
        val blocked = context.defaultPrefs()
            .getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        return packageName in blocked
    }

    fun isAppAllBgBlocked(context: Context, packageName: String): Boolean {
        val blocked = context.defaultPrefs()
            .getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet()) ?: emptySet()
        return packageName in blocked
    }

    fun hasAnyFirewallRestrictions(context: Context): Boolean {
        val prefs = context.defaultPrefs()
        val net = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, emptySet())
        val lan = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, emptySet())
        val bg = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())
        val allBg = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())
        return !net.isNullOrEmpty() || !lan.isNullOrEmpty() || !bg.isNullOrEmpty() || !allBg.isNullOrEmpty()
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

    fun toggleAppBgDataFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) {
        if (packageName.isBlank() || packageName == context.packageName) return
        if (!isBgDataFirewallSupported(context)) return
        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(context, "Start Shizuku to manage background SIM data", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ShellArgGuard.isPackage(packageName)) return
        val uid = try {
            context.packageManager.getApplicationInfo(packageName, 0).uid
        } catch (_: Exception) {
            -1
        }
        if (uid <= 0) return

        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val current = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val nowBlocked = !current.contains(packageName)

        scope.launch {
            val cmd = if (nowBlocked) {
                "cmd netpolicy add restrict-background-blacklist $uid"
            } else {
                "cmd netpolicy remove restrict-background-blacklist $uid"
            }
            val exitCode = runShizukuExitCode(cmd)
            // Mutually exclusive: enabling SIM BG clears ALL BG if it was active
            val wasAllBg = nowBlocked && (prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())?.contains(packageName) == true)
            if (exitCode == 0 && wasAllBg) {
                runShizukuExitCode("appops set $packageName RUN_ANY_IN_BACKGROUND allow && am set-standby-bucket $packageName active")
            }
            withContext(Dispatchers.Main) {
                if (exitCode == 0) {
                    val updated = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())
                        ?.toMutableSet() ?: mutableSetOf()
                    if (nowBlocked) updated.add(packageName) else updated.remove(packageName)
                    val editor = prefs.edit().putStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, updated)
                    if (wasAllBg) {
                        val updatedAllBg = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())
                            ?.toMutableSet() ?: mutableSetOf()
                        updatedAllBg.remove(packageName)
                        editor.putStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, updatedAllBg)
                    }
                    editor.apply()
                    LightspeedPrivacyProfiler.invalidate(packageName)
                    val msg = if (nowBlocked) "SIM BG Data restricted: $appLabel" else "SIM BG Data allowed: $appLabel"
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                    onComplete?.invoke()
                } else {
                    Toast.makeText(appCtx, "BG Data command failed ($exitCode): $appLabel", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    fun toggleAppAllBgFirewall(
        context: Context,
        packageName: String,
        appLabel: String,
        onComplete: (() -> Unit)? = null
    ) {
        if (packageName.isBlank() || packageName == context.packageName) return
        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(context, "Start Shizuku to restrict all background activity", Toast.LENGTH_SHORT).show()
            return
        }
        if (!ShellArgGuard.isPackage(packageName)) return

        val appCtx = context.applicationContext
        val prefs = appCtx.defaultPrefs()
        val current = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())
            ?.toMutableSet() ?: mutableSetOf()
        val nowBlocked = !current.contains(packageName)

        scope.launch {
            val cmd = if (nowBlocked) {
                "appops set $packageName RUN_ANY_IN_BACKGROUND ignore && am set-standby-bucket $packageName restricted"
            } else {
                "appops set $packageName RUN_ANY_IN_BACKGROUND allow && am set-standby-bucket $packageName active"
            }
            val exitCode = runShizukuExitCode(cmd)
            // ALL BG absorbs SIM BG: clear any separate netpolicy blacklist entry when ALL BG is enabled
            val wasSimBg = nowBlocked && (prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())?.contains(packageName) == true)
            if (exitCode == 0 && wasSimBg) {
                val uid = try { appCtx.packageManager.getApplicationInfo(packageName, 0).uid } catch (_: Exception) { -1 }
                if (uid > 0) runShizukuExitCode("cmd netpolicy remove restrict-background-blacklist $uid")
            }
            withContext(Dispatchers.Main) {
                if (exitCode == 0) {
                    val updated = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())
                        ?.toMutableSet() ?: mutableSetOf()
                    if (nowBlocked) updated.add(packageName) else updated.remove(packageName)
                    val editor = prefs.edit().putStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, updated)
                    if (wasSimBg) {
                        val updatedSimBg = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())
                            ?.toMutableSet() ?: mutableSetOf()
                        updatedSimBg.remove(packageName)
                        editor.putStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, updatedSimBg)
                    }
                    editor.apply()
                    LightspeedPrivacyProfiler.invalidate(packageName)
                    val msg = if (nowBlocked) "All background blocked (Wi-Fi + SIM + jobs): $appLabel" else "Background allowed: $appLabel"
                    Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                    onComplete?.invoke()
                } else {
                    Toast.makeText(appCtx, "Background command failed ($exitCode): $appLabel", Toast.LENGTH_SHORT).show()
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
        val bgBlocked = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()
        val allBgBlocked = prefs.getStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, emptySet())
            ?.toSet() ?: emptySet()
        if (netBlocked.isEmpty() && lanBlocked.isEmpty() && bgBlocked.isEmpty() && allBgBlocked.isEmpty()) return

        if (!ElevatedTaskCloser.isShizukuActive) {
            Toast.makeText(appCtx, "Start Shizuku to restore blocked apps", Toast.LENGTH_SHORT).show()
            return
        }

        val plan = buildFirewallRestorePlan(netBlocked, lanBlocked)
        scope.launch {
            val remainingNet = netBlocked.toMutableSet().apply { removeAll(plan.invalidPackagesToDrop) }
            val remainingLan = lanBlocked.toMutableSet().apply { removeAll(plan.invalidPackagesToDrop) }
            val remainingBg = bgBlocked.toMutableSet()
            val remainingAllBg = allBgBlocked.toMutableSet()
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

            if (isBgDataFirewallSupported(appCtx)) {
                for (pkg in bgBlocked) {
                    val uid = try { appCtx.packageManager.getApplicationInfo(pkg, 0).uid } catch (_: Exception) { -1 }
                    if (uid <= 0 || runShizukuExitCode("cmd netpolicy remove restrict-background-blacklist $uid") == 0) {
                        remainingBg.remove(pkg)
                        restoredPkgs.add(pkg)
                    }
                }
            } else {
                remainingBg.clear()
            }

            for (pkg in allBgBlocked) {
                if (!ShellArgGuard.isPackage(pkg) ||
                    runShizukuExitCode("appops set $pkg RUN_ANY_IN_BACKGROUND allow && am set-standby-bucket $pkg active") == 0
                ) {
                    remainingAllBg.remove(pkg)
                    restoredPkgs.add(pkg)
                }
            }

            withContext(Dispatchers.Main) {
                prefs.edit()
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_BLOCKED_PACKAGES, remainingNet)
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_LAN_BLOCKED_PACKAGES, remainingLan)
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_BG_DATA_BLOCKED_PACKAGES, remainingBg)
                    .putStringSet(LightspeedPreferences.KEY_FIREWALL_ALL_BG_BLOCKED_PACKAGES, remainingAllBg)
                    .apply()
                for (pkg in restoredPkgs) {
                    LightspeedPrivacyProfiler.invalidate(pkg)
                }
                val remCount = remainingNet.size + remainingLan.size + remainingBg.size + remainingAllBg.size
                val msg = if (remCount == 0) {
                    "Restored network access (${restoredPkgs.size})"
                } else {
                    "Restored ${restoredPkgs.size}; $remCount failed"
                }
                Toast.makeText(appCtx, msg, Toast.LENGTH_SHORT).show()
                onComplete?.invoke()
            }
        }
    }
}
