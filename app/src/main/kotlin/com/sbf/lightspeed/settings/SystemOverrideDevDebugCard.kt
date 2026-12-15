package com.sbf.lightspeed.settings

import android.content.Context
import android.content.pm.PackageManager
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DeveloperMode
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
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.ElevatedTaskCloser
import com.sbf.lightspeed.system.LightspeedHapticEngine
import com.sbf.lightspeed.system.LightspeedMasterCutoff
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Developer & Debugging Quick Toggles card inside System Override.
 * Uses permanent `WRITE_SECURE_SETTINGS` first (works even when Shizuku is offline),
 * with Shizuku shell fallback. Includes a live clickable SHIZUKU status pill in the header
 * that toggles Shizuku-Next / Shevery if a Tile Cloak token is configured, or shows a
 * dismissable inline info bubble explaining how to configure it.
 */
@Composable
internal fun SystemOverrideDevDebugCard(
    context: Context,
    isShizukuActive: Boolean,
    scope: CoroutineScope
) {
    val lsColors = LightspeedStyle.colors
    var devOptionsOn by remember { mutableStateOf(false) }
    var usbDebugOn by remember { mutableStateOf(false) }
    var wifiDebugOn by remember { mutableStateOf(false) }
    var liveShizuku by remember(isShizukuActive) { mutableStateOf(isShizukuActive) }
    var showTokenHint by remember { mutableStateOf(false) }

    val hasWriteSecure = remember(context) {
        context.checkSelfPermission(android.Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED
    }
    val canToggleFlags = hasWriteSecure || liveShizuku

    fun readGlobalFlag(key: String): Boolean = try {
        Settings.Global.getInt(context.contentResolver, key, 0) == 1
    } catch (e: Exception) {
        logSwallowed("SystemOverrideDevDebugCard", "readGlobalFlag:$key", e)
        false
    }

    LaunchedEffect(isShizukuActive) {
        liveShizuku = isShizukuActive
        val (dev, usb, wifi) = withContext(Dispatchers.IO) {
            Triple(
                readGlobalFlag("development_settings_enabled"),
                readGlobalFlag("adb_enabled"),
                readGlobalFlag("adb_wifi_enabled")
            )
        }
        devOptionsOn = dev
        usbDebugOn = usb
        wifiDebugOn = wifi
    }

    fun toggleSetting(key: String, nextValue: Boolean, applyLocal: (Boolean) -> Unit) {
        if (!canToggleFlags) return
        LightspeedHapticEngine.tick(context)
        applyLocal(nextValue)
        val intVal = if (nextValue) 1 else 0
        scope.launch {
            withContext(Dispatchers.IO) {
                var wrote = false
                if (hasWriteSecure) {
                    try {
                        wrote = Settings.Global.putInt(context.contentResolver, key, intVal)
                    } catch (e: Exception) {
                        logSwallowed("SystemOverrideDevDebugCard", "putInt:$key", e)
                    }
                }
                if (!wrote && ElevatedTaskCloser.isShizukuActive) {
                    try {
                        val proc = ElevatedTaskCloser.execShizukuArgv("settings", "put", "global", key, intVal.toString())
                        proc?.waitFor(2, java.util.concurrent.TimeUnit.SECONDS)
                        proc?.destroy()
                    } catch (e: Exception) {
                        logSwallowed("SystemOverrideDevDebugCard", "putGlobal:$key", e)
                    }
                }
            }
            delay(300L)
            val confirmed = withContext(Dispatchers.IO) { readGlobalFlag(key) }
            applyLocal(confirmed)
            delay(500L)
            liveShizuku = ElevatedTaskCloser.isShizukuActive
        }
    }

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
                imageVector = Icons.Default.DeveloperMode,
                contentDescription = null,
                tint = if (canToggleFlags) lsColors.accentWarn else lsColors.textSecondary,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = lsString(R.string.sys_dev_debug_title),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = lsColors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                }
                Text(
                    text = lsString(R.string.sys_dev_debug_sub),
                    fontSize = 9.5.sp,
                    lineHeight = 13.sp,
                    color = lsColors.textSecondary
                )
            }

            // Live clickable SHIZUKU status pill (mirrors Wi-Fi Band Lock's live band pill)
            val shizukuPillColor = if (liveShizuku) lsColors.accentOk else MaterialTheme.colorScheme.error
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(shizukuPillColor.copy(alpha = 0.14f))
                    .border(0.6.dp, shizukuPillColor.copy(alpha = 0.45f), RoundedCornerShape(6.dp))
                    .clickable {
                        LightspeedHapticEngine.tick(context)
                        val token = context.defaultPrefs()
                            .getString(LightspeedPreferences.KEY_CLOAK_SHIZUKU_TOGGLE_TOKEN, "")
                            ?.trim()
                            .orEmpty()
                        if (token.isEmpty()) {
                            showTokenHint = !showTokenHint
                        } else {
                            showTokenHint = false
                            val shouldStop = liveShizuku
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    LightspeedMasterCutoff.toggleShizukuForkWithSavedToken(context, stopServer = shouldStop)
                                }
                                delay(900L)
                                liveShizuku = ElevatedTaskCloser.isShizukuActive
                            }
                        }
                    }
                    .padding(horizontal = 6.dp, vertical = 3.dp)
            ) {
                Text(
                    text = if (liveShizuku) lsString(R.string.sys_shizuku_pill_ok) else lsString(R.string.sys_shizuku_pill_off),
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                    color = shizukuPillColor,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (showTokenHint) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(8.dp))
                    .background(lsColors.accentInfo.copy(alpha = 0.12f))
                    .border(0.7.dp, lsColors.accentInfo.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                    .clickable { showTokenHint = false }
                    .padding(horizontal = 9.dp, vertical = 7.dp)
            ) {
                Text(
                    text = lsString(R.string.sys_shizuku_token_info),
                    fontSize = 9.5.sp,
                    lineHeight = 13.5.sp,
                    color = lsColors.textPrimary
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (canToggleFlags) 1f else 0.45f),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            DevDebugTogglePill(
                label = lsString(R.string.sys_dev_opt_label),
                enabled = devOptionsOn,
                interactive = canToggleFlags,
                modifier = Modifier.weight(1f),
                onClick = {
                    toggleSetting("development_settings_enabled", !devOptionsOn) { devOptionsOn = it }
                }
            )
            DevDebugTogglePill(
                label = lsString(R.string.sys_usb_debug_label),
                enabled = usbDebugOn,
                interactive = canToggleFlags,
                modifier = Modifier.weight(1f),
                onClick = {
                    toggleSetting("adb_enabled", !usbDebugOn) { usbDebugOn = it }
                }
            )
            DevDebugTogglePill(
                label = lsString(R.string.sys_wifi_debug_label),
                enabled = wifiDebugOn,
                interactive = canToggleFlags,
                modifier = Modifier.weight(1f),
                onClick = {
                    toggleSetting("adb_wifi_enabled", !wifiDebugOn) { wifiDebugOn = it }
                }
            )
        }

        if (!canToggleFlags) {
            Text(
                text = lsString(R.string.sys_dev_debug_shizuku_needed),
                fontSize = 9.5.sp,
                lineHeight = 13.sp,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f)
            )
        }
    }
}

