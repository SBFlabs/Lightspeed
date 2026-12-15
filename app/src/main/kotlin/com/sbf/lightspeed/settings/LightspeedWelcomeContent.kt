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
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.outlined.TouchApp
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
 * Pure first-time onboarding content shown on fresh installs immediately before "What's New".
 * Hairline-separated typographic sections with zero nested card boxes or decorative delays.
 */
@Composable
internal fun WelcomeIntroCardsContent(
    context: Context
) {
    val lsColors = LightspeedStyle.colors
    val currentLangMode by LightspeedLanguageEngine.modeFlow.collectAsState()
    val (cockpitTitle, cockpitSub) = LightspeedLanguageEngine.resolvePair(LightspeedVocabulary.Key.COCKPIT, currentLangMode)
    val (commandTitle, commandSub) = LightspeedLanguageEngine.resolvePair(LightspeedVocabulary.Key.CENTRAL_COMMAND, currentLangMode)

    WelcomeTerminologyStyleSelector(
        context = context,
        activeMode = currentLangMode
    )

    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)

    WelcomeSectionBlock(title = lsString(R.string.wel_what_is_title)) {
        Text(
            text = lsString(R.string.wel_what_is_body),
            fontSize = 13.sp,
            lineHeight = 18.5.sp,
            color = lsColors.textPrimary.copy(alpha = 0.90f)
        )
        Spacer(modifier = Modifier.height(10.dp))
        WelcomeLaunchPadRow(description = lsString(R.string.wel_launchpad_desc))
        Spacer(modifier = Modifier.height(6.dp))
        WelcomeStationRow(
            stepLabel = "1",
            name = "Category Cruise",
            description = lsString(R.string.wel_station_cruise_desc)
        )
        WelcomeStationRow(
            stepLabel = "2",
            name = if (cockpitSub != null) "$cockpitTitle · $cockpitSub" else cockpitTitle,
            description = lsString(R.string.wel_station_cockpit_desc)
        )
        WelcomeStationRow(
            stepLabel = "3",
            name = if (commandSub != null) "$commandTitle · $commandSub" else commandTitle,
            description = lsString(R.string.wel_station_command_desc)
        )
    }

    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)

    WelcomeSectionBlock(title = lsString(R.string.wel_action_title)) {
        Text(
            text = lsString(R.string.wel_action_body),
            fontSize = 13.sp,
            lineHeight = 18.5.sp,
            color = lsColors.textPrimary.copy(alpha = 0.90f)
        )
        Spacer(modifier = Modifier.height(6.dp))
        WelcomeExternalLinkRow(
            icon = Icons.AutoMirrored.Outlined.MenuBook,
            title = lsString(R.string.wel_watch_demos_title),
            subtitle = lsString(R.string.wel_watch_demos_sub),
            highlighted = true,
            onClick = { openExternalUrl(context, com.sbf.lightspeed.system.LightspeedLocaleEngine.readmeUrl()) }
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = lsString(R.string.wel_offline_guide_tip),
            fontSize = 12.sp,
            lineHeight = 16.5.sp,
            color = lsColors.textSecondary
        )
    }

    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.55f), thickness = 0.6.dp)

    WelcomeSectionBlock(title = lsString(R.string.wel_community_title)) {
        Text(
            text = lsString(R.string.wel_community_body),
            fontSize = 13.sp,
            lineHeight = 18.5.sp,
            color = lsColors.textPrimary.copy(alpha = 0.88f)
        )
        Spacer(modifier = Modifier.height(4.dp))
        WelcomeExternalLinkRow(
            icon = Icons.Rounded.BugReport,
            title = lsString(R.string.wel_link_issues_title),
            subtitle = lsString(R.string.wel_link_issues_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, "https://github.com/SBFlabs/Lightspeed/issues") }
        )
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.4f), thickness = 0.5.dp)
        WelcomeExternalLinkRow(
            icon = Icons.Rounded.Forum,
            title = lsString(R.string.wel_link_xda_title),
            subtitle = lsString(R.string.wel_link_xda_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, "https://xdaforums.com/t/4804419/") }
        )
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.4f), thickness = 0.5.dp)
        WelcomeExternalLinkRow(
            icon = Icons.Default.PlayArrow,
            title = lsString(R.string.wel_link_yt_title),
            subtitle = lsString(R.string.wel_link_yt_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, "https://www.youtube.com/@SBFlabs") }
        )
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
            icon = Icons.AutoMirrored.Outlined.MenuBook,
            title = lsString(R.string.wel_comm_readme_title),
            subtitle = lsString(R.string.wel_comm_readme_sub),
            highlighted = false,
            onClick = { openExternalUrl(context, com.sbf.lightspeed.system.LightspeedLocaleEngine.readmeUrl()) }
        )
        HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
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
private fun WelcomeSectionBlock(
    title: String,
    content: @Composable () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        BilingualTitleText(
            title = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.textPrimary
        )
        Spacer(modifier = Modifier.height(6.dp))
        content()
    }
}

@Composable
private fun WelcomeLaunchPadRow(
    description: String
) {
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.TouchApp,
                contentDescription = null,
                tint = lsColors.accent,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = lsString(R.string.wel_launchpad_title),
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.accent
            )
        }
        Text(
            text = description,
            fontSize = 12.sp,
            lineHeight = 16.5.sp,
            color = lsColors.textPrimary.copy(alpha = 0.88f)
        )
    }
}

@Composable
private fun WelcomeStationRow(
    stepLabel: String,
    name: String,
    description: String
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.Top
    ) {
        Text(
            text = "$stepLabel.",
            fontSize = 12.5.sp,
            fontWeight = FontWeight.Bold,
            color = lsColors.accent,
            modifier = Modifier.padding(top = 1.dp)
        )
        Column {
            Text(
                text = name,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.textPrimary
            )
            Text(
                text = description,
                fontSize = 12.sp,
                lineHeight = 16.5.sp,
                color = lsColors.textSecondary
            )
        }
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
