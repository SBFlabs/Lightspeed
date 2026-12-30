package com.sbf.lightspeed.settings

import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine
import com.sbf.lightspeed.system.LightspeedLanguageEngine.LanguageMode
import com.sbf.lightspeed.system.LightspeedVocabulary
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Animation-first Welcome Aboard onboarding content shown on fresh installs immediately before
 * "What's New". Features a live device- & rotation-reactive Astrogation Core gesture hero and
 * a crisp Daily Workspace vs. Control Plane mental model.
 */
@Composable
internal fun WelcomeIntroCardsContent(
    context: Context
) {
    val lsColors = LightspeedStyle.colors
    val currentLangMode by LightspeedLanguageEngine.modeFlow.collectAsState()
    val (cockpitTitle, _) = LightspeedLanguageEngine.resolvePair(LightspeedVocabulary.Key.COCKPIT, currentLangMode)
    val (commandTitle, _) = LightspeedLanguageEngine.resolvePair(LightspeedVocabulary.Key.CENTRAL_COMMAND, currentLangMode)
    val isCompactLandscape = androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp < 420

    WelcomeTerminologyStyleSelector(
        context = context,
        activeMode = currentLangMode
    )

    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)

    if (isCompactLandscape) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Box(modifier = Modifier.weight(0.44f)) {
                OnboardingDeviceMotionHero(
                    cockpitLabel = cockpitTitle,
                    cruiseLabel = lsString(R.string.saf_sync_group_category_cruise),
                    searchHubLabel = lsString(R.string.search_slot_hub),
                    commandLabel = commandTitle
                )
            }
            Column(
                modifier = Modifier.weight(0.56f),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = lsString(R.string.wel_what_is_short),
                    fontSize = 12.5.sp,
                    lineHeight = 16.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = lsColors.textPrimary.copy(alpha = 0.94f)
                )
                WelcomeMentalModelCard(
                    icon = Icons.Default.Bolt,
                    tint = lsColors.accent,
                    title = lsString(R.string.wel_tier_daily_title),
                    stations = lsString(R.string.wel_tier_daily_stations, cockpitTitle),
                    description = lsString(R.string.wel_tier_daily_desc)
                )
                WelcomeMentalModelCard(
                    icon = Icons.Default.Tune,
                    tint = lsColors.accentInfo,
                    title = lsString(R.string.wel_tier_control_title),
                    stations = commandTitle,
                    description = lsString(R.string.wel_tier_control_desc)
                )
            }
        }
    } else {
        // Punchy 1-line "What Lightspeed is" pitch
        Text(
            text = lsString(R.string.wel_what_is_short),
            fontSize = 13.5.sp,
            lineHeight = 18.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = lsColors.textPrimary.copy(alpha = 0.94f),
            modifier = Modifier.fillMaxWidth()
        )

        // Interactive, device- & orientation-reactive Astrogation Core animation hero
        OnboardingDeviceMotionHero(
            cockpitLabel = cockpitTitle,
            cruiseLabel = lsString(R.string.saf_sync_group_category_cruise),
            searchHubLabel = lsString(R.string.search_slot_hub),
            commandLabel = commandTitle
        )

        // Crisp 2-tier mental model: Daily Workspace vs. Control Plane
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            WelcomeMentalModelCard(
                icon = Icons.Default.Bolt,
                tint = lsColors.accent,
                title = lsString(R.string.wel_tier_daily_title),
                stations = lsString(R.string.wel_tier_daily_stations, cockpitTitle),
                description = lsString(R.string.wel_tier_daily_desc)
            )
            WelcomeMentalModelCard(
                icon = Icons.Default.Tune,
                tint = lsColors.accentInfo,
                title = lsString(R.string.wel_tier_control_title),
                stations = commandTitle,
                description = lsString(R.string.wel_tier_control_desc)
            )
        }
    }

    // Concise Guidebook pointer (deep docs live offline inside The Stranded in Space Guidebook)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.04f))
            .border(0.6.dp, lsColors.borderSubtle.copy(alpha = 0.5f), RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.AutoMirrored.Outlined.MenuBook,
            contentDescription = null,
            tint = lsColors.accentInfo,
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = lsString(R.string.wel_guidebook_note),
            fontSize = 11.5.sp,
            lineHeight = 15.5.sp,
            color = lsColors.textSecondary
        )
    }
}

@Composable
private fun WelcomeMentalModelCard(
    icon: ImageVector,
    tint: androidx.compose.ui.graphics.Color,
    title: String,
    stations: String,
    description: String
) {
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(tint.copy(alpha = 0.08f))
            .border(0.7.dp, tint.copy(alpha = 0.30f), shape)
            .padding(horizontal = 11.dp, vertical = 9.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(17.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.textPrimary
            )
            Text(
                text = stations,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = tint
            )
            Text(
                text = description,
                fontSize = 11.5.sp,
                lineHeight = 15.5.sp,
                color = lsColors.textSecondary
            )
        }
    }
}

