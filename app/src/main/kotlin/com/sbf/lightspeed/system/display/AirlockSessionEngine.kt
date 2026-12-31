package com.sbf.lightspeed.system.display

/**
 * Pure-Kotlin state machine and helper engine for Astrogation Airlock.
 *
 * Isolates foreground transition tracking, transient system/carrier/SIM popup
 * filtering, notification-shade / fullscreen-exit false-trigger suppression,
 * rolling 24-hour open counting, and 5-bar tally layout math so every real-world
 * edge case is deterministic and unit-testable on the JVM.
 */
class AirlockSessionEngine {

    enum class Decision {
        SHOW,
        SKIP_NOT_INTERACTIVE,
        SKIP_TRANSIENT_OVERLAY,
        SKIP_NOT_GATED,
        SKIP_ABORT_COOLDOWN,
        SKIP_RETRIGGER_COOLDOWN,
        SKIP_CONTINUOUS_SESSION,
        SKIP_SAME_FOREGROUND_APP,
        SKIP_WITHIN_GRACE
    }

    data class EvaluationResult(
        val decision: Decision,
        val shouldPersistGrace: Boolean = false,
        val shouldClearPersistedGrace: Boolean = false,
        val shouldCancelTransientDismiss: Boolean = false,
        val refreshedGraceMs: Long? = null
    )

    data class UsageOpenEvent(
        val packageName: String,
        val kind: EventKind,
        val timestampMs: Long,
        val className: String = ""
    ) {
        enum class EventKind {
            ACTIVITY_RESUMED,
            SESSION_BOUNDARY // screen off, keyguard shown, device shutdown
        }
    }

    data class TallySpec(
        val totalCount: Int,
        val fullGroupsOfFive: Int,
        val remainderStrokes: Int,
        val overflowCount: Int
    )

    private val sessionGraceMap = HashMap<String, Long>()

    var activeForegroundApp: String? = null
        private set

    var activeAuthorizedSessionPkg: String? = null
        private set

    var abortCooldownPackage: String? = null
        private set

    var abortCooldownTimestamp: Long = 0L
        private set

    var lastShownTargetPkg: String? = null
        private set

    var lastShownElapsedMs: Long = 0L
        private set

    var isNotificationShadeActive: Boolean = false
        private set

    var lastShadeEventElapsedMs: Long = 0L
        private set

    private var preShadeAuthorizedPkg: String? = null

    fun reset() {
        sessionGraceMap.clear()
        activeForegroundApp = null
        activeAuthorizedSessionPkg = null
        abortCooldownPackage = null
        abortCooldownTimestamp = 0L
        lastShownTargetPkg = null
        lastShownElapsedMs = 0L
        isNotificationShadeActive = false
        lastShadeEventElapsedMs = 0L
        preShadeAuthorizedPkg = null
    }

    /**
     * Marks screen lock / keyguard active: stamps the exiting session's grace timestamp so
     * unlocking within the user's configured grace period (e.g. locking briefly during a 10+ min
     * game/video session) honors grace cleanly, while unlocking after grace expires re-gates.
     * Returns the package whose grace timestamp was stamped (if any) so callers can persist it.
     */
    fun onScreenLocked(nowMs: Long): String? {
        val stampedPkg = activeAuthorizedSessionPkg
        stampGraceBeforeEndingSession(nowMs)
        isNotificationShadeActive = false
        preShadeAuthorizedPkg = null
        activeAuthorizedSessionPkg = null
        activeForegroundApp = null
        return stampedPkg
    }

    /**
     * Called when SystemUI notification shade / quick settings / volume panel appears.
     * Never clears [activeAuthorizedSessionPkg] or [activeForegroundApp].
     */
    fun onNotificationShadeEvent(nowMs: Long, isRecents: Boolean) {
        if (!isRecents) {
            if (!isNotificationShadeActive && activeAuthorizedSessionPkg != null) {
                preShadeAuthorizedPkg = activeAuthorizedSessionPkg
            }
            isNotificationShadeActive = true
            lastShadeEventElapsedMs = nowMs
        }
    }

