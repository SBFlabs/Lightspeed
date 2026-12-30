package com.sbf.lightspeed.settings

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle

private const val SBF_SUPPORT_EMAIL = "sbflabs@gmail.com"
internal const val GMD_PLAY_STORE_URL = "https://play.google.com/store/apps/details?id=com.goodmooddroid.gestures"
internal const val GMD_XDA_THREAD_URL = "https://xdaforums.com/t/app-12-17-gmd-gestures-is-back-after-10-years-major-2026-rewrite-shizuku.1535740/"

private data class CreditProjectEntry(
    val name: String,
    val tag: String? = null,
    val note: String? = null,
    val primaryUrl: String? = null,
    val links: List<Pair<String, String>> = emptyList()
)

/** Opens the user's email app pre-addressed to SBF Labs; falls back to copying the address. */
internal fun openSbfSupportEmail(context: Context, versionLine: String) {
    val intent = Intent(Intent.ACTION_SENDTO).apply {
        data = Uri.parse("mailto:$SBF_SUPPORT_EMAIL")
        putExtra(Intent.EXTRA_EMAIL, arrayOf(SBF_SUPPORT_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, "Lightspeed Support ($versionLine)")
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }
    try {
        context.startActivity(intent)
    } catch (_: ActivityNotFoundException) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("SBF Labs Email", SBF_SUPPORT_EMAIL))
        Toast.makeText(context, lsString(R.string.about_no_email_copied), Toast.LENGTH_SHORT).show()
    } catch (_: Exception) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        clipboard?.setPrimaryClip(ClipData.newPlainText("SBF Labs Email", SBF_SUPPORT_EMAIL))
        Toast.makeText(context, lsString(R.string.about_no_email_copied), Toast.LENGTH_SHORT).show()
    }
}

/** Opens an external project/store URL via standard ACTION_VIEW (zero INTERNET permission). */
internal fun openExternalCreditUrl(context: Context, url: String) {
    CentralCommandOverlayHost.dismiss()
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        // Best effort when no browser/store handler is installed.
    }
}

/**
 * Categorized Credits & Acknowledgments dialog.
 * Top slot stays reserved for the opt-in Infinity Founders homage (v1.5.2), followed by a crisp
 * 3-section structure: Ethos -> Community Inspirations & Standalone Picks -> Shizuku & Distribution.
 */