@Composable
private fun WelcomeTerminologyStyleSelector(
    context: Context,
    activeMode: LanguageMode
) {
    val lsColors = LightspeedStyle.colors
    val options = listOf(
        LanguageMode.CO_PILOT to lsString(R.string.wel_style_copilot),
        LanguageMode.CLEAR_COMMS to lsString(R.string.wel_style_clear),
        LanguageMode.VESSEL_LORE to lsString(R.string.wel_style_vessel)
    )
    val hintText = when (activeMode) {
        LanguageMode.CO_PILOT -> lsString(R.string.wel_style_hint_copilot)
        LanguageMode.CLEAR_COMMS -> lsString(R.string.wel_style_hint_clear)
        LanguageMode.VESSEL_LORE -> lsString(R.string.wel_style_hint_vessel)
    }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = lsString(R.string.wel_style_label),
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.accentInfo
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEach { (mode, label) ->
                val selected = activeMode == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(9.dp))
                        .background(
                            if (selected) lsColors.accent.copy(alpha = 0.20f)
                            else lsColors.textPrimary.copy(alpha = 0.06f)
                        )
                        .border(
                            width = if (selected) 1.dp else 0.7.dp,
                            color = if (selected) lsColors.accent.copy(alpha = 0.70f)
                            else lsColors.borderSubtle.copy(alpha = 0.50f),
                            shape = RoundedCornerShape(9.dp)
                        )
                        .clickable {
                            if (activeMode != mode) {
                                LightspeedHapticEngine.tick(context)
                                LightspeedLanguageEngine.setMode(context, mode)
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 7.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = label,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) lsColors.accent else lsColors.textPrimary.copy(alpha = 0.86f),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        Text(
            text = hintText,
            fontSize = 11.5.sp,
            lineHeight = 15.sp,
            color = lsColors.textSecondary
        )
    }
}

@Composable
internal fun WelcomeActionRow(
    primaryLabel: String = lsString(R.string.wel_next_whats_new),
    onSkip: () -> Unit,
    onNext: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Button(
            onClick = onSkip,
            modifier = Modifier
                .weight(0.75f)
                .heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
            colors = ButtonDefaults.buttonColors(containerColor = lsColors.textPrimary.copy(alpha = 0.08f))
        ) {
            Text(
                text = lsString(R.string.wel_skip),
                color = lsColors.textPrimary,
                fontSize = 12.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }

        Button(
            onClick = onNext,
            modifier = Modifier
                .weight(1.35f)
                .heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            colors = ButtonDefaults.buttonColors(containerColor = lsColors.accent.copy(alpha = 0.22f)),
            border = BorderStroke(1.dp, lsColors.accent.copy(alpha = 0.65f))
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Text(
                    text = primaryLabel,
                    color = lsColors.accent,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    tint = lsColors.accent,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@Composable
internal fun WhatsNewActionRow(
    context: Context,
    isUnlocked: Boolean,
    isUpdateBanner: Boolean,
    hideUnlockCta: Boolean = false,
    onDismiss: () -> Unit,
    onBeforeAction: () -> Unit,
    onOpenInfinityUnlock: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!isUnlocked && !hideUnlockCta) {
            Button(
                onClick = {
                    onBeforeAction()
                    onOpenInfinityUnlock()
                },
                modifier = Modifier
                    .weight(0.95f)
                    .heightIn(min = 44.dp),
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 9.dp),
                colors = ButtonDefaults.buttonColors(containerColor = lsColors.accentGold.copy(alpha = 0.14f)),
                border = BorderStroke(0.9.dp, lsColors.accentGold.copy(alpha = 0.48f))
            ) {
                Text(
                    text = lsString(R.string.fc_inf_footer_locked),
                    color = lsColors.accentGold,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    maxLines = 1,
                    softWrap = false,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Button(
            onClick = onDismiss,
            modifier = Modifier
                .weight(1.35f)
                .heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 9.dp),
            colors = ButtonDefaults.buttonColors(containerColor = lsColors.accent.copy(alpha = 0.22f)),
            border = BorderStroke(1.dp, lsColors.accent.copy(alpha = 0.65f))
        ) {
            Text(
                text = if (isUpdateBanner) lsString(R.string.wel_got_it) else lsString(R.string.wel_later),
                color = lsColors.accent,
                fontWeight = FontWeight.Bold,
                fontSize = 12.5.sp,
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
internal fun CommunityLinksRow(context: Context) {
    val lsColors = LightspeedStyle.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        WelcomeExternalLinkRow(
            icon = Icons.Rounded.BugReport,
            title = lsString(R.string.wel_comm_issues_title),
            subtitle = lsString(R.string.wel_comm_issues_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, "https://github.com/SBFlabs/Lightspeed/issues") }
        )
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
        WelcomeExternalLinkRow(
            icon = Icons.Rounded.Forum,
            title = lsString(R.string.wel_comm_xda_title),
            subtitle = lsString(R.string.wel_comm_xda_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, "https://xdaforums.com/t/4804419/") }
        )
    }
}

@Composable
private fun WelcomeExternalLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    highlighted: Boolean,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val tint = if (highlighted) lsColors.accent else lsColors.accentInfo
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable { onClick() }
            .padding(horizontal = 2.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = tint,
                modifier = Modifier.size(18.dp)
            )
            Column {
                Text(
                    text = title,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (highlighted) tint else lsColors.textPrimary
                )
                Text(
                    text = subtitle,
                    fontSize = 11.5.sp,
                    lineHeight = 15.sp,
                    color = lsColors.textSecondary
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Launch,
            contentDescription = lsString(R.string.wel_cd_open_link),
            tint = tint.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
    }
}
