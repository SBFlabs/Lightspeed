package com.sbf.lightspeed.settings

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedTheme

/**
 * Dedicated Dialog Activity for Conscious Airlock Gated Applications.
 * Cleanly callable from both Settings Activities and Accessibility Overlay Windows (e.g. Vista Deck)
 * with zero WindowManager BadTokenException risks.
 */
class ConsciousAirlockConfigActivity : ComponentActivity() {

    companion object {
        const val EXTRA_MODE = "extra_mode"
        const val MODE_SCREEN_TIME_IGNORE = "screen_time_ignore"
        const val MODE_REQUEST_CALENDAR_PERMISSION = "request_calendar_permission"
        const val EXTRA_RETURN_CATEGORY_ID = "extra_return_category_id"
    }

    private var returnCategoryId: String? = null

    private val calendarPermLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            com.sbf.lightspeed.system.LightspeedCalendarCountdownEngine.invalidateCaches()
        }
        finish()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val mode = intent.getStringExtra(EXTRA_MODE)
        val isScreenTimeIgnore = mode == MODE_SCREEN_TIME_IGNORE
        returnCategoryId = intent.getStringExtra(EXTRA_RETURN_CATEGORY_ID)

        if (mode == MODE_REQUEST_CALENDAR_PERMISSION) {
            if (com.sbf.lightspeed.system.LightspeedCalendarCountdownEngine.hasCalendarPermission(this)) {
                com.sbf.lightspeed.system.LightspeedCalendarCountdownEngine.invalidateCaches()
                finish()
            } else {
                calendarPermLauncher.launch(android.Manifest.permission.READ_CALENDAR)
            }
            return
        }

        setContent {
            LightspeedTheme(forceDark = true) {
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.65f))
                            .overlayScrimDismiss(
                                context = this@ConsciousAirlockConfigActivity,
                                onTapOutside = { finish() }
                            )
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.92f)
                            .widthIn(max = 380.dp)
                            .blockScrimPassthrough()
                    ) {
                        DeckGlassCardSurface(
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isScreenTimeIgnore) {
                                var syncIgnoreAcrossDevices by remember { mutableStateOf(false) }
                                val activeIgnorePrefKey = if (syncIgnoreAcrossDevices) {
                                    com.sbf.lightspeed.system.LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES
                                } else {
                                    com.sbf.lightspeed.system.LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES
                                }
                                val prefs = remember { defaultPrefs() }
                                val localCount = (prefs.getStringSet(com.sbf.lightspeed.system.LightspeedPreferences.KEY_SCREEN_TIME_LOCAL_IGNORED_PACKAGES, emptySet()) ?: emptySet()).size
                                val globalCount = (prefs.getStringSet(com.sbf.lightspeed.system.LightspeedPreferences.KEY_SCREEN_TIME_IGNORED_PACKAGES, emptySet()) ?: emptySet()).size
                                ConsciousAirlockAppPickerContent(
                                    context = this@ConsciousAirlockConfigActivity,
                                    prefs = prefs,
                                    onDismissRequest = { finish() },
                                    prefKey = activeIgnorePrefKey,
                                    title = lsString(R.string.picker_ignore_st_title),
                                    subtitleTemplate = { count ->
                                        val otherCount = if (syncIgnoreAcrossDevices) localCount else globalCount
                                        lsString(R.string.picker_ignore_st_sub, count + otherCount)
                                    },
                                    onSelectionChanged = {
                                        if (syncIgnoreAcrossDevices) {
                                            prefs.edit()
                                                .putLong(com.sbf.lightspeed.system.LightspeedPreferences.KEY_SAF_SCREENTIME_UPDATED_AT, System.currentTimeMillis())
                                                .apply()
                                            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(this@ConsciousAirlockConfigActivity)
                                        }
                                    },
                                    headerContent = {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            listOf(
                                                false to lsString(R.string.st_ignore_scope_local),
                                                true to lsString(R.string.st_ignore_scope_global)
                                            ).forEach { (isGlobal, label) ->
                                                val selected = syncIgnoreAcrossDevices == isGlobal
                                                Box(
                                                    modifier = Modifier
                                                        .weight(1f)
                                                        .clip(RoundedCornerShape(8.dp))
                                                        .background(
                                                            if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)
                                                            else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f)
                                                        )
                                                        .border(
                                                            width = 0.8.dp,
                                                            color = if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                                            else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f),
                                                            shape = RoundedCornerShape(8.dp)
                                                        )
                                                        .clickable { syncIgnoreAcrossDevices = isGlobal }
                                                        .padding(vertical = 7.dp, horizontal = 8.dp),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Text(
                                                        text = label,
                                                        fontSize = 11.sp,
                                                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                                        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                                                    )
                                                }
                                            }
                                        }
                                    }
                                )
                            } else {
                                ConsciousAirlockAppPickerContent(
                                    context = this@ConsciousAirlockConfigActivity,
                                    prefs = defaultPrefs(),
                                    onDismissRequest = { finish() }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        val catId = returnCategoryId
        if (!catId.isNullOrBlank() && !com.sbf.lightspeed.system.LightspeedOverlayDismissCoordinator.shouldSuppressReopen()) {
            com.sbf.lightspeed.LightspeedAccessibilityService.instance?.reopenCategoryCruise(catId)
        }
    }
}