@Composable
fun LightspeedCreditsDialog(onDismiss: () -> Unit) {
    val lsColors = LightspeedStyle.colors
    val primary = MaterialTheme.colorScheme.primary
    val context = LocalContext.current

    DeckDialog(
        onDismissRequest = onDismiss,
        scrollable = false,
        title = {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.WorkspacePremium,
                    contentDescription = null,
                    tint = primary,
                    modifier = Modifier.size(19.dp)
                )
                Text(
                    text = lsString(R.string.about_credits_title),
                    fontWeight = FontWeight.Bold
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 430.dp)
                    .verticalScrollWithEdgeFade(topFeatherDp = 20.dp, bottomFeatherDp = 22.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Top Slot: Opt-in Infinity Founders Homage (v1.5.2 ready)
                CreditsNarrativeBlock(
                    title = lsString(R.string.about_credits_founders_title),
                    body = lsString(R.string.about_credits_founders_body),
                    accentTint = lsColors.accentGold,
                    leadingIcon = {
                        RocketFuelCanIcon(
                            modifier = Modifier.size(15.dp),
                            tint = lsColors.accentGold
                        )
                    }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)

                // Section 1: Ethos
                CreditsNarrativeBlock(
                    title = lsString(R.string.about_credits_sec_ethos),
                    body = lsString(R.string.about_credits_body_ethos),
                    accentTint = primary,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Default.Groups,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)

                // Section 2 Hero Heading: Community Inspirations & Standalone Picks
                CreditsNarrativeBlock(
                    title = lsString(R.string.about_credits_sec_cleanroom),
                    body = lsString(R.string.about_credits_body_cleanroom),
                    accentTint = primary,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Outlined.Explore,
                            contentDescription = null,
                            tint = primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                )

                // Category 1: Search & Browsers
                CreditsCategoryBlock(
                    icon = CreditsCategoryIcons.Search,
                    title = lsString(R.string.about_credits_cat_search),
                    accentTint = primary,
                    entries = listOf(
                        CreditProjectEntry(
                            name = "Quick Search",
                            links = listOf(
                                "GitHub" to "https://github.com/teja2495/quick-search",
                                "F-Droid" to "https://f-droid.org/packages/com.tk.quicksearch/",
                                "Play Store" to "https://play.google.com/store/apps/details?id=com.tk.quicksearch"
                            )
                        ),
                        CreditProjectEntry(
                            name = "WebLibre",
                            tag = "Gecko / Firefox-based",
                            links = listOf(
                                "GitHub" to "https://github.com/FaFre/WebLibre",
                                "F-Droid" to "https://f-droid.org/packages/eu.weblibre.gecko/",
                                "Play Store" to "https://play.google.com/store/apps/details?id=eu.weblibre.gecko"
                            )
                        ),
                        CreditProjectEntry(
                            name = "Brave",
                            tag = "Chromium",
                            note = lsString(R.string.about_credits_note_brave),
                            links = listOf(
                                "GitHub" to "https://github.com/brave/brave-browser",
                                "Play Store" to "https://play.google.com/store/apps/details?id=com.brave.browser"
                            )
                        )
                    ),
                    onOpenUrl = { openExternalCreditUrl(context, it) }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)

                // Category 2: Privacy, Security & Debloating (alphabetical)
                CreditsCategoryBlock(
                    icon = CreditsCategoryIcons.Shield,
                    title = lsString(R.string.about_credits_cat_privacy),
                    accentTint = primary,
                    entries = listOf(
                        CreditProjectEntry(
                            name = "Canta",
                            links = listOf(
                                "GitHub" to "https://github.com/samolego/Canta",
                                "F-Droid" to "https://f-droid.org/packages/io.github.samolego.canta/",
                                "Play Store" to "https://play.google.com/store/apps/details?id=io.github.samolego.canta"
                            )
                        ),
                        CreditProjectEntry(
                            name = "Droynis",
                            links = listOf(
                                "GitHub" to "https://github.com/capitan0n/droynis",
                                "F-Droid" to "https://f-droid.org/packages/io.github.capitan0n.droynis/"
                            )
                        ),
                        CreditProjectEntry(
                            name = "InviZible Pro",
                            links = listOf(
                                "GitHub" to "https://github.com/Gedsh/InviZible",
                                "F-Droid" to "https://f-droid.org/packages/pan.alexander.tordnscrypt.stable/",
                                "Play Store" to "https://play.google.com/store/apps/details?id=pan.alexander.tordnscrypt.stable"
                            )
                        ),
                        CreditProjectEntry(
                            name = "Privamatic",
                            links = listOf(
                                "GitHub" to "https://github.com/techtrest/privamatic",
                                "F-Droid" to "https://f-droid.org/packages/com.techtrest.privamatic/"
                            )
                        )
                    ),
                    onOpenUrl = { openExternalCreditUrl(context, it) }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)

                // Category 3: Audio & Routing (alphabetical)
                CreditsCategoryBlock(
                    icon = CreditsCategoryIcons.AudioWaves,
                    title = lsString(R.string.about_credits_cat_audio),
                    accentTint = primary,
                    entries = listOf(
                        CreditProjectEntry(
                            name = "Android Realtime Voice Isolation",
                            links = listOf(
                                "GitHub" to "https://github.com/sk2andy/android-realtime-voice-isolation"
                            )
                        ),
                        CreditProjectEntry(
                            name = "SplitAudio",
                            links = listOf(
                                "GitHub" to "https://github.com/monarchsofchaos004-gif/splitaudio"
                            )
                        ),
                        CreditProjectEntry(
                            name = "Volume++",
                            links = listOf(
                                "GitHub" to "https://github.com/noel-digital-fan/volume_plus_plus"
                            )
                        )
                    ),
                    onOpenUrl = { openExternalCreditUrl(context, it) }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)

                // Category 4: Tools & System Control (alphabetical)
                CreditsCategoryBlock(
                    icon = CreditsCategoryIcons.Toolbox,
                    title = lsString(R.string.about_credits_cat_input),
                    accentTint = primary,
                    entries = listOf(
                        CreditProjectEntry(
                            name = "Essentials",
                            links = listOf(
                                "GitHub" to "https://github.com/sameerasw/essentials",
                                "Overcast" to "https://play.google.com/store/apps/details?id=com.sameerasw.overcast",
                                "Essential WatchFace" to "https://play.google.com/store/apps/details?id=com.sameerasw.essentials.watchface"
                            )
                        ),
                        CreditProjectEntry(
                            name = "GMD Gesture Control",
                            tag = "GMD Gestures",
                            note = lsString(R.string.about_credits_note_gmd),
                            links = listOf(
                                "Play Store" to GMD_PLAY_STORE_URL,
                                "XDA" to GMD_XDA_THREAD_URL
                            )
                        ),
                        CreditProjectEntry(
                            name = "Key Mapper",
                            links = listOf(
                                "GitHub" to "https://github.com/keymapperorg/KeyMapper",
                                "F-Droid" to "https://f-droid.org/packages/io.github.sds100.keymapper/",
                                "Play Store" to "https://play.google.com/store/apps/details?id=io.github.sds100.keymapper"
                            )
                        ),
                        CreditProjectEntry(
                            name = "MiXplorer",
                            links = listOf(
                                "Website" to "https://mixplorer.com/",
                                "Beta" to "https://mixplorer.com/beta/",
                                "Play Store (Silver)" to "https://play.google.com/store/apps/details?id=com.mixplorer.silver"
                            )
                        )
                    ),
                    onOpenUrl = { openExternalCreditUrl(context, it) }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.5f), thickness = 0.6.dp)

                // Section 3: Shizuku Ecosystem
                CreditsCategoryBlock(
                    icon = CreditsCategoryIcons.Terminal,
                    title = lsString(R.string.about_credits_cat_shizuku_dist),
                    accentTint = primary,
                    entries = listOf(
                        CreditProjectEntry(
                            name = "Shizuku API",
                            primaryUrl = "https://github.com/RikkaApps/Shizuku"
                        ),
                        CreditProjectEntry(
                            name = "Porter",
                            note = lsString(R.string.about_credits_note_porter),
                            primaryUrl = "https://github.com/d4rken-org/porter"
                        ),
                        CreditProjectEntry(
                            name = "Shevery",
                            note = lsString(R.string.about_credits_note_shizuku_next),
                            primaryUrl = "https://github.com/HmnDev-Tech/shevery"
                        ),
                        CreditProjectEntry(
                            name = "Shizuku-Next",
                            note = lsString(R.string.about_credits_note_shizuku_next),
                            primaryUrl = "https://github.com/rushiranpise/Shizuku-Next"
                        )
                    ),
                    onOpenUrl = { openExternalCreditUrl(context, it) }
                )

                HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)

                Text(
                    text = lsString(R.string.about_credits_disclaimer),
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    color = lsColors.textSecondary.copy(alpha = 0.78f)
                )
            }
        },
        confirmButton = {
            DeckButton(
                text = lsString(R.string.ls_close),
                onClick = onDismiss,
                isActive = true
            )
        }
    )
}

