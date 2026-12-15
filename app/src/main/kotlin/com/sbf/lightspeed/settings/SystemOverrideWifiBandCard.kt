package com.sbf.lightspeed.settings

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.BuildConfig
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.LightspeedWifiBandEngine
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Direct-access Wi-Fi Band Lock control inside System Override (Auto / 5 GHz Only / 2.4 GHz Only).
 * Uses Shizuku + Android 12+ Coex unsafe-channel guard with zero manifest network permissions.
 */
@Composable
internal fun SystemOverrideWifiBandCard(
    context: Context,
    prefs: SharedPreferences,
    isShizukuActive: Boolean,
    scope: CoroutineScope
) {
    val lsColors = LightspeedStyle.colors
    val isApiSupported = remember { LightspeedWifiBandEngine.isSupported() }
    val isInteractive = isApiSupported && isShizukuActive

    var selectedMode by remember {
        mutableStateOf(
            prefs.getString(
                LightspeedPreferences.KEY_WIFI_BAND_LOCK_MODE,
                LightspeedPreferences.WIFI_BAND_MODE_AUTO
            ) ?: LightspeedPreferences.WIFI_BAND_MODE_AUTO
        )
    }
    var liveInfo by remember { mutableStateOf(LightspeedWifiBandEngine.LiveWifiBandInfo(null, null)) }
    var statusNote by remember { mutableStateOf<String?>(null) }
    var statusIsError by remember { mutableStateOf(false) }

    LaunchedEffect(isShizukuActive) {
        if (isShizukuActive) {
            liveInfo = withContext(Dispatchers.IO) {
                LightspeedWifiBandEngine.readLiveWifiBandInfo()
            }
        } else {
            liveInfo = LightspeedWifiBandEngine.LiveWifiBandInfo(null, null)
        }
    }

    val applied5gMsg = lsString(R.string.sys_wifi_band_applied_5g)
    val applied24gMsg = lsString(R.string.sys_wifi_band_applied_24g)
    val appliedAutoMsg = lsString(R.string.sys_wifi_band_applied_auto)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.04f))
            .border(0.8.dp, lsColors.textPrimary.copy(alpha = 0.09f), RoundedCornerShape(12.dp))
            .padding(11.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Wifi,
                contentDescription = null,
                tint = if (isInteractive) lsColors.accentInfo else lsColors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lsString(R.string.sys_wifi_band_title),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = lsColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (NightlyFeatures.IS_WIFI_BAND_LOCK_TAGGED_NIGHTLY && BuildConfig.DEBUG) {
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(4.dp))
                                .background(lsColors.accent.copy(alpha = 0.14f))
                                .padding(horizontal = 5.dp, vertical = 1.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = NightlyFeatures.BADGE_SUFFIX.trim(),
                                fontSize = 8.5.sp,
                                fontWeight = FontWeight.Bold,
                                color = lsColors.accent,
                                maxLines = 1,
                                softWrap = false
                            )
                        }
                    }
                }
                Text(
                    text = lsString(R.string.sys_wifi_band_sub),
                    fontSize = 9.5.sp,
                    lineHeight = 13.sp,
                    color = lsColors.textSecondary
                )
            }
            liveInfo.bandLabel?.let { band ->
                val pillColor = if (band.startsWith("5") || band.startsWith("6")) lsColors.accentOk else lsColors.accentWarn
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(pillColor.copy(alpha = 0.14f))
                        .border(0.6.dp, pillColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                        .clickable {
                            LightspeedHapticEngine.tick(context)
                            CentralCommandOverlayHost.dismiss()
                            try {
                                val panelIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                                    Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                } else {
                                    Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(panelIntent)
                            } catch (_: Exception) {
                                try {
                                    context.startActivity(
                                        Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                    )
                                } catch (_: Exception) {}
                            }
                        }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                ) {
                    Text(
                        text = band,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Bold,
                        color = pillColor,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }

        Box(modifier = Modifier.fillMaxWidth().alpha(if (isInteractive) 1f else 0.45f)) {
            DeckSegmentedRow(
                options = listOf(
                    LightspeedPreferences.WIFI_BAND_MODE_AUTO to lsString(R.string.sys_wifi_band_auto),
                    LightspeedPreferences.WIFI_BAND_MODE_5GHZ to lsString(R.string.sys_wifi_band_5g),
                    LightspeedPreferences.WIFI_BAND_MODE_24GHZ to lsString(R.string.sys_wifi_band_24g)
                ),
                selectedKey = selectedMode,
                onSelect = { nextMode ->
                    if (!isInteractive) return@DeckSegmentedRow
                    LightspeedHapticEngine.tick(context)
                    selectedMode = nextMode
                    LightspeedWifiBandEngine.saveMode(context, nextMode)
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            LightspeedWifiBandEngine.applyMode(nextMode)
                        }
                        if (result.success) {
                            statusIsError = false
                            statusNote = when (nextMode) {
                                LightspeedPreferences.WIFI_BAND_MODE_5GHZ -> applied5gMsg
                                LightspeedPreferences.WIFI_BAND_MODE_24GHZ -> applied24gMsg
                                else -> appliedAutoMsg
                            }
                            delay(1500L)
                            liveInfo = withContext(Dispatchers.IO) {
                                LightspeedWifiBandEngine.readLiveWifiBandInfo()
                            }
                        } else {
                            statusIsError = true
                            statusNote = result.detail
                        }
                    }
                }
            )
        }

        val footerText = when {
            !isApiSupported -> lsString(R.string.sys_wifi_band_api_needed)
            !isShizukuActive -> lsString(R.string.sys_wifi_band_shizuku_needed)
            !statusNote.isNullOrBlank() -> statusNote
            else -> null
        }
        if (!footerText.isNullOrBlank()) {
            Text(
                text = footerText,
                fontSize = 9.5.sp,
                color = when {
                    statusIsError || !isInteractive -> MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
                    else -> lsColors.accentOk
                }
            )
        }
    }
}
