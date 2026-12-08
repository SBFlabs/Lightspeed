package com.sbf.lightspeed.settings

import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.lsString

import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Launch
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDownload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Warning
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.system.BuildVerificationState
import com.sbf.lightspeed.system.DistributionVerifier
import com.sbf.lightspeed.system.SignatureStatus
import com.sbf.lightspeed.ui.theme.LightspeedStyle

/**
 * Resolves a calm, localized label for the verified APK install origin.
 */
internal fun resolveInstallOriginLabel(origin: com.sbf.lightspeed.system.InstallOrigin): String = when (origin) {
    com.sbf.lightspeed.system.InstallOrigin.DIRECT_SIDELOAD -> lsString(R.string.bver_origin_sideload)
    com.sbf.lightspeed.system.InstallOrigin.THIRD_PARTY_STORE -> lsString(R.string.bver_origin_third_party)
    else -> origin.displayName
}

/**
 * 12-Theme DeckDialog showing offline APK signing status, install origin, and
 * links to Lightspeed's approved distribution channels (GitHub, Obtainium, ShizuStore, Orion Store).
 */
@Composable
fun BuildVerificationDialog(
    context: Context,
    verification: BuildVerificationState,
    onDismiss: () -> Unit
) {
    val lsColors = LightspeedStyle.colors

    DeckDialog(
        onDismissRequest = onDismiss,
        scrollable = false,
        title = {
            Text(
                text = lsString(R.string.about_verify_title),
                fontWeight = FontWeight.Bold,
                fontSize = 15.sp,
                color = lsColors.textPrimary
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp)
                    .verticalScrollWithEdgeFade(topFeatherDp = 20.dp, bottomFeatherDp = 22.dp)
                    .padding(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SignatureStatusBanner(
                    verification = verification,
                    onCopyFingerprint = {
                        DistributionVerifier.copyToClipboard(
                            context = context,
                            label = lsString(R.string.bver_sha_label),
                            text = verification.actualCertSha256
                        )
                        Toast.makeText(context, lsString(R.string.bver_sha_copied), Toast.LENGTH_SHORT).show()
                    }
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 2.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = lsString(R.string.bver_origin),
                        fontSize = 12.sp,
                        color = lsColors.textSecondary
                    )
                    Text(
                        text = resolveInstallOriginLabel(verification.installOrigin),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (verification.installOrigin.isOfficialClient) {
                            lsColors.accentOk
                        } else {
                            lsColors.textPrimary
                        }
                    )
                }

                if (verification.signatureStatus == SignatureStatus.OFFICIAL_RELEASE &&
                    !verification.installOrigin.isOfficialClient
                ) {
                    Text(
                        text = lsString(R.string.bver_genuine_note),
                        fontSize = 11.5.sp,
                        lineHeight = 16.sp,
                        color = lsColors.textSecondary,
                        modifier = Modifier.padding(horizontal = 2.dp)
                    )
                }

                HorizontalDivider(
                    color = lsColors.borderSubtle.copy(alpha = 0.55f),
                    thickness = 0.6.dp
                )

                Text(
                    text = lsString(R.string.bver_channels),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(top = 2.dp)
                )

                Column(modifier = Modifier.fillMaxWidth()) {
                    OfficialSourceRow(
                        icon = Icons.Default.Code,
                        title = lsString(R.string.bver_gh_title),
                        subtitle = lsString(R.string.bver_gh_sub),
                        onClick = {
                            DistributionVerifier.openUriWithFallback(
                                context = context,
                                primaryUri = DistributionVerifier.GITHUB_RELEASES_URL
                            )
                        }
                    )
                    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                    OfficialSourceRow(
                        icon = Icons.Default.CloudDownload,
                        title = "Obtainium",
                        subtitle = lsString(R.string.bver_obt_sub),
                        onClick = {
                            DistributionVerifier.openUriWithFallback(
                                context = context,
                                primaryUri = DistributionVerifier.OBTAINIUM_DEEP_LINK,
                                fallbackUri = DistributionVerifier.OBTAINIUM_WEB_URL,
                                clipboardFallbackText = DistributionVerifier.GITHUB_REPO_URL
                            )
                        }
                    )
                    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                    OfficialSourceRow(
                        icon = Icons.Default.Shield,
                        title = "ShizuStore",
                        subtitle = lsString(R.string.bver_shizu_sub),
                        onClick = {
                            DistributionVerifier.openUriWithFallback(
                                context = context,
                                primaryUri = DistributionVerifier.SHIZUSTORE_DEEP_LINK,
                                fallbackUri = DistributionVerifier.SHIZUSTORE_WEB_URL
                            )
                        }
                    )
                    HorizontalDivider(color = lsColors.borderSubtle.copy(alpha = 0.45f), thickness = 0.5.dp)
                    OfficialSourceRow(
                        icon = Icons.Default.CheckCircle,
                        title = lsString(R.string.bver_orion_title),
                        subtitle = lsString(R.string.bver_orion_sub),
                        onClick = {
                            DistributionVerifier.openUriWithFallback(
                                context = context,
                                primaryUri = DistributionVerifier.ORION_STORE_URL
                            )
                        }
                    )
                }
            }
        },
        confirmButton = {
            DeckButton(
                text = lsString(R.string.cc_common_close),
                onClick = onDismiss,
                isActive = true
            )
        }
    )
}

