package com.sbf.lightspeed.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.SwipeDown
import androidx.compose.material.icons.filled.SwipeLeft
import androidx.compose.material.icons.filled.SwipeRight
import androidx.compose.material.icons.filled.SwipeUp
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.CockpitGearPickerActivity
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedThreeFingerEngine
import com.sbf.lightspeed.system.ThreeFingerDirection
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Clean 24dp vector icon depicting three parallel staggered fingers beneath a curved multi-touch
 * swipe arrow (replaces the single-finger tap `Icons.Default.TouchApp`).
 */
internal val ThreeFingerSwipeLabIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "ThreeFingerSwipeLab",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f
    ).apply {
        // Curved multi-touch swipe arc + arrowhead across top
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.0f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(4.8f, 5.6f)
            quadTo(11.8f, 3.3f, 19.0f, 5.4f)
            moveTo(16.4f, 3.1f)
            lineTo(19.3f, 5.5f)
            lineTo(16.2f, 7.6f)
        }
        // Three distinct parallel fingers (index, slightly taller middle, ring)
        path(
            stroke = SolidColor(Color.White),
            strokeLineWidth = 2.35f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round
        ) {
            moveTo(7.0f, 11.4f)
            lineTo(7.0f, 20.3f)
            moveTo(12.0f, 9.6f)
            lineTo(12.0f, 20.3f)
            moveTo(17.0f, 11.4f)
            lineTo(17.0f, 20.3f)
        }
    }.build()
}

/**
 * Experimental Labs sub-section for GMD-style 3-finger gestures (Down, Left, Right, Up).
 * Includes an explicit OEM conflict warning because system 3-finger gestures (e.g. screenshot)
 * can compete with Lightspeed's multi-touch reader, plus a 1-line acknowledgment to GMD Gesture Control.
 */
@Composable
fun ThreeFingerGestureLabSubSection(
    context: Context,
    prefs: SharedPreferences,
    cautionAmber: Color,
    onRefreshNeeded: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var isExpanded by rememberSaveable {
        mutableStateOf(prefs.getBoolean(LightspeedPreferences.KEY_SUB_THREE_FINGER_LABS, false))
    }
    var enabled by remember {
        mutableStateOf(LightspeedThreeFingerEngine.isEnabled(context))
    }
    var refreshTick by remember { mutableIntStateOf(0) }
    val isShizukuReady = ElevatedTaskCloser.isShizukuActive

    DisposableEffect(prefs) {
        val listener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
            when (key) {
                LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED -> {
                    enabled = LightspeedThreeFingerEngine.isEnabled(context)
                    refreshTick++
                }
                LightspeedPreferences.KEY_THREE_FINGER_SWIPE_DOWN,
                LightspeedPreferences.KEY_THREE_FINGER_SWIPE_LEFT,
                LightspeedPreferences.KEY_THREE_FINGER_SWIPE_RIGHT,
                LightspeedPreferences.KEY_THREE_FINGER_SWIPE_UP -> {
                    refreshTick++
                }
            }
        }
        prefs.registerOnSharedPreferenceChangeListener(listener)
        onDispose {
            prefs.unregisterOnSharedPreferenceChangeListener(listener)
        }
    }

    CollapsibleSubSection(
        title = lsString(R.string.lab_3f_title),
        subtitle = lsString(R.string.lab_3f_subtitle),
        icon = {
            Icon(
                imageVector = ThreeFingerSwipeLabIcon,
                contentDescription = null,
                tint = cautionAmber,
                modifier = Modifier.size(18.dp)
            )
        },
        isExpanded = isExpanded,
        onToggle = {
            isExpanded = !isExpanded
            prefs.edit().putBoolean(LightspeedPreferences.KEY_SUB_THREE_FINGER_LABS, isExpanded).apply()
        }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Clear, honest OEM / system 3-finger gesture conflict warning
            DeckCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Default.WarningAmber,
                        contentDescription = null,
                        tint = cautionAmber,
                        modifier = Modifier
                            .padding(top = 1.dp)
                            .size(17.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = lsString(R.string.lab_3f_oem_warning),
                        fontSize = 11.sp,
                        lineHeight = 14.5.sp,
                        color = lsColors.textSecondary.copy(alpha = 0.92f)
                    )
                }
            }

            PrefToggleRow(
                title = lsString(R.string.lab_3f_toggle_title),
                subtitle = if (isShizukuReady) {
                    lsString(R.string.lab_3f_toggle_sub_ready)
                } else {
                    lsString(R.string.lab_3f_toggle_sub_shizuku)
                },
                isChecked = enabled,
                onCheckedChange = { checked ->
                    LightspeedHapticEngine.tick(context)
                    enabled = checked
                    prefs.edit().putBoolean(LightspeedPreferences.KEY_THREE_FINGER_GESTURES_ENABLED, checked).apply()
                    LightspeedThreeFingerEngine.syncState(context)
                    LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                    onRefreshNeeded()
                }
            )

            if (enabled) {
                val rows = listOf(
                    Triple(ThreeFingerDirection.DOWN, Icons.Default.SwipeDown, lsString(R.string.lab_3f_swipe_down)),
                    Triple(ThreeFingerDirection.LEFT, Icons.Default.SwipeLeft, lsString(R.string.lab_3f_swipe_left)),
                    Triple(ThreeFingerDirection.RIGHT, Icons.Default.SwipeRight, lsString(R.string.lab_3f_swipe_right)),
                    Triple(ThreeFingerDirection.UP, Icons.Default.SwipeUp, lsString(R.string.lab_3f_swipe_up))
                )
                rows.forEach { (dir, icon, label) ->
                    ThreeFingerDirectionRow(
                        context = context,
                        dir = dir,
                        icon = icon,
                        label = label,
                        refreshTick = refreshTick,
                        onUpdated = {
                            refreshTick++
                            LightspeedSafSyncEngine.scheduleDebouncedSync(context)
                            onRefreshNeeded()
                        }
                    )
                }
            }

            ThreeFingerGmdFooter(context = context)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ThreeFingerGmdFooter(context: Context) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            text = lsString(R.string.lab_3f_gmd_credit),
            fontSize = 10.5.sp,
            lineHeight = 14.sp,
            color = lsColors.textSecondary.copy(alpha = 0.90f)
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            GmdFooterLinkChip(
                label = "Play Store",
                tint = primary,
                onClick = { openExternalCreditUrl(context, GMD_PLAY_STORE_URL) }
            )
            GmdFooterLinkChip(
                label = "XDA",
                tint = primary,
                onClick = { openExternalCreditUrl(context, GMD_XDA_THREAD_URL) }
            )
        }
    }
}

