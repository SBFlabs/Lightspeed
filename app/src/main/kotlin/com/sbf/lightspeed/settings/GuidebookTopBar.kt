package com.sbf.lightspeed.settings

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedLocaleEngine
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Slim Action-Selection-Menu-style search bar with Lightspeed's themed [DeckThemedDropdownMenu]
 * flyout integrated on the trailing edge (Right for right-handed / LTR, mirrored to Left for RTL):
 *   [ 🔍 Search…                  × | Chapters ▾ ]
 *
 * Clearly separates the 4 Chapters (with per-chapter icons, counts & active checkmark) from the
 * Quick Links section (XDA Thread, README, Welcome — each with its own icon) using the active
 * 13-theme / Material 3 / Glass Lava optical engine.
 */
@Composable
internal fun GuidebookSearchAndMenuBar(
    context: Context,
    searchQuery: String,
    onQueryChange: (String) -> Unit,
    selectedCategory: GuidebookCategory,
    onSelectCategory: (GuidebookCategory) -> Unit,
    onReplayWelcome: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val pillShape = RoundedCornerShape(11.dp)

    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(38.dp)
            .clip(pillShape)
            .background(lsColors.textPrimary.copy(alpha = 0.055f))
            .border(0.8.dp, lsColors.textPrimary.copy(alpha = 0.13f), pillShape)
            .padding(start = 10.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.Search,
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(16.dp)
        )
        Box(
            modifier = Modifier.weight(1f),
            contentAlignment = Alignment.CenterStart
        ) {
            if (searchQuery.isEmpty()) {
                Text(
                    text = lsString(R.string.ls_guidebook_search),
                    color = lsColors.textPrimary.copy(alpha = 0.44f),
                    fontSize = 12.2.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            BasicTextField(
                value = searchQuery,
                onValueChange = onQueryChange,
                singleLine = true,
                cursorBrush = SolidColor(primary),
                textStyle = TextStyle(
                    color = lsColors.textPrimary,
                    fontSize = 12.5.sp
                ),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (searchQuery.isNotEmpty()) {
            Box(
                modifier = Modifier
                    .size(22.dp)
                    .clip(CircleShape)
                    .clickable { onQueryChange("") },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Close,
                    contentDescription = lsString(R.string.ls_close),
                    tint = lsColors.textPrimary.copy(alpha = 0.65f),
                    modifier = Modifier.size(14.dp)
                )
            }
        }

        // End-aligned themed flyout button: Right in LTR (right-handed), Left in RTL (left-handed).
        GuidebookIntegratedFlyoutButton(
            context = context,
            selectedCategory = selectedCategory,
            onSelectCategory = onSelectCategory,
            onReplayWelcome = onReplayWelcome
        )
    }
}

private fun iconForChapter(cat: GuidebookCategory): ImageVector = when (cat) {
    GuidebookCategory.LAUNCH -> Icons.Default.SwapVert
    GuidebookCategory.GESTURES -> Icons.Default.TouchApp
    GuidebookCategory.DECKS -> Icons.Default.Tune
    GuidebookCategory.SYSTEM -> Icons.Default.Shield
}

@Composable
private fun GuidebookIntegratedFlyoutButton(
    context: Context,
    selectedCategory: GuidebookCategory,
    onSelectCategory: (GuidebookCategory) -> Unit,
    onReplayWelcome: (() -> Unit)?
) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val count = GUIDEBOOK_ENTRIES.count { it.category == selectedCategory }
    val shape = RoundedCornerShape(8.dp)
    var menuExpanded by remember { mutableStateOf(false) }

    val githubPainter = painterResource(id = R.drawable.ic_github)
    val linkPainter = rememberVectorPainter(Icons.AutoMirrored.Filled.OpenInNew)
    val replayPainter = rememberVectorPainter(Icons.Default.PlayArrow)

    Box(
        modifier = Modifier
            .fillMaxHeight()
            .padding(vertical = 4.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxHeight()
                .clip(shape)
                .background(primary)
                .clickable {
                    LightspeedHapticEngine.tick(context)
                    menuExpanded = true
                }
                .padding(start = 8.dp, end = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = iconForChapter(selectedCategory),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(13.dp)
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = lsString(selectedCategory.labelRes),
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
                maxLines = 1,
                softWrap = false
            )
            Spacer(modifier = Modifier.width(4.dp))
            Text(
                text = count.toString(),
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary.copy(alpha = 0.85f)
            )
            Icon(
                imageVector = Icons.Default.ArrowDropDown,
                contentDescription = lsString(R.string.gb_chapters_menu),
                tint = MaterialTheme.colorScheme.onPrimary,
                modifier = Modifier.size(17.dp)
            )
        }

        DeckThemedDropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false }
        ) {
            // Section 1: Chapters
            Text(
                text = lsString(R.string.gb_chapters_menu).uppercase(),
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = lsColors.textSecondary.copy(alpha = 0.78f),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
            GuidebookCategory.entries.forEach { cat ->
                val isSelected = cat == selectedCategory
                val catCount = GUIDEBOOK_ENTRIES.count { it.category == cat }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (isSelected) primary.copy(alpha = 0.16f) else lsColors.textPrimary.copy(alpha = 0f))
                        .clickable {
                            menuExpanded = false
                            LightspeedHapticEngine.tick(context)
                            onSelectCategory(cat)
                        }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = iconForChapter(cat),
                        contentDescription = null,
                        tint = if (isSelected) primary else lsColors.textSecondary,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = lsString(cat.labelRes),
                        fontSize = 12.5.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                        color = if (isSelected) primary else lsColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = catCount.toString(),
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = if (isSelected) primary else lsColors.textSecondary
                    )
                    if (isSelected) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }

            HorizontalDivider(
                color = lsColors.textPrimary.copy(alpha = 0.12f),
                modifier = Modifier.padding(vertical = 6.dp, horizontal = 4.dp)
            )

            // Section 2: Quick Links & Actions
            Text(
                text = lsString(R.string.gb_menu_links_hdr).uppercase(),
                fontSize = 9.5.sp,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = lsColors.textSecondary.copy(alpha = 0.78f),
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
            )
            GuidebookMenuLinkRow(
                label = lsString(R.string.gb_xda_chip),
                icon = linkPainter,
                accent = lsColors.accentInfo,
                onClick = {
                    menuExpanded = false
                    LightspeedHapticEngine.tick(context)
                    openExternalUrl(context, "https://xdaforums.com/t/4804419/")
                }
            )
            GuidebookMenuLinkRow(
                label = lsString(R.string.gb_strip_readme_short),
                icon = githubPainter,
                accent = lsColors.accentInfo,
                onClick = {
                    menuExpanded = false
                    LightspeedHapticEngine.tick(context)
                    try {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(LightspeedLocaleEngine.readmeUrl()))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    } catch (_: Exception) {}
                }
            )
            if (onReplayWelcome != null) {
                GuidebookMenuLinkRow(
                    label = lsString(R.string.gb_strip_welcome_short),
                    icon = replayPainter,
                    accent = lsColors.accent,
                    onClick = {
                        menuExpanded = false
                        LightspeedHapticEngine.tick(context)
                        onReplayWelcome()
                    }
                )
            }
        }
    }
}

@Composable
private fun GuidebookMenuLinkRow(
    label: String,
    icon: Painter,
    accent: androidx.compose.ui.graphics.Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            painter = icon,
            contentDescription = null,
            tint = accent,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = accent,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
    }
}
