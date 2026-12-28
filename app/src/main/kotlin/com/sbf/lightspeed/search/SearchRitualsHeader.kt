package com.sbf.lightspeed.search

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Compact Habits <-> Rituals header with saved Ritual mode toggle and inline circadian wake-up
 * anchor picker (zero Dialogs inside TYPE_ACCESSIBILITY_OVERLAY).
 */
@Composable
internal fun HabitsRitualsHeaderBar(
    ritualsMode: Boolean,
    wakeMinutes: Int,
    completedCount: Int,
    totalCount: Int,
    onToggleMode: (Boolean) -> Unit,
    onWakeMinutesChanged: (Int) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    var showWakePicker by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 2.dp, bottom = 5.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            // Segmented Habits <-> Rituals toggle pill
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.06f))
                    .border(0.6.dp, lsColors.borderSubtle, RoundedCornerShape(8.dp))
                    .padding(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                ModeSegmentChip(
                    label = lsString(R.string.search_habits_section_title),
                    selected = !ritualsMode,
                    onClick = {
                        showWakePicker = false
                        onToggleMode(false)
                    }
                )
                ModeSegmentChip(
                    label = lsString(R.string.search_rituals_mode_label),
                    selected = ritualsMode,
                    onClick = { onToggleMode(true) }
                )
            }

            if (ritualsMode && totalCount > 0) {
                Text(
                    text = "$completedCount/$totalCount",
                    color = colors.primary,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            Spacer(Modifier.weight(1f))

            if (ritualsMode) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(
                            if (showWakePicker) colors.primary.copy(alpha = 0.2f)
                            else lsColors.textPrimary.copy(alpha = 0.05f)
                        )
                        .border(
                            0.6.dp,
                            if (showWakePicker) colors.primary.copy(alpha = 0.65f) else lsColors.borderSubtle.copy(alpha = 0.7f),
                            RoundedCornerShape(8.dp)
                        )
                        .clickable { showWakePicker = !showWakePicker }
                        .padding(horizontal = 7.dp, vertical = 3.5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.Schedule,
                        contentDescription = lsString(R.string.search_ritual_wake_hint),
                        tint = colors.primary,
                        modifier = Modifier.size(12.dp)
                    )
                    Text(
                        text = RitualCircadianClock.formatWakeTime(wakeMinutes),
                        color = lsColors.textPrimary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                    )
                }
            }
        }

        AnimatedVisibility(visible = ritualsMode && showWakePicker) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.045f))
                    .border(0.6.dp, lsColors.borderSubtle, RoundedCornerShape(10.dp))
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = lsString(R.string.search_ritual_day_start_label),
                        color = lsColors.textSecondary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = lsString(R.string.search_note_done),
                        color = colors.primary,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(6.dp))
                            .clickable { showWakePicker = false }
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }

                // Flexible full-24h stepper (-30m / HH:mm / +30m) + quick jump pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .clickable {
                                    onWakeMinutesChanged(RitualCircadianClock.stepWakeMinutes(wakeMinutes, -30))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Remove,
                                contentDescription = "-30m",
                                tint = lsColors.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                        Text(
                            text = RitualCircadianClock.formatWakeTime(wakeMinutes),
                            color = colors.primary,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(RoundedCornerShape(7.dp))
                                .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                .clickable {
                                    onWakeMinutesChanged(RitualCircadianClock.stepWakeMinutes(wakeMinutes, 30))
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Default.Add,
                                contentDescription = "+30m",
                                tint = lsColors.textPrimary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        listOf(0, 240, 360).forEach { presetMin ->
                            val active = wakeMinutes == presetMin
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(
                                        if (active) colors.primary.copy(alpha = 0.22f)
                                        else lsColors.textPrimary.copy(alpha = 0.05f)
                                    )
                                    .border(
                                        0.6.dp,
                                        if (active) colors.primary else lsColors.borderSubtle,
                                        RoundedCornerShape(7.dp)
                                    )
                                    .clickable { onWakeMinutesChanged(presetMin) }
                                    .padding(horizontal = 7.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = RitualCircadianClock.formatWakeTime(presetMin),
                                    color = if (active) colors.primary else lsColors.textSecondary,
                                    fontSize = 10.sp,
                                    fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                    style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum")
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSegmentChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) colors.primary.copy(alpha = 0.22f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 3.dp)
    ) {
        Text(
            text = label,
            color = if (selected) colors.primary else lsColors.textSecondary,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}

/**
 * Compact expandable inline Notification Style customizer for a habit/ritual reminder.
 * Supports built-in monochrome status-bar icon, accent color, Android channel behavior, and custom text.
 */
@Composable
internal fun InlineNotificationStyleEditor(
    notifIcon: HabitNotifIcon,
    notifAccent: HabitNotifAccent,
    notifBehavior: HabitNotifBehavior,
    notifCustomText: String,
    onIconChange: (HabitNotifIcon) -> Unit,
    onAccentChange: (HabitNotifAccent) -> Unit,
    onBehaviorChange: (HabitNotifBehavior) -> Unit,
    onCustomTextChange: (String) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val colors = MaterialTheme.colorScheme
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.04f))
            .border(0.6.dp, lsColors.borderSubtle, RoundedCornerShape(9.dp))
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Default.NotificationsNone,
                contentDescription = null,
                tint = colors.primary,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = lsString(R.string.search_notif_style_header),
                color = lsColors.textPrimary,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = lsString(notifBehavior.labelRes),
                color = colors.primary,
                fontSize = 10.5.sp,
                fontWeight = FontWeight.Medium
            )
            Spacer(Modifier.width(4.dp))
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = lsColors.textSecondary,
                modifier = Modifier.size(16.dp)
            )
        }

        if (expanded) {
            // 1. Monochrome Status-Bar Icon Picker
            Text(
                text = lsString(R.string.search_notif_icon_label),
                color = lsColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                HabitNotifIcon.entries.forEach { iconChoice ->
                    val active = iconChoice == notifIcon
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(RoundedCornerShape(8.dp))
                            .background(
                                if (active) colors.primary.copy(alpha = 0.24f)
                                else lsColors.textPrimary.copy(alpha = 0.06f)
                            )
                            .border(
                                width = if (active) 1.dp else 0.5.dp,
                                color = if (active) colors.primary else lsColors.borderSubtle,
                                shape = RoundedCornerShape(8.dp)
                            )
                            .clickable { onIconChange(iconChoice) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painter = painterResource(id = iconChoice.drawableRes),
                            contentDescription = lsString(iconChoice.labelRes),
                            tint = if (active) colors.primary else lsColors.textPrimary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }

            // 2. Accent Color Swatches
            Text(
                text = lsString(R.string.search_notif_accent_label),
                color = lsColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                HabitNotifAccent.entries.forEach { accent ->
                    val active = accent == notifAccent
                    val swatchColor = accent.toArgbOrNull()?.let { Color(it) } ?: colors.primary
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(CircleShape)
                            .background(swatchColor.copy(alpha = if (accent == HabitNotifAccent.DEFAULT) 0.45f else 0.92f))
                            .border(
                                width = if (active) 2.dp else 0.8.dp,
                                color = if (active) lsColors.textPrimary else lsColors.borderSubtle,
                                shape = CircleShape
                            )
                            .clickable { onAccentChange(accent) }
                    )
                }
            }

            // 3. Channel Alert Behavior (Sound / Vibrate / Priority)
            Text(
                text = lsString(R.string.search_notif_behavior_label),
                color = lsColors.textSecondary,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                HabitNotifBehavior.entries.forEach { beh ->
                    val active = beh == notifBehavior
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(7.dp))
                            .background(
                                if (active) colors.primary.copy(alpha = 0.22f)
                                else lsColors.textPrimary.copy(alpha = 0.05f)
                            )
                            .border(
                                0.6.dp,
                                if (active) colors.primary else lsColors.borderSubtle,
                                RoundedCornerShape(7.dp)
                            )
                            .clickable { onBehaviorChange(beh) }
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = lsString(beh.labelRes),
                            color = if (active) colors.primary else lsColors.textSecondary,
                            fontSize = 10.5.sp,
                            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }

            // 4. Optional Custom Notification Text
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .background(lsColors.textPrimary.copy(alpha = 0.05f))
                    .border(0.6.dp, lsColors.borderSubtle, RoundedCornerShape(7.dp))
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            ) {
                if (notifCustomText.isEmpty()) {
                    Text(
                        text = lsString(R.string.search_notif_custom_text_hint),
                        color = lsColors.textSecondary.copy(alpha = 0.7f),
                        fontSize = 11.5.sp
                    )
                }
                BasicTextField(
                    value = notifCustomText,
                    onValueChange = onCustomTextChange,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodySmall.copy(color = lsColors.textPrimary, fontSize = 11.5.sp),
                    cursorBrush = SolidColor(colors.primary),
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
