package com.sbf.lightspeed.settings

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.BuildConfig
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedInfinityManager
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import com.sbf.lightspeed.ui.theme.LightspeedTokens

/** Provides a callback into nested Settings sections so manual "What's New" morphs the full Central Command window. */
val LocalOpenWhatsNew = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Nightly-only callback to preview the full Post-Update What's New -> Engine Warm-Up Gate flow on demand. */
val LocalTestWarmupGate = staticCompositionLocalOf<(() -> Unit)?> { null }

/** Nightly-only callback to replay the Arm Lightspeed Core setup gate in a simulated, side-effect-free preview. */
val LocalTestCoreSetupGate = staticCompositionLocalOf<(() -> Unit)?> { null }

internal fun openExternalUrl(context: Context, url: String) {
    try {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    } catch (_: Exception) {
        try {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            clipboard?.setPrimaryClip(ClipData.newPlainText("Lightspeed Link", url))
            Toast.makeText(context, lsString(R.string.about_no_browser), Toast.LENGTH_SHORT).show()
        } catch (_: Exception) {
            Toast.makeText(context, lsString(R.string.wn_unable_browser), Toast.LENGTH_SHORT).show()
        }
    }
}

enum class CentralCommandLaunchGate {
    NONE,
    FRESH_INSTALL,
    VERSION_UPDATE,
    BUILD_REFRESH
}

data class LaunchGateDecision(
    val gate: CentralCommandLaunchGate,
    val showWelcome: Boolean
)

/**
 * Evaluates initial launch gates (fresh install / post-update What's New + Engine Warm-Up)
 * and periodic 7d/30d supporter milestones inside Central Command.
 */
object SupporterReminderController {
    private const val DAY_MS = 24L * 60L * 60L * 1000L

    private fun readPackageLastUpdateTime(context: Context): Long = try {
        @Suppress("DEPRECATION")
        context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
    } catch (_: Exception) {
        0L
    }

    /**
     * Checks whether this open of Central Command is a fresh install, version upgrade, or
     * same-version APK reinstall/update, immediately marking the current build (and one-time
     * v1.4.0 Welcome Aboard gate) as seen.
     */
    fun consumeInitialLaunchGate(context: Context): LaunchGateDecision {
        val prefs = context.defaultPrefs()
        val now = System.currentTimeMillis()
        val currentVersion = BuildConfig.VERSION_CODE
        val currentInstallTime = readPackageLastUpdateTime(context)
        val firstUseMs = prefs.getLong(LightspeedPreferences.KEY_SUPPORTER_FIRST_USE_MS, 0L)
        val lastSeenVersion = prefs.getInt(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_VERSION, 0)
        val lastSeenInstallTime = prefs.getLong(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_INSTALL_TIME, 0L)
        val welcomeSeen = prefs.getBoolean(LightspeedPreferences.KEY_WELCOME_V140_SEEN, false)

        if (firstUseMs <= 0L || lastSeenVersion <= 0) {
            prefs.edit()
                .putLong(LightspeedPreferences.KEY_SUPPORTER_FIRST_USE_MS, if (firstUseMs > 0L) firstUseMs else now)
                .putInt(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_VERSION, currentVersion)
                .putLong(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_INSTALL_TIME, currentInstallTime)
                .putBoolean(LightspeedPreferences.KEY_WELCOME_V140_SEEN, true)
                .apply()
            CentralCommandWarmupCoordinator.markCold()
            return LaunchGateDecision(CentralCommandLaunchGate.FRESH_INSTALL, showWelcome = true)
        }

        if (lastSeenVersion < currentVersion) {
            prefs.edit()
                .putInt(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_VERSION, currentVersion)
                .putLong(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_INSTALL_TIME, currentInstallTime)
                .putBoolean(LightspeedPreferences.KEY_WELCOME_V140_SEEN, true)
                .apply()
            CentralCommandWarmupCoordinator.markCold()
            return LaunchGateDecision(
                gate = CentralCommandLaunchGate.VERSION_UPDATE,
                showWelcome = !welcomeSeen
            )
        }

        if (currentInstallTime > 0L && lastSeenInstallTime != currentInstallTime) {
            prefs.edit()
                .putLong(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_INSTALL_TIME, currentInstallTime)
                .apply()
            CentralCommandWarmupCoordinator.markCold()
            return LaunchGateDecision(CentralCommandLaunchGate.BUILD_REFRESH, showWelcome = false)
        }

        return LaunchGateDecision(CentralCommandLaunchGate.NONE, showWelcome = false)
    }

