package com.sbf.lightspeed.search

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.graphics.drawable.toBitmap
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedIconManager
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object SearchIconCache {
    val cache = LruCache<String, ImageBitmap>(80)
}

@Composable
internal fun rememberAppIcon(packageName: String): ImageBitmap? {
    val context = LocalContext.current
    var icon by remember(packageName) { mutableStateOf(SearchIconCache.cache.get(packageName)) }
    LaunchedEffect(packageName) {
        if (icon == null) {
            icon = withContext(Dispatchers.IO) { loadIcon(context, packageName) }
        }
    }
    return icon
}

private fun loadIcon(context: Context, packageName: String): ImageBitmap? = try {
    LightspeedIconManager.getIconDrawable(context, packageName)?.toBitmap(96, 96)?.asImageBitmap()
        ?.also { SearchIconCache.cache.put(packageName, it) }
} catch (_: Exception) {
    null
}

/**
 * Unified result column. Row 0 is Slot #1 (always the active engine: full name + live full URL preview and
 * the target of IME Enter). Below it: optional math row, then in-memory app matches.
 */
@Composable
fun SearchResultsList(
    listState: LazyListState,
    engine: SearchEngine,
    query: String,
    mathResult: String?,
    apps: List<SearchIndexEntry>,
    focusedRow: Int,
    onFireRow: (Int) -> Unit
) {
    val lsColors = LightspeedStyle.colors
    val rows = 1 + (if (mathResult != null) 1 else 0) + apps.size
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        contentPadding = PaddingValues(vertical = 6.dp)
    ) {
        itemsIndexed(List(rows) { it }, key = { _, i -> i }) { _, i ->
            val mathOffset = if (mathResult != null) 1 else 0
            when {
                i == 0 -> ResultRowShell(focused = focusedRow == 0, isPrimarySlot = true, onClick = { onFireRow(0) }) {
                    EngineBadge(engine.alias, highlighted = true, size = 38.dp)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(engine.name, color = lsColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            engine.previewUrl(query),
                            color = lsColors.textSecondary,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                mathResult != null && i == 1 -> ResultRowShell(focused = focusedRow == 1, isPrimarySlot = false, onClick = { onFireRow(1) }) {
                    Column(Modifier.weight(1f)) {
                        Text("= $mathResult", color = lsColors.textPrimary, fontWeight = FontWeight.Bold, fontSize = 18.sp, maxLines = 1)
                        Text(lsString(R.string.search_tap_to_copy), color = lsColors.textSecondary, fontSize = 12.sp)
                    }
                }
                else -> {
                    val entry = apps[i - 1 - mathOffset]
                    ResultRowShell(focused = focusedRow == i, isPrimarySlot = false, onClick = { onFireRow(i) }) {
                        val icon = rememberAppIcon(entry.packageName)
                        Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                            if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(32.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(entry.label, color = lsColors.textPrimary, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(entry.packageName, color = lsColors.textSecondary, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (i == 0 && rows > 1) {
                HorizontalDivider(color = lsColors.borderSubtle, thickness = 0.7.dp, modifier = Modifier.padding(vertical = 3.dp))
            }
        }
        if (rows == 1) {
            item(key = "empty") {
                Text(
                    lsString(R.string.search_no_apps),
                    color = lsColors.textSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun ResultRowShell(
    focused: Boolean,
    isPrimarySlot: Boolean,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    val shape = RoundedCornerShape(12.dp)
    val bg = when {
        focused -> colors.primary.copy(alpha = 0.18f)
        isPrimarySlot -> lsColors.textPrimary.copy(alpha = 0.06f)
        else -> Color.Transparent
    }
    val borderColor = when {
        focused -> colors.primary.copy(alpha = 0.55f)
        isPrimarySlot -> lsColors.borderSubtle
        else -> Color.Transparent
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(bg)
            .then(if (borderColor != Color.Transparent) Modifier.border(0.8.dp, borderColor, shape) else Modifier)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        CompositionLocalProvider(LocalContentColor provides lsColors.textPrimary) {
            content()
        }
    }
}

/** 1-3 compact vertical history rows (never a horizontal strip). */
@Composable
fun SearchHistoryRows(entries: List<String>, onPick: (String) -> Unit) {
    val lsColors = LightspeedStyle.colors
    Column(Modifier.fillMaxWidth().padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        entries.forEach { entry ->
            Text(
                entry,
                color = lsColors.textSecondary,
                fontSize = 14.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { onPick(entry) }
                    .padding(horizontal = 10.dp, vertical = 7.dp)
            )
        }
    }
}
