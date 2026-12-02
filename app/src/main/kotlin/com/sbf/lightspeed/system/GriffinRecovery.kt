package com.sbf.lightspeed.system

import android.accessibilityservice.AccessibilityServiceInfo
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.util.Log
import android.view.accessibility.AccessibilityManager
import java.util.concurrent.ConcurrentHashMap

/**
 * Griffin Recovery Engine.
 * Provides autonomous macro recovery recipes for crashed accessibility services
 * using Shizuku privileged shell execution and atomic secure settings updates.
 */
object GriffinRecovery {
    private const val TAG = "GriffinRecovery"
    private const val DEBOUNCE_MS = 60_000L

    private val lastRecoveryMap = ConcurrentHashMap<String, Long>()

    data class AccessibilityDumpSnapshot(
        val crashedPackages: Set<String>,
        val crashedComponents: Set<ComponentName>,
        val bindingComponents: Set<ComponentName>,
        val boundComponents: Set<ComponentName>
    )

    private val componentTokenRegex = Regex("""[a-zA-Z0-9_.]+/[a-zA-Z0-9_.$]+""")
    private val pkgOrComponentRegex = Regex("""[a-zA-Z0-9_.]+(?:/[a-zA-Z0-9_.$]+)?""")

    /**
     * Captures a single parsed snapshot of `dumpsys accessibility` covering
     * Crashed, Binding, and Bound services across both full and shorthand component names.
     */
    fun captureAccessibilitySnapshot(): AccessibilityDumpSnapshot? {
        if (!ElevatedTaskCloser.isShizukuActive) return null
        val crashedPackages = mutableSetOf<String>()
        val crashedComponents = mutableSetOf<ComponentName>()
        val bindingComponents = mutableSetOf<ComponentName>()
        val boundComponents = mutableSetOf<ComponentName>()
        try {
            val process = ElevatedTaskCloser.execShizuku("dumpsys accessibility 2>&1") ?: return null
            val reader = process.inputStream.bufferedReader()
            var section: String? = null
            var line: String?

            fun parseSectionText(targetSection: String, text: String) {
                if (targetSection == "crashed") {
                    extractPackages(text, crashedPackages)
                    extractComponents(text, crashedComponents)
                } else if (targetSection == "binding") {
                    extractComponents(text, bindingComponents)
                } else if (targetSection == "bound") {
                    extractComponents(text, boundComponents)
                }
            }

            while (reader.readLine().also { line = it } != null) {
                val l = line!!
                val trimmed = l.trim()
                val nextHeader = when {
                    trimmed.startsWith("Crashed services:", ignoreCase = true) -> "crashed"
                    trimmed.startsWith("Binding services:", ignoreCase = true) -> "binding"
                    trimmed.startsWith("Bound services:", ignoreCase = true) -> "bound"
                    trimmed.startsWith("Client list") ||
                        trimmed.startsWith("Enabled services") ||
                        trimmed.startsWith("User state") ||
                        trimmed.startsWith("Global state") ||
                        trimmed.startsWith("Accessibility Display Listener") -> "other"
                    else -> null
                }
                if (nextHeader != null) {
                    section = if (nextHeader == "other") null else nextHeader
                    if (section != null) {
                        val content = trimmed.substringAfter(":", "").trim()
                        if (content.isNotEmpty() && content != "{}") {
                            parseSectionText(section, content)
                        }
                    }
                    continue
                }
                section?.let { parseSectionText(it, l) }
            }
            process.waitForOrKill()
        } catch (e: Exception) {
            Log.w(TAG, "captureAccessibilitySnapshot failed", e)
            return null
        }
        return AccessibilityDumpSnapshot(
            crashedPackages = crashedPackages,
            crashedComponents = crashedComponents,
            bindingComponents = bindingComponents,
            boundComponents = boundComponents
        )
    }

    /**
     * Inspects `dumpsys accessibility` and returns all package names listed
     * under the "Crashed services" section.
     */
    fun getCrashedAccessibilityPackages(): Set<String> =
        captureAccessibilitySnapshot()?.crashedPackages ?: emptySet()

    private fun extractComponents(text: String, outSet: MutableSet<ComponentName>) {
        for (match in componentTokenRegex.findAll(text)) {
            ComponentName.unflattenFromString(match.value)?.let { outSet.add(it) }
        }
    }

    private fun extractPackages(text: String, outSet: MutableSet<String>) {
        for (match in pkgOrComponentRegex.findAll(text)) {
            val str = match.value
            val pkg = if (str.contains('/')) str.substringBefore('/') else str
            if (pkg.isNotEmpty()) {
                outSet.add(pkg.lowercase())
            }
        }
    }