@Composable
private fun GmdFooterLinkChip(
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(tint.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
            color = tint
        )
        Icon(
            imageVector = Icons.AutoMirrored.Filled.OpenInNew,
            contentDescription = null,
            tint = tint.copy(alpha = 0.82f),
            modifier = Modifier.size(10.dp)
        )
    }
}

@Composable
private fun ThreeFingerDirectionRow(
    context: Context,
    dir: ThreeFingerDirection,
    icon: ImageVector,
    label: String,
    refreshTick: Int,
    onUpdated: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    var currentToken by remember(dir, refreshTick) {
        mutableStateOf(LightspeedThreeFingerEngine.getActionForDirection(context, dir))
    }
    val sharedPickerLauncher = LocalGesturePickerLauncher.current
    val fallbackLauncher = if (sharedPickerLauncher == null) {
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == Activity.RESULT_OK) {
                currentToken = LightspeedThreeFingerEngine.getActionForDirection(context, dir)
                onUpdated()
            }
        }
    } else null

    val resolvedLabel = remember(currentToken) {
        if (currentToken.isBlank() || currentToken == "none") {
            lsString(R.string.lab_3f_unassigned)
        } else {
            ActionTokenResolver.resolveDynamicTokenLabel(context, currentToken)
        }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable {
                LightspeedHapticEngine.tick(context)
                val intent = Intent(context, CockpitGearPickerActivity::class.java).apply {
                    putExtra("SINGLE_SELECT_PREF_KEY", dir.prefKey)
                    putExtra("SINGLE_SELECT_TITLE", label)
                    putExtra("IS_HOLD_GESTURE", false)
                }
                if (sharedPickerLauncher != null) {
                    sharedPickerLauncher(intent) {
                        currentToken = LightspeedThreeFingerEngine.getActionForDirection(context, dir)
                        onUpdated()
                    }
                } else {
                    fallbackLauncher?.launch(intent)
                }
            },
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.30f),
        border = BorderStroke(0.8.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.24f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 11.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = label,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = lsColors.textPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = resolvedLabel,
                    fontSize = 11.sp,
                    color = if (currentToken == "none") lsColors.textSecondary else MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.Default.ChevronRight,
                contentDescription = null,
                tint = lsColors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }
    }
}