@Composable
private fun DevDebugTogglePill(
    label: String,
    enabled: Boolean,
    interactive: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val activeAccent = lsColors.accentOk
    val bg = if (enabled) activeAccent.copy(alpha = 0.14f) else lsColors.textPrimary.copy(alpha = 0.04f)
    val borderColor = if (enabled) activeAccent.copy(alpha = 0.55f) else lsColors.textPrimary.copy(alpha = 0.12f)
    val dotColor = if (enabled) activeAccent else lsColors.textSecondary.copy(alpha = 0.4f)
    val textColor = if (enabled) lsColors.textPrimary else lsColors.textSecondary

    Column(
        modifier = modifier
            .clip(RoundedCornerShape(9.dp))
            .background(bg)
            .border(0.8.dp, borderColor, RoundedCornerShape(9.dp))
            .clickable(enabled = interactive, onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Text(
                text = if (enabled) lsString(R.string.sys_toggle_on) else lsString(R.string.sys_toggle_off),
                fontSize = 8.5.sp,
                fontWeight = FontWeight.Bold,
                color = if (enabled) activeAccent else lsColors.textSecondary
            )
        }
        Text(
            text = label,
            fontSize = 10.sp,
            fontWeight = if (enabled) FontWeight.SemiBold else FontWeight.Medium,
            color = textColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