@Composable
private fun SignatureStatusBanner(
    verification: BuildVerificationState,
    onCopyFingerprint: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val statusTone: Color
    val statusIcon: ImageVector
    val statusTitle: String
    val statusDetail: String

    when (verification.signatureStatus) {
        SignatureStatus.OFFICIAL_RELEASE -> {
            statusTone = lsColors.accentOk
            statusIcon = Icons.Default.CheckCircle
            statusTitle = lsString(R.string.bver_official_t)
            statusDetail = lsString(R.string.bver_official_d)
        }
        SignatureStatus.NIGHTLY_DEV_BUILD -> {
            statusTone = lsColors.accent
            statusIcon = Icons.Default.Code
            statusTitle = lsString(R.string.bver_nightly_t)
            statusDetail = lsString(R.string.bver_nightly_d)
        }
        SignatureStatus.CUSTOM_OR_UNVERIFIED -> {
            statusTone = lsColors.accentWarn
            statusIcon = Icons.Default.Warning
            statusTitle = lsString(R.string.bver_custom_t)
            statusDetail = lsString(R.string.bver_custom_d)
        }
    }

    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(statusTone.copy(alpha = 0.13f))
            .border(0.9.dp, statusTone.copy(alpha = 0.42f), shape)
            .clickable { onCopyFingerprint() }
            .padding(11.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        Icon(
            imageVector = statusIcon,
            contentDescription = null,
            tint = statusTone,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(19.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = statusTitle,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = lsColors.textPrimary
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = statusDetail,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = lsColors.textSecondary
            )
            Spacer(modifier = Modifier.height(5.dp))
            Text(
                text = "SHA-256: ${verification.actualCertSha256}",
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                color = statusTone
            )
        }
        Icon(
            imageVector = Icons.Default.ContentCopy,
            contentDescription = "Copy SHA-256 fingerprint",
            tint = statusTone,
            modifier = Modifier
                .padding(top = 2.dp)
                .size(16.dp)
        )
    }
}

@Composable
private fun OfficialSourceRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable { onClick() }
            .padding(horizontal = 4.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = lsColors.textPrimary
            )
            Text(
                text = subtitle,
                fontSize = 11.5.sp,
                lineHeight = 15.sp,
                color = lsColors.textSecondary
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.Launch,
            contentDescription = "Open $title",
            tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
            modifier = Modifier.size(15.dp)
        )
    }
}