    /**
     * Verifies that an already-enabled accessibility service is genuinely bound/running rather than
     * stuck in the Android Settings "Not working" state (e.g., OEM background-killed while still
     * present in `enabled_accessibility_services`). Gracefully returns true when Shizuku is offline.
     */
    fun isServiceBoundAndHealthy(
        context: Context,
        targetCn: ComponentName,
        snapshot: AccessibilityDumpSnapshot?
    ): Boolean {
        if (!ElevatedTaskCloser.isShizukuActive) return true
        val dump = snapshot ?: captureAccessibilitySnapshot() ?: return true

        val isCrashed = dump.crashedComponents.contains(targetCn) ||
            dump.crashedPackages.contains(targetCn.packageName.lowercase())
        if (isCrashed) return false
        if (dump.bindingComponents.contains(targetCn) || dump.boundComponents.contains(targetCn)) {
            return true
        }

        // Fast local binder check: AccessibilityManager reports currently bound services directly
        try {
            val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager
            val boundList = am?.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
            if (boundList != null) {
                val foundBound = boundList.any { sInfo ->
                    val si = sInfo.resolveInfo?.serviceInfo
                    val cnFromInfo = if (si != null) ComponentName(si.packageName, si.name) else null
                    val cnFromId = ComponentName.unflattenFromString(sInfo.id)
                    cnFromInfo == targetCn || cnFromId == targetCn
                }
                if (foundBound) return true
            }
        } catch (_: Exception) {}

        // Confirm via targeted component service dump (covers feedbackType == 0 services)
        return try {
            val cmd = "dumpsys activity services ${shellSingleQuote(targetCn.flattenToString())} 2>/dev/null"
            val proc = ElevatedTaskCloser.execShizuku(cmd) ?: return true
            val out = proc.readTextOrKill().orEmpty()
            val hasRecord = out.contains("ServiceRecord{")
            val hasLiveApp = out.contains("app=ProcessRecord{") && !out.contains("app=null")
            val hasBinding = out.contains("hasBound=true") || out.contains("Connections:")
            hasRecord && hasLiveApp && hasBinding
        } catch (e: Exception) {
            Log.w(TAG, "isServiceBoundAndHealthy activity services check failed for $targetCn", e)
            true
        }
    }

