package com.sbf.lightspeed.system

import android.app.KeyguardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.system.display.AirlockSessionEngine
import com.sbf.lightspeed.system.display.LightspeedConsciousAirlockOverlay
import com.sbf.lightspeed.system.display.LightspeedSmartPixelsOverlay
import com.sbf.lightspeed.system.display.LightspeedTelemetryHudOverlay

object LightspeedForegroundTracker {
    private const val NON_FULLSCREEN_DEBOUNCE_MS = 60L

    @Volatile
    private var cachedLauncherPackages: Set<String> = emptySet()
    @Volatile
    private var lastLauncherPackagesQueryTimeMs: Long = 0L

    @Volatile
    var currentActivityClass: String? = null
        internal set

    private val mainHandler = Handler(Looper.getMainLooper())
    private var pendingWindowResolveRunnable: Runnable? = null

    fun isRealComponentClass(className: String): Boolean {
        if (className.isBlank()) return false
        if (className.startsWith("android.widget.") ||
            className.startsWith("android.view.") ||
            className.startsWith("com.android.internal.") ||
            className.startsWith("android.inputmethodservice.")
        ) return false
        if (className.startsWith("com.sbf.lightspeed")) return false
        if (className.contains("FrameLayout") ||
            className.contains("LinearLayout") ||
            className.contains("RelativeLayout") ||
            className.contains("DecorView") ||
            className.contains("PopupWindow") ||
            className.contains("Popup")
        ) return false
        return true
    }

    fun resolveActiveWindowId(service: android.accessibilityservice.AccessibilityService?): String =
        com.sbf.lightspeed.system.bot.LightspeedBotScreenScanner.resolveActiveWindowId(service)