    fun checkAndConsumeReminderReason(context: Context): String? {
        val prefs = context.defaultPrefs()
        if (prefs.getBoolean(LightspeedPreferences.KEY_SUPPORTER_REMINDER_OPT_OUT, false)) {
            return null
        }
        val now = System.currentTimeMillis()
        val currentVersion = BuildConfig.VERSION_CODE
        val firstUseMs = prefs.getLong(LightspeedPreferences.KEY_SUPPORTER_FIRST_USE_MS, 0L)
        val lastSeenVersion = prefs.getInt(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_VERSION, 0)

        if (firstUseMs <= 0L || lastSeenVersion <= 0) {
            prefs.edit()
                .putLong(LightspeedPreferences.KEY_SUPPORTER_FIRST_USE_MS, if (firstUseMs > 0L) firstUseMs else now)
                .putInt(LightspeedPreferences.KEY_SUPPORTER_LAST_SEEN_VERSION, currentVersion)
                .apply()
            return null
        }

        if (LightspeedInfinityManager.isUnlocked(context)) return null

        val elapsedDays = (now - firstUseMs) / DAY_MS
        val shown30d = prefs.getBoolean(LightspeedPreferences.KEY_SUPPORTER_SHOWN_30D, false)
        val shown7d = prefs.getBoolean(LightspeedPreferences.KEY_SUPPORTER_SHOWN_7D, false)

        if (elapsedDays >= 7L && !shown7d) {
            prefs.edit()
                .putBoolean(LightspeedPreferences.KEY_SUPPORTER_SHOWN_7D, true)
                .apply()
            return lsString(R.string.wn_milestone_7d)
        }
        if (elapsedDays >= 30L && shown7d && !shown30d) {
            prefs.edit()
                .putBoolean(LightspeedPreferences.KEY_SUPPORTER_SHOWN_30D, true)
                .apply()
            return lsString(R.string.wn_milestone_30d)
        }
        return null
    }
}

/**
 * Classy full-window Central Command morph panel shown when the user manually opens
 * "What's New >" in About or taps the footer version badge.
 */
@Composable
fun CentralCommandWhatsNewMorphPanel(
    context: Context,
    startOnWelcome: Boolean = false,
    isFreshInstallGate: Boolean = false,
    onDismiss: () -> Unit,
    onOpenInfinityUnlock: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val unlockEpoch by LightspeedInfinityManager.unlockEpoch.collectAsState()
    val isUnlocked = remember(unlockEpoch) { LightspeedInfinityManager.isUnlocked(context) }
    var showingWelcomePage by remember(startOnWelcome) { mutableStateOf(startOnWelcome) }
    var lastWelcomeBackPressMs by remember { mutableLongStateOf(0L) }

    if (LocalOnBackPressedDispatcherOwner.current != null) {
        BackHandler {
            when {
                !showingWelcomePage && startOnWelcome -> showingWelcomePage = true
                showingWelcomePage -> {
                    val now = System.currentTimeMillis()
                    if (now - lastWelcomeBackPressMs <= 3000L) {
                        onDismiss()
                    } else {
                        lastWelcomeBackPressMs = now
                        Toast.makeText(
                            context,
                            lsString(R.string.wn_welcome_back_toast),
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }
                else -> onDismiss()
            }
        }
    }

    AnimatedContent(
        targetState = showingWelcomePage,
        transitionSpec = {
            fadeIn(animationSpec = tween(durationMillis = 160)) togetherWith
                fadeOut(animationSpec = tween(durationMillis = 120))
        },
        label = "welcome_whats_new_morph"
    ) { isWelcomeStep ->
        val stepScrollState = rememberScrollState()

        DeckGlassCardSurface(
            modifier = Modifier.fillMaxSize(),
            isFlyout = false
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                // Header: spacious layout without cramped version badge boxes
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        if (!isWelcomeStep && startOnWelcome) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                    .clickable { showingWelcomePage = true },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = lsString(R.string.wn_cd_back_welcome),
                                    tint = lsColors.textPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                            }
                        }
                        Column {
                            BilingualTitleText(
                                title = if (isWelcomeStep) {
                                    lsString(R.string.wn_welcome_title)
                                } else {
                                    lsString(R.string.wn_whats_new_version, BuildConfig.VERSION_NAME)
                                },
                                fontSize = if (isWelcomeStep) 18.sp else 16.5.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = lsColors.textPrimary
                            )
                            Text(
                                text = if (isWelcomeStep) {
                                    lsString(R.string.wn_welcome_subtitle)
                                } else {
                                    lsString(R.string.wn_release_tagline)
                                },
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = lsColors.accentInfo
                            )
                        }
                    }

                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(lsColors.textPrimary.copy(alpha = 0.08f))
                            .clickable { onDismiss() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = if (isWelcomeStep) lsString(R.string.wn_cd_close_welcome) else lsString(R.string.wn_cd_close_whats_new),
                            tint = lsColors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                HorizontalDivider(
                    color = lsColors.textPrimary.copy(alpha = 0.08f),
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                if (!isWelcomeStep && !isFreshInstallGate) {
                    InfinitySupportMissionLine(
                        isUnlocked = isUnlocked,
                        onOpenInfinity = onOpenInfinityUnlock
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalEdgeFade(stepScrollState)
                        .verticalScroll(stepScrollState),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (isWelcomeStep) {
                        WelcomeIntroCardsContent(context = context)
                    } else {
                        ReleaseHighlightSectionsContent()
                        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)
                        SupporterCommunitySection(
                            context = context,
                            isUnlocked = isUnlocked,
                            hideShopButtons = isFreshInstallGate,
                            onOpenInfinityUnlock = onOpenInfinityUnlock
                        )
                        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)
                        CommunityLinksRow(context = context)
                    }
                }

                HorizontalDivider(
                    color = lsColors.textPrimary.copy(alpha = 0.08f),
                    modifier = Modifier.padding(top = 10.dp, bottom = 10.dp)
                )

                if (isWelcomeStep) {
                    WelcomeActionRow(
                        onSkip = onDismiss,
                        onNext = { showingWelcomePage = false }
                    )
                } else {
                    WhatsNewActionRow(
                        context = context,
                        isUnlocked = isUnlocked,
                        isUpdateBanner = true,
                        hideUnlockCta = isFreshInstallGate,
                        onDismiss = onDismiss,
                        onBeforeAction = {},
                        onOpenInfinityUnlock = onOpenInfinityUnlock
                    )
                }
            }
        }
    }
}