@Composable
private fun CreditsNarrativeBlock(
    title: String,
    body: String,
    accentTint: Color,
    footerLink: Pair<String, String>? = null,
    leadingIcon: @Composable () -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            leadingIcon()
            Text(
                text = title,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Bold,
                color = accentTint
            )
        }
        Text(
            text = body,
            fontSize = 12.sp,
            lineHeight = 17.sp,
            color = lsColors.textPrimary.copy(alpha = 0.88f)
        )
        if (footerLink != null) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { openExternalCreditUrl(context, footerLink.second) }
                    .padding(horizontal = 4.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = footerLink.first,
                    color = accentTint,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                    contentDescription = null,
                    tint = accentTint.copy(alpha = 0.85f),
                    modifier = Modifier.size(12.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CreditsCategoryBlock(
    icon: ImageVector,
    title: String,
    accentTint: Color,
    entries: List<CreditProjectEntry>,
    onOpenUrl: (String) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 2.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
            modifier = Modifier.padding(bottom = 4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(accentTint.copy(alpha = 0.12f)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentTint,
                    modifier = Modifier.size(22.dp)
                )
            }
            Text(
                text = title,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                fontWeight = FontWeight.Bold,
                color = accentTint
            )
        }

        entries.forEach { entry ->
            if (entry.links.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    if (entry.links.size > 1) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = entry.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = lsColors.textPrimary
                            )
                            if (!entry.tag.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(5.dp))
                                        .background(lsColors.textPrimary.copy(alpha = 0.08f))
                                        .padding(horizontal = 6.dp, vertical = 1.dp)
                                ) {
                                    Text(
                                        text = entry.tag,
                                        fontSize = 9.5.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = lsColors.textSecondary,
                                        maxLines = 1,
                                        softWrap = false
                                    )
                                }
                            }
                        }
                        FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            entry.links.forEach { (label, url) ->
                                Row(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .clickable { onOpenUrl(url) }
                                        .padding(horizontal = 3.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                                ) {
                                    Text(
                                        text = label,
                                        color = accentTint,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                        contentDescription = null,
                                        tint = accentTint.copy(alpha = 0.8f),
                                        modifier = Modifier.size(11.dp)
                                    )
                                }
                            }
                        }
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = entry.name,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = lsColors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false).padding(end = 8.dp)
                            )
                            val (label, url) = entry.links.first()
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { onOpenUrl(url) }
                                    .padding(horizontal = 3.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = label,
                                    color = accentTint,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                                    contentDescription = null,
                                    tint = accentTint.copy(alpha = 0.8f),
                                    modifier = Modifier.size(11.dp)
                                )
                            }
                        }
                    }
                    if (!entry.note.isNullOrBlank()) {
                        Text(
                            text = entry.note,
                            fontSize = 11.sp,
                            lineHeight = 14.5.sp,
                            color = lsColors.textSecondary
                        )
                    }
                }
            } else if (entry.primaryUrl != null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenUrl(entry.primaryUrl) }
                        .padding(horizontal = 4.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = entry.name,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = lsColors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!entry.note.isNullOrBlank()) {
                            Text(
                                text = entry.note,
                                fontSize = 10.5.sp,
                                lineHeight = 14.sp,
                                color = lsColors.textSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.OpenInNew,
                        contentDescription = null,
                        tint = accentTint.copy(alpha = 0.85f),
                        modifier = Modifier.size(13.dp)
                    )
                }
            }
        }
    }
}