    /**
     * Revives a service that is present in `enabled_accessibility_services` yet unbound ("Not working")
     * or crashed by cleanly toggling it off, waiting ~250ms, clearing background restrictions, and
     * re-appending all enabled components of its package so AccessibilityManagerService re-binds it.
     */
    fun toggleRebindUnbound(
        context: Context,
        packageName: String,
        componentString: String,
        isCrashedInDumpsys: Boolean = false
    ): Boolean {
        if (isCrashedInDumpsys) {
            return recover(context, packageName, componentString, skipDebounce = false)
        }
        if (packageName.isBlank() || componentString.isBlank() || !ShellArgGuard.isPackage(packageName)) return false

        val targetCn = ComponentName.unflattenFromString(componentString)
        val svcLong = targetCn?.flattenToString() ?: componentString
        val now = System.currentTimeMillis()
        val lastRecovery = lastRecoveryMap[svcLong] ?: 0L
        if (now - lastRecovery < DEBOUNCE_MS) {
            Log.i(TAG, "Debounced unbound toggle-rebind for $svcLong (${now - lastRecovery}ms < 60s)")
            return false
        }
        lastRecoveryMap[svcLong] = now

        val packageComponents = collectPackageComponents(context, packageName, svcLong)
        Log.i(TAG, "Executing unbound toggle-rebind for $svcLong (components=$packageComponents)")
        FlightLog.log("watchdog", true, "Revive attempt: $svcLong (enabled but unbound / not working)")

        if (!toggleComponentsInSettings(context, packageComponents, packageName, enable = false)) {
            FlightLog.log("watchdog", false, "Revive result: $svcLong (unbound strip failed)")
            return false
        }

        try {
            Thread.sleep(250L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }

        if (ElevatedTaskCloser.isShizukuActive) {
            val wakeCmd = "appops set $packageName RUN_IN_BACKGROUND allow 2>/dev/null; appops set $packageName RUN_ANY_IN_BACKGROUND allow 2>/dev/null; am startservice -n ${shellSingleQuote(svcLong)} 2>/dev/null || true"
            ElevatedTaskCloser.execShizuku(wakeCmd)?.waitForOrKill()
        }

        val success = toggleComponentsInSettings(context, packageComponents, packageName, enable = true)
        FlightLog.log(
            "watchdog",
            success,
            "Revive result: $svcLong (unbound toggle-rebind ${if (success) "succeeded" else "failed"})"
        )
        return success
    }

    private fun collectPackageComponents(context: Context, packageName: String, fallbackLong: String): Set<String> {
        val currentRaw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val packageComponents = LinkedHashSet<String>()
        for (entry in currentRaw.split(":").map { it.trim() }.filter { it.isNotEmpty() }) {
            val cn = ComponentName.unflattenFromString(entry)
            val entryPkg = cn?.packageName ?: if (entry.contains('/')) entry.substringBefore('/') else entry
            if (entryPkg.equals(packageName, ignoreCase = true)) {
                packageComponents.add(cn?.flattenToString() ?: entry)
            }
        }
        packageComponents.add(fallbackLong)
        return packageComponents
    }

    /**
     * Inspects `dumpsys accessibility` and returns true ONLY if [packageName] appears
     * under the "Crashed services" section.
     */
    fun isCrashed(packageName: String): Boolean {
        if (packageName.isBlank()) return false
        return getCrashedAccessibilityPackages().contains(packageName.lowercase())
    }

    /**
     * Returns true if recovery for [componentString] is currently debounced (< 60s since last run).
     */
    fun isDebounced(componentString: String): Boolean {
        val targetCn = ComponentName.unflattenFromString(componentString)
        val svcLong = targetCn?.flattenToString() ?: componentString
        val now = System.currentTimeMillis()
        val lastRecovery = lastRecoveryMap[svcLong] ?: 0L
        return now - lastRecovery < DEBOUNCE_MS
    }

    /**
     * Executes Griffin macro recovery recipe for a crashed package/component:
     * 1. Records all currently enabled accessibility components of that package before force-stop
     * 2. `killall -9 <pkg>` and `am force-stop <pkg>`
     * 3. Removes recorded components from secure enabled_accessibility_services (OFF)
     * 4. Waits 500 ms
     * 5. Adds ALL of them back in one write (ON)
     *
     * Enforces a 60-second debounce per component.
     */
    fun recover(context: Context, packageName: String, componentString: String, skipDebounce: Boolean = false): Boolean {
        if (packageName.isBlank() || componentString.isBlank() || !ShellArgGuard.isPackage(packageName)) return false

        val targetCn = ComponentName.unflattenFromString(componentString)
        val svcLong = targetCn?.flattenToString() ?: componentString

        val now = System.currentTimeMillis()
        val lastRecovery = lastRecoveryMap[svcLong] ?: 0L
        if (!skipDebounce && now - lastRecovery < DEBOUNCE_MS) {
            val skipMsg = "Debounced recovery for $svcLong (last run ${now - lastRecovery}ms ago)"
            Log.i(TAG, skipMsg)
            FlightLog.log("watchdog", false, "Revive skip: $svcLong (debounced, ${now - lastRecovery}ms < 60s)")
            return false
        }
        lastRecoveryMap[svcLong] = now

        // Step 0: Record every enabled accessibility component of this package before force-stop
        val currentRaw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val packageComponents = LinkedHashSet<String>()
        for (entry in currentRaw.split(":").map { it.trim() }.filter { it.isNotEmpty() }) {
            val cn = ComponentName.unflattenFromString(entry)
            val entryPkg = cn?.packageName ?: if (entry.contains('/')) entry.substringBefore('/') else entry
            if (entryPkg.equals(packageName, ignoreCase = true)) {
                packageComponents.add(cn?.flattenToString() ?: entry)
            }
        }
        packageComponents.add(svcLong)

        Log.i(TAG, "Executing Griffin recovery recipe for pkg=$packageName component=$svcLong (all components: $packageComponents)")
        FlightLog.log("watchdog", true, "Revive attempt: $svcLong (crashed in dumpsys)")

        // Step 1 & 2: killall -9 <pkg> and am force-stop <pkg>
        if (ElevatedTaskCloser.isShizukuActive) {
            val killCmd = "killall -9 $packageName 2>/dev/null; am force-stop $packageName 2>/dev/null"
            ElevatedTaskCloser.execShizuku(killCmd)?.waitForOrKill()
        }

        // Step 3: Remove recorded components of this package from secure enabled_accessibility_services (OFF)
        toggleComponentsInSettings(context, packageComponents, packageName, enable = false)

        // Step 4: Wait 500 ms
        try {
            Thread.sleep(500L)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }

        // Step 5: Add ALL of them back (ON) in one write
        val success = toggleComponentsInSettings(context, packageComponents, packageName, enable = true)

        Log.i(TAG, "Griffin recovery complete for $packageName: success=$success")
        FlightLog.log("watchdog", success, "Revive result: $svcLong (crashed recovery ${if (success) "succeeded" else "failed"})")
        return success
    }

    /**
     * Executes plain re-add of a missing accessibility component without force-stopping the host package.
     * Merges the component into secure enabled_accessibility_services in one atomic write.
     * Enforces a 60-second debounce per component.
     */
    fun plainReAdd(context: Context, componentString: String, reason: String = "missing 2 consecutive pulses", skipDebounce: Boolean = false): Boolean {
        if (componentString.isBlank()) return false

        val targetCn = ComponentName.unflattenFromString(componentString)
        val svcLong = targetCn?.flattenToString() ?: componentString
        val packageName = targetCn?.packageName ?: if (componentString.contains('/')) componentString.substringBefore('/') else componentString
        if (!ShellArgGuard.isPackage(packageName)) return false

        val now = System.currentTimeMillis()
        val lastRecovery = lastRecoveryMap[svcLong] ?: 0L
        if (!skipDebounce && now - lastRecovery < DEBOUNCE_MS) {
            val skipMsg = "Debounced plain re-add for $svcLong (last run ${now - lastRecovery}ms ago)"
            Log.i(TAG, skipMsg)
            FlightLog.log("watchdog", false, "Revive skip: $svcLong (debounced, ${now - lastRecovery}ms < 60s)")
            return false
        }
        lastRecoveryMap[svcLong] = now

        Log.i(TAG, "Executing plain re-add for component=$svcLong pkg=$packageName")
        FlightLog.log("watchdog", true, "Revive attempt: $svcLong ($reason)")

        val success = toggleComponentsInSettings(context, setOf(svcLong), packageName, enable = true)

        Log.i(TAG, "Plain re-add complete for $svcLong: success=$success")
        FlightLog.log("watchdog", success, "Revive result: $svcLong (plain re-add ${if (success) "succeeded" else "failed"})")
        return success
    }

    private fun shellSingleQuote(value: String): String =
        "'" + value.replace("'", "'\\''") + "'"

    private fun toggleComponentsInSettings(
        context: Context,
        components: Set<String>,
        packageName: String,
        enable: Boolean
    ): Boolean {
        val targetCns = components.mapNotNull { ComponentName.unflattenFromString(it) }

        val currentRaw = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: ""
        val entries = currentRaw.split(":").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()

        entries.removeAll { entry ->
            val entryCn = ComponentName.unflattenFromString(entry)
            components.any { comp ->
                entry.equals(comp, ignoreCase = true) ||
                (entryCn != null && targetCns.contains(entryCn))
            }
        }

        if (enable) {
            for (comp in components) {
                val compCn = ComponentName.unflattenFromString(comp)
                val canonical = compCn?.flattenToString() ?: comp
                if (!entries.any { it.equals(canonical, ignoreCase = true) || (compCn != null && ComponentName.unflattenFromString(it) == compCn) }) {
                    entries.add(canonical)
                }
            }
        }

        val newServices = entries.joinToString(":")
        val a11yEnabled = if (entries.isNotEmpty()) 1 else 0

        LightspeedWatchdogEngine.recordInternalWrite()

        val canWrite = context.checkCallingOrSelfPermission(
            android.Manifest.permission.WRITE_SECURE_SETTINGS
        ) == android.content.pm.PackageManager.PERMISSION_GRANTED

        if (canWrite) {
            try {
                Settings.Secure.putString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, newServices)
                Settings.Secure.putInt(context.contentResolver, Settings.Secure.ACCESSIBILITY_ENABLED, a11yEnabled)
                return true
            } catch (e: Exception) {
                Log.w(TAG, "Direct Settings write failed in toggleComponentsInSettings", e)
            }
        }

        if (ElevatedTaskCloser.isShizukuActive) {
            val restrictedCmd = if (enable) "appops set $packageName ACCESS_RESTRICTED_SETTINGS allow 2>/dev/null; " else ""
            val cmd = "${restrictedCmd}settings put secure enabled_accessibility_services ${shellSingleQuote(newServices)} && settings put secure accessibility_enabled $a11yEnabled"
            val p = ElevatedTaskCloser.execShizuku(cmd)
            return p?.waitForOrKill() == 0
        }

        return false
    }
}
