package com.sbf.lightspeed.settings

import android.content.SharedPreferences
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.ScreenTimeExclusions
import com.sbf.lightspeed.system.lsString

/**
 * "Recommended" accordion at the top of the Screen Time Ignore Apps menu: granular Lightspeed
 * windows, default launcher, System UI and Settings. Unchecked by default; toggle on to exclude.
 */
@Composable
internal fun ScreenTimeRecommendedExclusions(prefs: SharedPreferences, onChanged: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    var excludedIds by remember { mutableStateOf(ScreenTimeExclusions.excludedGroupIds(prefs)) }
    val labels = mapOf(
        ScreenTimeExclusions.GROUP_LS_REFUELING to lsString(R.string.st_rec_ls_refueling),
        ScreenTimeExclusions.GROUP_LS_SETTINGS to lsString(R.string.st_rec_ls_settings),
        ScreenTimeExclusions.GROUP_LS_SEARCH to lsString(R.string.st_rec_ls_search),
        ScreenTimeExclusions.GROUP_LS_COCKPIT to lsString(R.string.st_rec_ls_cockpit),
        ScreenTimeExclusions.GROUP_LS_WIDGETS to lsString(R.string.st_rec_ls_widgets),
        ScreenTimeExclusions.GROUP_BROWSER_CUSTOM_TABS to lsString(R.string.st_rec_browser_custom_tabs),
        ScreenTimeExclusions.GROUP_BROWSER_PWAS to lsString(R.string.st_rec_browser_pwas),
        ScreenTimeExclusions.GROUP_CHAT_BUBBLES to lsString(R.string.st_rec_chat_bubbles),
        ScreenTimeExclusions.GROUP_LAUNCHER to lsString(R.string.st_rec_launcher),
        ScreenTimeExclusions.GROUP_SYSTEMUI to lsString(R.string.st_rec_systemui),
        ScreenTimeExclusions.GROUP_SETTINGS to lsString(R.string.st_rec_settings)
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { expanded = !expanded }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = if (excludedIds.isEmpty()) {
                    lsString(R.string.st_recommended_title)
                } else {
                    "${lsString(R.string.st_recommended_title)} (${excludedIds.size})"
                },
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
            Icon(
                imageVector = if (expanded) Icons.Default.KeyboardArrowUp else Icons.Default.KeyboardArrowDown,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (expanded) {
            Text(
                text = lsString(R.string.st_recommended_hint),
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp)
            )
            ScreenTimeExclusions.GROUP_IDS.forEach { id ->
                val excluded = id in excludedIds
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = labels[id].orEmpty(),
                        fontSize = 12.sp,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                    )
                    DeckSwitch(
                        checked = excluded,
                        onCheckedChange = { nowExcluded ->
                            ScreenTimeExclusions.setGroupExcluded(prefs, id, nowExcluded)
                            excludedIds = ScreenTimeExclusions.excludedGroupIds(prefs)
                            onChanged()
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.height(6.dp))
        }
    }
}