/**
 * Automatic milestone/post-update modal reminder shown inside Central Command when
 * [SupporterReminderController] detects an unread update or 7d/30d milestone.
 */
@Composable
fun LightspeedSupporterReminderDialog(
    context: Context,
    milestoneBadge: String,
    onDismiss: () -> Unit,
    onOpenInfinityUnlock: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val prefs = remember { context.defaultPrefs() }
    val unlockEpoch by LightspeedInfinityManager.unlockEpoch.collectAsState()
    val isUnlocked = remember(unlockEpoch) { LightspeedInfinityManager.isUnlocked(context) }
    val isUpdateBanner = milestoneBadge.contains("UPDATE", ignoreCase = true) ||
        milestoneBadge.contains("v${BuildConfig.VERSION_NAME}", ignoreCase = true)
    var doNotShowAgain by remember {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUPPORTER_REMINDER_OPT_OUT, false))
    }

    val saveOptOutIfChecked = {
        if (doNotShowAgain) {
            prefs.edit()
                .putBoolean(LightspeedPreferences.KEY_SUPPORTER_REMINDER_OPT_OUT, true)
                .apply()
        }
    }

    val handleDismiss = {
        saveOptOutIfChecked()
        onDismiss()
    }

    DeckDialog(
        onDismissRequest = handleDismiss,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 4.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = milestoneBadge,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.accentGold,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(6.dp))

            InfinitySupportMissionLine(
                isUnlocked = isUnlocked,
                onBeforeAction = saveOptOutIfChecked,
                onOpenInfinity = onOpenInfinityUnlock
            )

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = if (isUpdateBanner) lsString(R.string.wn_title_update) else lsString(R.string.wn_title_sovereignty),
                fontSize = 17.sp,
                fontWeight = FontWeight.ExtraBold,
                color = lsColors.textPrimary,
                textAlign = TextAlign.Center
            )

            Text(
                text = if (isUpdateBanner) {
                    lsString(R.string.wn_release_tagline)
                } else {
                    lsString(R.string.wn_offline_free_tagline)
                },
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.accentInfo,
                textAlign = TextAlign.Center
            )

            Spacer(modifier = Modifier.height(10.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 380.dp)
                    .verticalScrollWithEdgeFade(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (isUpdateBanner) {
                    ReleaseHighlightSectionsContent()
                    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)
                }
                SupporterCommunitySection(
                    context = context,
                    isUnlocked = isUnlocked,
                    onOpenInfinityUnlock = {
                        saveOptOutIfChecked()
                        onOpenInfinityUnlock()
                    }
                )
                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)
                CommunityLinksRow(context = context)
            }

            Spacer(modifier = Modifier.height(8.dp))
            HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 44.dp)
                    .clickable { doNotShowAgain = !doNotShowAgain }
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = lsString(R.string.wn_dont_show_again),
                    fontSize = 12.5.sp,
                    color = lsColors.textPrimary.copy(alpha = 0.88f),
                    modifier = Modifier.weight(1f)
                )
                Checkbox(
                    checked = doNotShowAgain,
                    onCheckedChange = { doNotShowAgain = it },
                    colors = CheckboxDefaults.colors(
                        checkedColor = lsColors.accentGold,
                        uncheckedColor = lsColors.textPrimary.copy(alpha = 0.45f),
                        checkmarkColor = MaterialTheme.colorScheme.onPrimary
                    )
                )
            }

            Spacer(modifier = Modifier.height(10.dp))

            WhatsNewActionRow(
                context = context,
                isUnlocked = isUnlocked,
                isUpdateBanner = isUpdateBanner,
                onDismiss = handleDismiss,
                onBeforeAction = saveOptOutIfChecked,
                onOpenInfinityUnlock = onOpenInfinityUnlock
            )
        }
    }
}