    /**
     * Called on ACTION_CLOSE_SYSTEM_DIALOGS (homekey / recentapps / fs_gesture / overview).
     */
    fun onSystemHomeOrRecentsPressed(clearSession: Boolean, nowMs: Long) {
        val withinShadeWindow = isNotificationShadeActive ||
            (lastShadeEventElapsedMs > 0L && (nowMs - lastShadeEventElapsedMs) < SHADE_TRANSITION_GUARD_MS)
        if (clearSession) {
            isNotificationShadeActive = false
            preShadeAuthorizedPkg = null
            stampGraceBeforeEndingSession(nowMs)
            activeAuthorizedSessionPkg = null
            activeForegroundApp = null
            abortCooldownPackage = null
            abortCooldownTimestamp = 0L
            lastShownTargetPkg = null
            lastShownElapsedMs = 0L
        } else if (!withinShadeWindow) {
            isNotificationShadeActive = false
        }
    }

    /**
     * Called when a Launcher window event is observed.
     * Suppresses spurious launcher glimpses that occur while the notification shade is
     * active/settling or during a non-fullscreen window resolve (e.g. YouTube exiting
     * fullscreen landscape -> portrait while its window momentarily has no root).
     */
    fun onLauncherWindowEvent(
        isFullScreen: Boolean,
        fromNonFullscreenResolve: Boolean,
        originalEventPkg: String?,
        nowMs: Long
    ) {
        val withinShadeWindow = isNotificationShadeActive ||
            (lastShadeEventElapsedMs > 0L && (nowMs - lastShadeEventElapsedMs) < SHADE_TRANSITION_GUARD_MS)
        if (withinShadeWindow) {
            return
        }
        if (fromNonFullscreenResolve) {
            // A non-fullscreen event originating from the currently active/authorized app
            // (e.g. fullscreen exit, rotation, player controls) must never be misinterpreted
            // as the user returning to the Home launcher.
            if (originalEventPkg != null &&
                (originalEventPkg == activeAuthorizedSessionPkg || originalEventPkg == activeForegroundApp)
            ) {
                return
            }
            return
        }
        if (isFullScreen) {
            preShadeAuthorizedPkg = null
            stampGraceBeforeEndingSession(nowMs)
            activeAuthorizedSessionPkg = null
            activeForegroundApp = null
            // User has cleanly returned to Home/Launcher; clear abort/retrigger cooldowns so
            // immediately reopening an aborted app cannot bypass Airlock.
            abortCooldownPackage = null
            abortCooldownTimestamp = 0L
            lastShownTargetPkg = null
            lastShownElapsedMs = 0L
        }
    }

    /**
     * Notes that a real (non-transient) non-gated user app became the foreground app.
     */
    fun noteRealForegroundApp(
        packageName: String?,
        className: String = "",
        isFullScreen: Boolean = true,
        isInputMethod: Boolean = false,
        ownPackageName: String = "",
        nowMs: Long = 0L,
        isGated: Boolean = false
    ) {
        if (packageName.isNullOrBlank()) return
        if (isTransientSystemOverlayOrDialog(packageName, className, isFullScreen, isInputMethod, ownPackageName)) {
            return
        }
        isNotificationShadeActive = false
        if (packageName != preShadeAuthorizedPkg) {
            preShadeAuthorizedPkg = null
        }
        if (packageName != lastShownTargetPkg) {
            lastShownTargetPkg = null
            lastShownElapsedMs = 0L
        }
        if (packageName != abortCooldownPackage) {
            abortCooldownPackage = null
            abortCooldownTimestamp = 0L
        }
        if (activeAuthorizedSessionPkg != null && packageName != activeAuthorizedSessionPkg) {
            if (nowMs > 0L) {
                stampGraceBeforeEndingSession(nowMs)
            }
            activeAuthorizedSessionPkg = null
        }
        // Never pre-mark a gated app as the active foreground app from a non-evaluated
        // window event (e.g. a non-fullscreen FrameLayout/container event arriving right
        // before LaunchActivity). Otherwise evaluateAppEvent() would treat the real launch
        // as SKIP_SAME_FOREGROUND_APP and bypass Airlock.
        if (isGated && activeForegroundApp != packageName) {
            return
        }
        activeForegroundApp = packageName
    }

    fun onOverlayShown(packageName: String, nowMs: Long) {
        lastShownTargetPkg = packageName
        lastShownElapsedMs = nowMs
    }