    fun getLauncherPackagesCached(context: Context): Set<String> {
        val now = SystemClock.uptimeMillis()
        if (now - lastLauncherPackagesQueryTimeMs > 60_000L || cachedLauncherPackages.isEmpty()) {
            val intent = Intent(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME) }
            val defaultResolve = try {
                context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                    ?: context.packageManager.resolveActivity(intent, 0)
            } catch (_: Exception) {
                null
            }
            val resolvedPkg = defaultResolve?.activityInfo?.packageName
            cachedLauncherPackages = if (!resolvedPkg.isNullOrBlank() && resolvedPkg != "android" && !resolvedPkg.endsWith("ResolverActivity")) {
                setOf(resolvedPkg)
            } else {
                val resolveInfos = try {
                    context.packageManager.queryIntentActivities(intent, 0)
                } catch (_: Exception) {
                    emptyList()
                }
                val systemHomes = resolveInfos.mapNotNull { ri ->
                    val pkg = ri.activityInfo?.packageName
                    val isSys = ((ri.activityInfo?.applicationInfo?.flags ?: 0) and ApplicationInfo.FLAG_SYSTEM) != 0
                    if (!pkg.isNullOrBlank() && pkg != "android" && isSys) pkg else null
                }.toMutableSet()
                for (oem in LightspeedOrientationEngine.KNOWN_TRANSSION_LAUNCHERS) {
                    try {
                        context.packageManager.getPackageInfo(oem, 0)
                        systemHomes.add(oem)
                    } catch (_: Exception) {}
                }
                systemHomes
            }
            lastLauncherPackagesQueryTimeMs = now
        }
        return cachedLauncherPackages
    }

    fun isInputMethodPackage(context: Context, pkg: String): Boolean {
        return try {
            val imm = context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
            imm?.enabledInputMethodList?.any { it.packageName == pkg } == true
        } catch (_: Exception) {
            false
        }
    }

    fun trackForegroundPackage(
        context: Context,
        pkg: String,
        className: String = "",
        isFullScreen: Boolean = true
    ) {
        if (pkg == context.packageName || pkg == "com.android.systemui") return
        val isIme = isInputMethodPackage(context, pkg)
        if (isIme) return
        if (AirlockSessionEngine.isTransientSystemOverlayOrDialog(
                packageName = pkg,
                className = className,
                isFullScreen = isFullScreen,
                isInputMethod = false,
                ownPackageName = context.packageName
            )
        ) {
            return
        }

        val prevAppPkg = LightspeedAccessibilityService.lastAppPackage
        val launcherPkgs = getLauncherPackagesCached(context)
        if (launcherPkgs.contains(pkg)) {
            LightspeedAccessibilityService.lastAppPackage = null
            LightspeedAccessibilityService.lastAppUptimeMs = SystemClock.uptimeMillis()
            currentActivityClass = null
        } else {
            LightspeedAccessibilityService.lastAppPackage = pkg
            LightspeedAccessibilityService.lastAppUptimeMs = SystemClock.uptimeMillis()
        }
        if (LightspeedAccessibilityService.lastAppPackage != prevAppPkg) {
            LightspeedAccessibilityService.instance?.updateOverlaysVisibility()
        }
    }

    fun handleWindowStateChanged(service: LightspeedAccessibilityService, event: AccessibilityEvent) {
        val currentPkg = event.packageName?.toString()
        val pm = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
        val keyguardManager = service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val isLocked = keyguardManager?.isKeyguardLocked == true

        if (pm?.isInteractive == false) {
            service.isNotificationShadeActive = false
            cancelPendingWindowResolve()
            if (isLocked) {
                LightspeedConsciousAirlockOverlay.onScreenLocked()
            }
            return
        }

        val className = event.className?.toString() ?: ""
        val isSysUi = currentPkg != null && (currentPkg == "com.android.systemui" || currentPkg.contains("systemui"))
        val isExplicitRecents = className.contains("recents", ignoreCase = true) || className.contains("overview", ignoreCase = true)
        val isQuickstepClass = className.contains("quickstep", ignoreCase = true)
        service.isNotificationShadeActive = (isSysUi && !isLocked && !isExplicitRecents)

        service.updateOverlaysVisibility(isLocked, currentPkg)

        if (isLocked) {
            cancelPendingWindowResolve()
            LightspeedConsciousAirlockOverlay.onScreenLocked()
            LightspeedOrientationManager.evaluateContextGuardrails(service, true, currentPkg)
            LightspeedTelemetryHudOverlay.refreshState(service)
            return
        }

        // Short-circuit SystemUI Notification Shade / Quick Settings / Volume / PiP menu before service.windows IPC
        if (isSysUi && !isExplicitRecents) {
            LightspeedConsciousAirlockOverlay.onNotificationShadeEvent(isRecents = false)
            if (com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.isShowing) {
                com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.onWindowStateChanged(service)
            }
            return
        }

        // Short-circuit IME windows, Android resolver/system popups, and carrier/SIM/Class-0 dialogs before service.windows IPC
        if (!currentPkg.isNullOrEmpty() &&
            (currentPkg == service.packageName ||
                currentPkg == "android" ||
                isInputMethodPackage(service, currentPkg) ||
                AirlockSessionEngine.isTransientSystemOverlayOrDialog(
                    packageName = currentPkg,
                    className = className,
                    isFullScreen = event.isFullScreen,
                    isInputMethod = false,
                    ownPackageName = service.packageName
                ))
        ) {
            if (currentPkg == service.packageName && className.endsWith("Activity")) {
                if (event.isFullScreen) {
                    LightspeedOrientationManager.evaluateContextGuardrails(service, false, currentPkg)
                }
                LightspeedTelemetryHudOverlay.onForegroundPackageChanged(
                    service,
                    LightspeedAccessibilityService.lastAppPackage,
                    rawPkg = currentPkg
                )
            }
            if (com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.isShowing) {
                com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.onWindowStateChanged(service)
            }
            return
        }

        val isFullScreen = event.isFullScreen
        val isLauncher = LightspeedOrientationEngine.isLauncherPackage(service, currentPkg)
        if (isLauncher || isExplicitRecents || (isQuickstepClass && isFullScreen)) {
            LightspeedTelemetryHudOverlay.onForegroundPackageChanged(
                service,
                pkg = null,
                rawPkg = currentPkg ?: "com.android.systemui"
            )
            if (isLauncher && !service.isNotificationShadeActive) {
                LightspeedConsciousAirlockOverlay.onLauncherWindowEvent(
                    isFullScreen = isFullScreen,
                    fromNonFullscreenResolve = false,
                    originalEventPkg = currentPkg
                )
            }
            LightspeedConsciousAirlockOverlay.scheduleTransientDismiss(
                confirmedFullscreenExit = (isLauncher && isFullScreen) || isExplicitRecents,
                source = "pkg=$currentPkg cls=$className launcher=$isLauncher recents=$isExplicitRecents full=$isFullScreen"
            )
        }

        val isLikelyActivity = isFullScreen || isLauncher ||
            className.endsWith("Activity") || className.endsWith("Launcher") ||
            className.contains("Workspace") || className.contains("Launcher") || isQuickstepClass
        if (isLikelyActivity) {
            LightspeedOrientationManager.evaluateContextGuardrails(service, false, currentPkg)
        }

        if (!currentPkg.isNullOrEmpty()) {
            if (isFullScreen) {
                cancelPendingWindowResolve()
                processResolvedForeground(
                    service = service,
                    effectivePkg = currentPkg,
                    rawEventPkg = currentPkg,
                    className = className,
                    isFullScreen = true,
                    isOverlayEvent = false,
                    isLauncher = isLauncher,
                    isSysUi = isSysUi,
                    isRecents = isExplicitRecents,
                    isLikelyActivity = isLikelyActivity
                )
            } else {
                scheduleNonFullscreenResolve(
                    service = service,
                    eventPkg = currentPkg,
                    className = className,
                    isLauncher = isLauncher,
                    isSysUi = isSysUi,
                    isRecents = isExplicitRecents,
                    isLikelyActivity = isLikelyActivity
                )
            }
        }

        if (com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.isShowing) {
            com.sbf.lightspeed.system.bot.LightspeedBotRecorderOverlay.onWindowStateChanged(service)
        }
    }

    private fun cancelPendingWindowResolve() {
        pendingWindowResolveRunnable?.let { mainHandler.removeCallbacks(it) }
        pendingWindowResolveRunnable = null
    }

    private fun scheduleNonFullscreenResolve(
        service: LightspeedAccessibilityService,
        eventPkg: String,
        className: String,
        isLauncher: Boolean,
        isSysUi: Boolean,
        isRecents: Boolean,
        isLikelyActivity: Boolean
    ) {
        cancelPendingWindowResolve()
        val runnable = Runnable {
            pendingWindowResolveRunnable = null
            val pm = service.getSystemService(Context.POWER_SERVICE) as? PowerManager
            if (pm?.isInteractive == false) return@Runnable
            val km = service.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
            if (km?.isKeyguardLocked == true) return@Runnable
            if (service.isNotificationShadeActive) return@Runnable

            val inspection = com.sbf.lightspeed.system.bot.LightspeedBotScreenScanner.inspectTopAppWindow(service)
            val effectivePkg = when {
                !inspection.packageName.isNullOrBlank() -> inspection.packageName
                inspection.hasUnresolvedFullscreenTopApp ->
                    LightspeedAccessibilityService.lastAppPackage ?: eventPkg
                else -> eventPkg
            }
            val isOverlayEvent = !inspection.packageName.isNullOrBlank() && inspection.packageName != eventPkg
            val resolvedLauncher = LightspeedOrientationEngine.isLauncherPackage(service, effectivePkg)
            if (resolvedLauncher && !inspection.packageName.isNullOrBlank()) {
                LightspeedConsciousAirlockOverlay.onLauncherWindowEvent(
                    isFullScreen = false,
                    fromNonFullscreenResolve = true,
                    originalEventPkg = eventPkg
                )
            }
            processResolvedForeground(
                service = service,
                effectivePkg = effectivePkg,
                rawEventPkg = effectivePkg,
                className = className,
                isFullScreen = false,
                isOverlayEvent = isOverlayEvent,
                isLauncher = if (isOverlayEvent) resolvedLauncher else isLauncher,
                isSysUi = isSysUi,
                isRecents = isRecents,
                isLikelyActivity = isLikelyActivity
            )
        }
        pendingWindowResolveRunnable = runnable
        mainHandler.postDelayed(runnable, NON_FULLSCREEN_DEBOUNCE_MS)
    }

    private fun processResolvedForeground(
        service: LightspeedAccessibilityService,
        effectivePkg: String,
        rawEventPkg: String,
        className: String,
        isFullScreen: Boolean,
        isOverlayEvent: Boolean,
        isLauncher: Boolean,
        isSysUi: Boolean,
        isRecents: Boolean,
        isLikelyActivity: Boolean
    ) {
        trackForegroundPackage(service, effectivePkg, className = className, isFullScreen = isFullScreen)
        val fgPkg = LightspeedAccessibilityService.lastAppPackage
        val isNotSysOrLauncher = effectivePkg != service.packageName &&
            effectivePkg != "com.android.systemui" &&
            !isInputMethodPackage(service, effectivePkg) &&
            !getLauncherPackagesCached(service).contains(effectivePkg)
        if (isNotSysOrLauncher && (fgPkg == null || effectivePkg == fgPkg) && !isOverlayEvent && isRealComponentClass(className)) {
            currentActivityClass = className
        }
        LightspeedSmartPixelsOverlay.onForegroundPackageChanged(effectivePkg)
        LightspeedTelemetryHudOverlay.onForegroundPackageChanged(
            service,
            pkg = if (isLauncher || isRecents || isSysUi) null else fgPkg,
            rawPkg = if (isRecents && isSysUi) "com.android.systemui:recents" else rawEventPkg
        )
        val allowAirlockCheck = isFullScreen || (isLikelyActivity && isRealComponentClass(className))
        if (!isLauncher && !isSysUi && !isRecents && !isOverlayEvent &&
            isNotSysOrLauncher && allowAirlockCheck && effectivePkg == fgPkg
        ) {
            LightspeedConsciousAirlockOverlay.cancelTransientDismiss(effectivePkg)
            LightspeedConsciousAirlockOverlay.checkAndShowAirlock(
                service = service,
                packageName = effectivePkg,
                className = className,
                isFullScreen = isFullScreen,
                isOverlayEvent = isOverlayEvent
            )
        } else if (!isOverlayEvent && isNotSysOrLauncher && effectivePkg == fgPkg) {
            LightspeedConsciousAirlockOverlay.noteForegroundApp(
                context = service,
                packageName = effectivePkg,
                className = className,
                isFullScreen = isFullScreen
            )
        }
        com.sbf.lightspeed.system.bot.LightspeedBotTrackpadOverlay.refreshMacroButtonsState()
    }
}