/** Open-Source Licenses dialog with smooth top/bottom alpha-fade scroll feathering. */
@Composable
fun OpenSourceLicensesDialog(onDismiss: () -> Unit) {
    val lsColors = LightspeedStyle.colors
    DeckDialog(
        onDismissRequest = onDismiss,
        scrollable = false,
        title = {
            Text(
                text = lsString(R.string.about_oss_title),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScrollWithEdgeFade(topFeatherDp = 20.dp, bottomFeatherDp = 22.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = "AndroidX & Jetpack Compose\nCopyright (c) The Android Open Source Project\nLicensed under the Apache License, Version 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "LSPosed AndroidHiddenApiBypass\nCopyright (c) 2021-2025 LSPosed\nLicensed under the Apache License, Version 2.0\nhttps://www.apache.org/licenses/LICENSE-2.0",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "Shizuku API & Provider\nCopyright (c) 2021 RikkaW\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "SplitAudio\nCopyright (c) 2026 splitaudio contributors\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "android-realtime-voice-isolation & GTCRN\nCopyright (c) 2026 André Naumann / Copyright (c) 2024 Rong Xiaobin\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "Microsoft ONNX Runtime\nCopyright (c) Microsoft Corporation\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "Volume++\nCopyright (c) 2026 noel-digital-fan\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "Essentials\nCopyright (c) 2025 Sameera Sandakelum\nLicensed under the MIT License.",
                    fontSize = 11.5.sp,
                    color = lsColors.textPrimary
                )
                Text(
                    text = "MIT License Notice:\nPermission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the \"Software\"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:\n\nThe above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.\n\nTHE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.",
                    fontSize = 10.sp,
                    lineHeight = 14.sp,
                    color = lsColors.textSecondary
                )
                Spacer(modifier = Modifier.size(2.dp))
            }
        },
        confirmButton = {
            DeckButton(
                text = lsString(R.string.ls_close),
                onClick = onDismiss,
                isActive = true
            )
        }
    )
}