    fun onProceed(packageName: String, nowMs: Long) {
        isNotificationShadeActive = false
        preShadeAuthorizedPkg = null
        activeAuthorizedSessionPkg = packageName
        activeForegroundApp = packageName
        sessionGraceMap[packageName] = nowMs
        lastShownTargetPkg = null
        lastShownElapsedMs = 0L
    }

    fun onAbort(packageName: String, nowMs: Long) {
        isNotificationShadeActive = false
        preShadeAuthorizedPkg = null
        if (activeAuthorizedSessionPkg == packageName) {
            activeAuthorizedSessionPkg = null
        }
        if (activeForegroundApp == packageName) {
            activeForegroundApp = null
        }
        sessionGraceMap.remove(packageName)
        abortCooldownPackage = packageName
        abortCooldownTimestamp = nowMs
        lastShownTargetPkg = packageName
        lastShownElapsedMs = nowMs
    }

    fun getGraceTimestamp(packageName: String): Long? = sessionGraceMap[packageName]

    /**
     * Core decision function evaluated whenever a window state change resolves to [packageName].
     */
    fun evaluateAppEvent(
        packageName: String,
        className: String,
        isFullScreen: Boolean,
        isOverlayEvent: Boolean,
        isGated: Boolean,
        isInteractiveAndUnlocked: Boolean,
        nowMs: Long,
        persistedGraceMs: Long = -1L,
        isInputMethod: Boolean = false,
        ownPackageName: String = "",
        gracePeriodMs: Long = GRACE_PERIOD_MS,
        bypassCustomTabs: Boolean = false,
        bypassPwas: Boolean = false,
        bypassChatBubbles: Boolean = false
    ): EvaluationResult {
        if (!isInteractiveAndUnlocked) {
            return EvaluationResult(Decision.SKIP_NOT_INTERACTIVE)
        }
        if (isTransientSystemOverlayOrDialog(packageName, className, isFullScreen, isInputMethod, ownPackageName)) {
            return EvaluationResult(Decision.SKIP_TRANSIENT_OVERLAY)
        }

        // Shade is no longer covering the screen once a real app window reports focus.
        val returningFromShade = isNotificationShadeActive ||
            (lastShadeEventElapsedMs > 0L && (nowMs - lastShadeEventElapsedMs) < SHADE_TRANSITION_GUARD_MS)
        isNotificationShadeActive = false

        val isBypassedBrowserSurface = isGated &&
            com.sbf.lightspeed.system.BrowserSurfaceClassifier.shouldBypassAirlock(
                packageName = packageName,
                className = className,
                bypassCustomTabs = bypassCustomTabs,
                bypassPwas = bypassPwas
            )
        val isBypassedChatBubble = isGated &&
            com.sbf.lightspeed.system.ChatBubbleSurfaceClassifier.shouldBypassAirlock(
                packageName = packageName,
                className = className,
                isFullScreen = isFullScreen,
                bypassChatBubbles = bypassChatBubbles
            )

        if (isBypassedBrowserSurface || isBypassedChatBubble) {
            // Do not mark the parent browser package as activeForegroundApp / authorized session:
            // if the user taps "Open in Browser" from inside a Custom Tab, ChromeTabbedActivity
            // must still hit Airlock cleanly instead of slipping past via SKIP_SAME_FOREGROUND_APP.
            if (activeAuthorizedSessionPkg != null && activeAuthorizedSessionPkg != packageName) {
                if (nowMs > 0L) stampGraceBeforeEndingSession(nowMs)
                activeAuthorizedSessionPkg = null
                activeForegroundApp = null
            }
            return EvaluationResult(Decision.SKIP_NOT_GATED)
        }

        if (!isGated) {
            if (!isOverlayEvent) {
                noteRealForegroundApp(
                    packageName = packageName,
                    className = className,
                    isFullScreen = isFullScreen,
                    isInputMethod = isInputMethod,
                    ownPackageName = ownPackageName,
                    nowMs = nowMs
                )
            }
            return EvaluationResult(Decision.SKIP_NOT_GATED)
        }

        if (packageName == abortCooldownPackage && (nowMs - abortCooldownTimestamp) < ABORT_COOLDOWN_MS) {
            return EvaluationResult(Decision.SKIP_ABORT_COOLDOWN)
        }
        if (packageName == lastShownTargetPkg && (nowMs - lastShownElapsedMs) < RETRIGGER_COOLDOWN_MS) {
            return EvaluationResult(
                decision = Decision.SKIP_RETRIGGER_COOLDOWN,
                shouldCancelTransientDismiss = true
            )
        }

        // 1. Continuous authorized session: user never left this gated app (e.g. exiting YouTube
        // fullscreen after 15+ minutes, dismissing notification shade, or closing a SIM popup).
        if (activeAuthorizedSessionPkg == packageName ||
            (returningFromShade && preShadeAuthorizedPkg == packageName)
        ) {
            preShadeAuthorizedPkg = null
            activeAuthorizedSessionPkg = packageName
            activeForegroundApp = packageName
            sessionGraceMap[packageName] = nowMs
            val shouldPersist = persistedGraceMs < 0L || (nowMs - persistedGraceMs) >= GRACE_PERSIST_INTERVAL_MS
            return EvaluationResult(
                decision = Decision.SKIP_CONTINUOUS_SESSION,
                shouldPersistGrace = shouldPersist,
                shouldCancelTransientDismiss = true,
                refreshedGraceMs = nowMs
            )
        }
        preShadeAuthorizedPkg = null

        // 2. Same foreground app continuing without an intervening exit (e.g. orientation change,
        // fullscreen exit, or service reconnect while user is already inside the app).
        if (activeForegroundApp == packageName) {
            activeAuthorizedSessionPkg = packageName
            sessionGraceMap[packageName] = nowMs
            val shouldPersist = persistedGraceMs < 0L || (nowMs - persistedGraceMs) >= GRACE_PERSIST_INTERVAL_MS
            return EvaluationResult(
                decision = Decision.SKIP_SAME_FOREGROUND_APP,
                shouldPersistGrace = shouldPersist,
                shouldCancelTransientDismiss = true,
                refreshedGraceMs = nowMs
            )
        }

        // 3. Fresh transition into gated app: check configurable grace window.
        val effectiveGraceMs = gracePeriodMs.coerceAtLeast(0L)
        val lastAllowed = sessionGraceMap[packageName] ?: persistedGraceMs
        if (lastAllowed > nowMs) {
            // Device rebooted (elapsedRealtime reset): clear stale persisted grace timestamp.
            // Do not set activeForegroundApp until the user actually Proceeds; if the
            // debounced show() is cancelled or aborted, the next event must still fire Airlock.
            sessionGraceMap.remove(packageName)
            if (activeAuthorizedSessionPkg != null && activeAuthorizedSessionPkg != packageName) {
                stampGraceBeforeEndingSession(nowMs)
                activeAuthorizedSessionPkg = null
            }
            return EvaluationResult(
                decision = Decision.SHOW,
                shouldClearPersistedGrace = true
            )
        }
        if (lastAllowed >= 0L && (nowMs - lastAllowed) < effectiveGraceMs) {
            activeAuthorizedSessionPkg = packageName
            activeForegroundApp = packageName
            sessionGraceMap[packageName] = nowMs
            val shouldPersist = persistedGraceMs < 0L || (nowMs - persistedGraceMs) >= GRACE_PERSIST_INTERVAL_MS
            return EvaluationResult(
                decision = Decision.SKIP_WITHIN_GRACE,
                shouldPersistGrace = shouldPersist,
                shouldCancelTransientDismiss = true,
                refreshedGraceMs = nowMs
            )
        }

        // 4. Genuine fresh launch outside grace window: intercept with Airlock.
        // Keep activeForegroundApp untouched until onProceed() so a cancelled debounce
        // or notification-launch window race can never bypass Airlock via SKIP_SAME_FOREGROUND_APP.
        if (activeAuthorizedSessionPkg != null && activeAuthorizedSessionPkg != packageName) {
            stampGraceBeforeEndingSession(nowMs)
            activeAuthorizedSessionPkg = null
        }
        return EvaluationResult(Decision.SHOW)
    }