@Composable
private fun InfinitySupportMissionLine(
    isUnlocked: Boolean,
    onBeforeAction: () -> Unit = {},
    onOpenInfinity: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val bannerText = if (isUnlocked) {
        lsString(R.string.wn_mission_unlocked)
    } else {
        lsString(R.string.wn_mission_locked)
    }
    Text(
        text = bannerText,
        fontSize = 12.sp,
        lineHeight = 16.5.sp,
        fontWeight = FontWeight.Medium,
        color = lsColors.accentGold.copy(alpha = 0.94f),
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                onBeforeAction()
                onOpenInfinity()
            }
            .padding(horizontal = 6.dp, vertical = 4.dp)
    )
}

@Composable
private fun ReleaseHighlightSectionsContent() {
    val lsColors = LightspeedStyle.colors
    UpdateHighlightSection(
        title = lsString(R.string.wn_hl_cruise_title),
        bullets = listOf(
            lsString(R.string.wn_hl_cruise_b1),
            lsString(R.string.wn_hl_cruise_b2),
            lsString(R.string.wn_hl_cruise_b3)
        )
    )
    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    UpdateHighlightSection(
        title = lsString(R.string.wn_hl_refuel_title),
        bullets = listOf(
            lsString(R.string.wn_hl_refuel_b1),
            lsString(R.string.wn_hl_refuel_b2),
            lsString(R.string.wn_hl_refuel_b3)
        )
    )
    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
    UpdateHighlightSection(
        title = lsString(R.string.wn_hl_display_title),
        bullets = listOf(
            lsString(R.string.wn_hl_display_b1),
            lsString(R.string.wn_hl_display_b2)
        )
    )
}

@Composable
private fun SupporterCommunitySection(
    context: Context,
    isUnlocked: Boolean,
    hideShopButtons: Boolean = false,
    onOpenInfinityUnlock: () -> Unit = {}
) {
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(
            text = if (isUnlocked) lsString(R.string.wn_supporter_title_unlocked) else lsString(R.string.wn_supporter_title_locked),
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.accentGold
        )
        Text(
            text = if (isUnlocked) {
                lsString(R.string.wn_supporter_body_unlocked)
            } else {
                lsString(R.string.wn_supporter_body_locked)
            },
            fontSize = 12.5.sp,
            lineHeight = 18.sp,
            color = lsColors.textPrimary.copy(alpha = 0.88f)
        )
        if (!isUnlocked) {
            Text(
                text = lsString(R.string.wn_supporter_pricing_note),
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                color = lsColors.textSecondary.copy(alpha = 0.8f)
            )
        }
        if (!isUnlocked && !hideShopButtons) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Button(
                    onClick = { openExternalUrl(context, INFINITY_SHOP_URL) },
                    modifier = Modifier
                        .weight(1.35f)
                        .heightIn(min = 42.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = LightspeedTokens.StatusGoldAlt)
                ) {
                    RocketFuelCanIcon(modifier = Modifier.size(14.dp), tint = Color.Black)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = lsString(R.string.inf_btn_get_key_short),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = Color.Black,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = onOpenInfinityUnlock,
                    modifier = Modifier
                        .weight(0.95f)
                        .heightIn(min = 42.dp),
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 8.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        containerColor = lsColors.accentGold.copy(alpha = 0.12f),
                        contentColor = lsColors.accentGold
                    ),
                    border = BorderStroke(0.9.dp, lsColors.accentGold.copy(alpha = 0.50f))
                ) {
                    Text(
                        text = lsString(R.string.wn_btn_enter_key),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1
                    )
                }
            }
        }
    }
}

@Composable
private fun UpdateHighlightSection(
    title: String,
    bullets: List<String>
) {
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = title,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.textPrimary
        )
        bullets.forEach { bullet ->
            Text(
                text = "• $bullet",
                fontSize = 12.5.sp,
                lineHeight = 18.sp,
                color = lsColors.textPrimary.copy(alpha = 0.86f)
            )
        }
    }
}