    private fun stampGraceBeforeEndingSession(nowMs: Long) {
        val currentAuth = activeAuthorizedSessionPkg ?: return
        if (nowMs > 0L) {
            sessionGraceMap[currentAuth] = nowMs
        }
    }

    companion object {
        const val GRACE_PERIOD_MS = 10 * 60 * 1000L
        const val GRACE_PERSIST_INTERVAL_MS = 15_000L
        const val ABORT_COOLDOWN_MS = 1_200L
        const val RETRIGGER_COOLDOWN_MS = 1_500L
        const val SHADE_TRANSITION_GUARD_MS = 2_000L
        const val ROLLING_WINDOW_24H_MS = 24L * 60L * 60L * 1000L

        private val TRANSIENT_EXACT_PACKAGES = setOf(
            "android",
            "com.android.systemui",
            "com.transsion.systemui",
            "com.infinix.systemui",
            "com.tecno.systemui",
            "com.itel.systemui",
            // SIM Toolkit / Carrier / Flash SMS / Telephony dialogs
            "com.android.stk",
            "com.android.stk2",
            "com.mediatek.stk",
            "com.qualcomm.qti.stk",
            "com.samsung.android.stk",
            "com.sec.android.app.stk",
            "com.transsion.stk",
            "com.itel.stk",
            "com.infinix.stk",
            "com.android.phone",
            "com.android.server.telecom",
            "com.android.cellbroadcastreceiver",
            "com.google.android.cellbroadcastreceiver",
            "com.android.cellbroadcastservice",
            "com.samsung.android.app.telephonyui",
            "com.mediatek.telephony",
            // Permission / VPN / Package Installer / Biometric / Sharesheet / System dialogs
            "com.android.intentresolver",
            "com.android.permissioncontroller",
            "com.google.android.permissioncontroller",
            "com.android.packageinstaller",
            "com.google.android.packageinstaller",
            "com.android.vpndialogs",
            "com.samsung.android.biometrics.app.setting",
            // OEM transient panels, game boosters, screenshot, clipboard toasts, edge lighting, AOD
            "com.samsung.android.game.gametools",
            "com.samsung.android.app.smartcapture",
            "com.samsung.android.app.cocktailbarservice",
            "com.samsung.android.app.edgelighting",
            "com.samsung.android.app.aodservice",
            "com.samsung.android.content.clipboard",
            "com.samsung.android.app.clipboardedge",
            "com.samsung.android.honeyboard",
            "com.android.shell",
            "com.transsion.smartpanel",
            "com.transsion.gamemode",
            "com.transsion.aod",
            "com.transsion.microintelligence",
            "com.transsion.controlcenter",
            "com.transsion.magicshow",
            "com.transsion.os.power",
            "com.mediatek.batterywarning"
        )

        private val TRANSIENT_POPUP_CLASS_TOKENS = listOf(
            "classzero",
            "flashsms",
            "stkdialog",
            "stkinput",
            "stkmenu",
            "stkapp",
            "simdialog",
            "ussd",
            "cellbroadcast",
            "cbdialog",
            "carrierdialog"
        )

        private val NON_FULLSCREEN_DIALOG_CLASS_TOKENS = listOf(
            "alertdialog",
            "dialog",
            "popup",
            "toast",
            "semtoast",
            "snackbar",
            "clipboard",
            "tooltip",
            "actionmode",
            "bottomsheet",
            "floatingwindow",
            "grantpermissions",
            "permission",
            "chooser",
            "resolver",
            "biometric",
            "volume",
            "screenshot",
            "autofill",
            "credential",
            "passkey",
            "signin",
            "intentresolver"
        )

        /**
         * Returns true if the given window event belongs to a transient system/carrier/SIM/
         * permission/OEM overlay or dialog that should never break an active app session or
         * trigger a fresh Airlock intercept upon dismissal.
         */
        fun isTransientSystemOverlayOrDialog(
            packageName: String?,
            className: String = "",
            isFullScreen: Boolean = true,
            isInputMethod: Boolean = false,
            ownPackageName: String = ""
        ): Boolean {
            if (packageName.isNullOrBlank()) return true
            if (isInputMethod) return true
            if (ownPackageName.isNotBlank() && packageName == ownPackageName) return true

            val pkgLower = packageName.lowercase()
            if (pkgLower == "com.sbf.lightspeed" || pkgLower == "com.sbf.lightspeed.nightly") return true
            if (pkgLower.contains("systemui")) return true
            if (pkgLower in TRANSIENT_EXACT_PACKAGES) return true
            if (pkgLower.endsWith(".stk") || pkgLower.endsWith(".stk2") || pkgLower.contains(".stk.")) return true

            val clsLower = className.lowercase()
            if (clsLower.isNotEmpty()) {
                // Carrier / SIM / Class 0 flash SMS dialogs can report isFullScreen = true
                // even when hosted inside com.android.mms or OEM messaging/phone packages.
                if (TRANSIENT_POPUP_CLASS_TOKENS.any { clsLower.contains(it) }) {
                    return true
                }
                if (!isFullScreen && (
                        clsLower.startsWith("android.widget.") ||
                            clsLower.startsWith("android.view.") ||
                            NON_FULLSCREEN_DIALOG_CLASS_TOKENS.any { clsLower.contains(it) }
                    )
                ) {
                    return true
                }
            }

            return false
        }

        /**
         * Counts distinct opens of [targetPkg] within `[windowStartMs, windowEndMs]` from
         * chronological usage events. Multiple consecutive ACTIVITY_RESUMED events for the
         * same package (e.g. rotating, exiting fullscreen, switching internal screens, or
         * dismissing a transient SIM/SystemUI/sharesheet/GMS/autofill popup) count as a single open.
         *
         * When [sessionMergeWindowMs] > 0, leaving [targetPkg] and returning within
         * [sessionMergeWindowMs] merges into the ongoing session instead of counting a new open.
         */
        fun countRollingOpens(
            events: List<UsageOpenEvent>,
            targetPkg: String,
            windowStartMs: Long,
            windowEndMs: Long,
            ownPackageName: String = "",
            sessionMergeWindowMs: Long = 0L
        ): Int {
            if (targetPkg.isBlank() || windowEndMs <= windowStartMs) return 0
            val mergeWindow = sessionMergeWindowMs.coerceAtLeast(0L)
            var opens = 0
            var currentRealApp: String? = null
            var lastTargetExitMs = -1L
            for (evt in events) {
                if (evt.timestampMs < windowStartMs || evt.timestampMs > windowEndMs) continue
                when (evt.kind) {
                    UsageOpenEvent.EventKind.SESSION_BOUNDARY -> {
                        if (currentRealApp == targetPkg) {
                            lastTargetExitMs = evt.timestampMs
                        }
                        currentRealApp = null
                    }
                    UsageOpenEvent.EventKind.ACTIVITY_RESUMED -> {
                        val pkg = evt.packageName
                        if (isTransientSystemOverlayOrDialog(
                                packageName = pkg,
                                className = evt.className,
                                isFullScreen = false,
                                ownPackageName = ownPackageName
                            )
                        ) {
                            continue
                        }
                        if (pkg == targetPkg) {
                            if (currentRealApp != targetPkg) {
                                val withinMergeWindow = mergeWindow > 0L &&
                                    lastTargetExitMs >= 0L &&
                                    (evt.timestampMs - lastTargetExitMs) < mergeWindow
                                if (!withinMergeWindow) {
                                    opens++
                                }
                                currentRealApp = targetPkg
                            }
                        } else {
                            if (currentRealApp == targetPkg) {
                                lastTargetExitMs = evt.timestampMs
                            }
                            currentRealApp = pkg
                        }
                    }
                }
            }
            return opens
        }

        /**
         * Counts distinct opens for every non-transient app within `[windowStartMs, windowEndMs]`
         * in a single pass (used by SAF Sync to export per-device open counts for multi-device
         * Airlock claw-tally aggregation).
         *
         * When [sessionMergeWindowMs] > 0, returning to an app within [sessionMergeWindowMs] of
         * leaving it merges into the same session instead of inflating the tally count.
         */
        fun countAllRollingOpens(
            events: List<UsageOpenEvent>,
            windowStartMs: Long,
            windowEndMs: Long,
            ownPackageName: String = "",
            sessionMergeWindowMs: Long = 0L
        ): Map<String, Int> {
            if (windowEndMs <= windowStartMs) return emptyMap()
            val mergeWindow = sessionMergeWindowMs.coerceAtLeast(0L)
            val counts = LinkedHashMap<String, Int>()
            val lastExitByPkg = HashMap<String, Long>()
            var currentRealApp: String? = null
            for (evt in events) {
                if (evt.timestampMs < windowStartMs || evt.timestampMs > windowEndMs) continue
                when (evt.kind) {
                    UsageOpenEvent.EventKind.SESSION_BOUNDARY -> {
                        currentRealApp?.let { lastExitByPkg[it] = evt.timestampMs }
                        currentRealApp = null
                    }
                    UsageOpenEvent.EventKind.ACTIVITY_RESUMED -> {
                        val pkg = evt.packageName
                        if (isTransientSystemOverlayOrDialog(
                                packageName = pkg,
                                className = evt.className,
                                isFullScreen = false,
                                ownPackageName = ownPackageName
                            )
                        ) {
                            continue
                        }
                        if (currentRealApp != pkg) {
                            currentRealApp?.let { lastExitByPkg[it] = evt.timestampMs }
                            val lastExit = lastExitByPkg[pkg]
                            val withinMergeWindow = mergeWindow > 0L &&
                                lastExit != null &&
                                (evt.timestampMs - lastExit) < mergeWindow
                            if (!withinMergeWindow) {
                                counts[pkg] = (counts[pkg] ?: 0) + 1
                            }
                            currentRealApp = pkg
                        }
                    }
                }
            }
            return counts
        }

        /**
         * Prunes timestamps older than [windowMs] before [nowMs] and optionally appends [nowMs].
         */
        fun pruneLocalOpenTimestamps(
            timestamps: List<Long>,
            nowMs: Long,
            windowMs: Long = ROLLING_WINDOW_24H_MS,
            recordNow: Boolean = false
        ): List<Long> {
            val cutoff = (nowMs - windowMs).coerceAtLeast(0L)
            val kept = timestamps.filter { it in cutoff..nowMs }.toMutableList()
            if (recordNow) {
                kept.add(nowMs)
            }
            return kept
        }

        /**
         * Splits an open count into classic 5-bar tally groups (four vertical bars crossed
         * by a 5th diagonal slash) plus any remainder strokes (0..4). Caps visual strokes at
         * [maxVisualMarks] so extreme counts never break card layout.
         */
        fun computeTallySpec(count: Int, maxVisualMarks: Int = 50): TallySpec {
            val safeCount = count.coerceAtLeast(0)
            val clamped = safeCount.coerceAtMost(maxVisualMarks.coerceAtLeast(5))
            val overflow = (safeCount - clamped).coerceAtLeast(0)
            return TallySpec(
                totalCount = safeCount,
                fullGroupsOfFive = clamped / 5,
                remainderStrokes = clamped % 5,
                overflowCount = overflow
            )
        }

        data class ClawClusterPlacement(
            val clusterIndex: Int,
            val isLeftFlank: Boolean,
            val rowOnFlank: Int,
            val marksInCluster: Int, // 1..5 (5 means 4 parallel gouges + 5th cross-slash)
            val containsNewestMark: Boolean
        )

        /**
         * Maps an open count into alternating left/right flank claw-tally clusters
         * starting at top-left (cluster 0) and top-right (cluster 1) beside the Airlock
         * title, then stepping down both margins.
         */
        fun buildClawClusters(count: Int, maxVisualMarks: Int = 50): List<ClawClusterPlacement> {
            val spec = computeTallySpec(count, maxVisualMarks)
            val totalClusters = spec.fullGroupsOfFive + if (spec.remainderStrokes > 0) 1 else 0
            if (totalClusters == 0) return emptyList()
            val out = ArrayList<ClawClusterPlacement>(totalClusters)
            for (i in 0 until totalClusters) {
                val marks = if (i < spec.fullGroupsOfFive) 5 else spec.remainderStrokes
                out.add(
                    ClawClusterPlacement(
                        clusterIndex = i,
                        isLeftFlank = (i % 2 == 0),
                        rowOnFlank = i / 2,
                        marksInCluster = marks,
                        containsNewestMark = (i == totalClusters - 1)
                    )
                )
            }
            return out
        }
    }
}
