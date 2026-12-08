package com.sbf.lightspeed.search

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.sbf.lightspeed.R
import com.sbf.lightspeed.settings.DeckButton
import com.sbf.lightspeed.settings.DeckDialog
import com.sbf.lightspeed.system.lsString
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.ui.theme.LightspeedStyle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** What the picker lists: apps able to open web links, or any launchable app (external search slot). */
enum class AppPickerMode { TARGET_BROWSER, LAUNCHABLE_APP }

data class PickerApp(val label: String, val packageName: String)

/** Non-affiliated community picks. Links open via ACTION_VIEW only (the app holds no INTERNET permission). */
data class RecommendedApp(
    val packageName: String,
    val name: String,
    val descRes: Int,
    val playUrl: String?,
    val fdroidUrl: String?,
    val githubUrl: String?,
    val showInBrowserPicker: Boolean
)

object RecommendedCommunityApps {
    private fun play(pkg: String) = "https://play.google.com/store/apps/details?id=$pkg"
    private fun fdroid(pkg: String) = "https://f-droid.org/packages/$pkg/"

    val all = listOf(
        RecommendedApp(
            "com.tk.quicksearch", "Quick Search", R.string.search_rec_quicksearch_desc,
            play("com.tk.quicksearch"), fdroid("com.tk.quicksearch"), "https://github.com/teja2495/quick-search",
            showInBrowserPicker = false
        ),
        RecommendedApp(
            "com.brave.browser", "Brave", R.string.search_rec_brave_desc,
            play("com.brave.browser"), null, null,
            showInBrowserPicker = true
        )
    )

    fun matchesInstalled(rec: RecommendedApp, app: PickerApp): Boolean = when (rec.packageName) {
        "com.tk.quicksearch" ->
            app.packageName == "com.tk.quicksearch" ||
                app.label.equals("Quick Search", ignoreCase = true)
        else ->
            app.packageName.startsWith(rec.packageName, ignoreCase = true)
    }

    fun isCommunityApp(app: PickerApp, mode: AppPickerMode): Boolean =
        forMode(mode).any { matchesInstalled(it, app) }

    fun forMode(mode: AppPickerMode): List<RecommendedApp> =
        if (mode == AppPickerMode.TARGET_BROWSER) all.filter { it.showInBrowserPicker } else all
}

private val FEATURED_RANK_PACKAGES = listOf(
    "com.google.android.googlequicksearchbox",
    "com.tk.quicksearch"
)

private fun targetRank(app: PickerApp, mode: AppPickerMode): Int {
    val featuredIdx = FEATURED_RANK_PACKAGES.indexOfFirst { pkg ->
        app.packageName.equals(pkg, ignoreCase = true) ||
            (pkg == "com.tk.quicksearch" && app.label.equals("Quick Search", ignoreCase = true))
    }
    if (featuredIdx >= 0) return featuredIdx
    if (RecommendedCommunityApps.isCommunityApp(app, mode)) return FEATURED_RANK_PACKAGES.size
    return FEATURED_RANK_PACKAGES.size + 1
}

private fun loadPickerApps(context: Context, mode: AppPickerMode): List<PickerApp> = try {
    val pm = context.packageManager
    val intent = if (mode == AppPickerMode.TARGET_BROWSER) {
        Intent(Intent.ACTION_VIEW, Uri.parse("https://example.com"))
    } else {
        Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    }
    val resolved = pm.queryIntentActivities(intent, 0)
        .map { PickerApp(it.loadLabel(pm).toString(), it.activityInfo.packageName) }
        .toMutableList()
    if (mode == AppPickerMode.TARGET_BROWSER) {
        // Also surface installed search utilities (Google App, Quick Search) at top of target picker.
        FEATURED_RANK_PACKAGES.forEach { pkg ->
            if (resolved.none { it.packageName == pkg }) {
                try {
                    val info = pm.getApplicationInfo(pkg, 0)
                    resolved.add(PickerApp(pm.getApplicationLabel(info).toString(), pkg))
                } catch (_: Exception) {
                }
            }
        }
    }
    resolved
        .distinctBy { it.packageName }
        .filter { it.packageName != context.packageName }
        .sortedWith(
            compareBy<PickerApp> { targetRank(it, mode) }
                .thenBy { it.label.lowercase() }
        )
} catch (e: Exception) {
    logSwallowed("SearchAppPickers", "load", e)
    emptyList()
}

fun openRecommendedLink(context: Context, url: String) {
    try {
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: Exception) {
        logSwallowed("SearchAppPickers", "link", e)
    }
}

/**
 * Shared picker for External Search App (top/bottom slot) and Target Browser / per-engine target.
 * Installed community picks float to the top; uninstalled picks for the active mode sit in a compact
 * collapsible "Recommended Community Apps" section at the bottom.
 */
@Composable
fun SearchAppPickerDialog(
    title: String,
    mode: AppPickerMode,
    leadingOptions: List<Pair<String, String>>,
    onPick: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    var apps by remember { mutableStateOf(emptyList<PickerApp>()) }
    LaunchedEffect(mode) {
        apps = withContext(Dispatchers.IO) { loadPickerApps(context, mode) }
    }
    var filter by remember { mutableStateOf("") }
    var recExpanded by remember { mutableStateOf(false) }
    val shown = remember(apps, filter) { apps.filter { filter.isBlank() || it.label.contains(filter, true) || it.packageName.contains(filter, true) } }
    val missing = remember(apps, mode) {
        RecommendedCommunityApps.forMode(mode).filter { rec ->
            apps.none { app -> RecommendedCommunityApps.matchesInstalled(rec, app) }
        }
    }

    DeckDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, color = lsColors.textPrimary) },
        scrollable = false,
        dismissButton = { DeckButton(onClick = onDismiss) { Text(lsString(R.string.search_cancel)) } }
    ) {
        SearchFilterBar(value = filter, onValueChange = { filter = it }, hint = lsString(R.string.search_filter_hint))
        Spacer(Modifier.size(8.dp))
        LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(leadingOptions, key = { "lead_" + it.second }) { (label, value) ->
                PickerRow(label, null, false) { onPick(value) }
            }
            items(shown, key = { "app_" + it.packageName }) { app ->
                PickerRow(app.label, app.packageName, RecommendedCommunityApps.isCommunityApp(app, mode)) {
                    onPick(app.packageName)
                }
            }
            if (missing.isNotEmpty()) {
                item(key = "rec_toggle") {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(lsColors.textPrimary.copy(alpha = 0.05f))
                            .border(0.7.dp, lsColors.borderSubtle, RoundedCornerShape(10.dp))
                            .clickable { recExpanded = !recExpanded }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(lsString(R.string.search_recommended_title), fontWeight = FontWeight.SemiBold, fontSize = 12.sp, color = lsColors.textPrimary)
                            Text(lsString(R.string.search_recommended_note), fontSize = 10.sp, color = lsColors.textSecondary)
                        }
                        Icon(
                            if (recExpanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                            contentDescription = null,
                            tint = lsColors.textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                if (recExpanded) {
                    items(missing, key = { "rec_" + it.packageName }) { rec -> RecommendedSlimRow(rec) }
                }
            }
        }
    }
}

@Composable
private fun PickerRow(label: String, packageName: String?, community: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val lsColors = LightspeedStyle.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.05f))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (packageName != null) {
            val icon = rememberAppIcon(packageName)
            Box(Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                if (icon != null) Image(icon, contentDescription = null, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(label, color = lsColors.textPrimary, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (packageName != null) Text(packageName, fontSize = 10.sp, color = lsColors.textSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (community) Text(lsString(R.string.search_community_pick), fontSize = 10.sp, color = colors.primary, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun RecommendedSlimRow(rec: RecommendedApp) {
    val context = LocalContext.current
    val lsColors = LightspeedStyle.colors
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(lsColors.textPrimary.copy(alpha = 0.04f))
            .border(0.6.dp, lsColors.borderSubtle, RoundedCornerShape(10.dp))
            .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(rec.name, color = lsColors.textPrimary, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                rec.playUrl?.let { LinkText(lsString(R.string.search_link_play)) { openRecommendedLink(context, it) } }
                rec.fdroidUrl?.let { LinkText(lsString(R.string.search_link_fdroid)) { openRecommendedLink(context, it) } }
                rec.githubUrl?.let { LinkText(lsString(R.string.search_link_github)) { openRecommendedLink(context, it) } }
            }
        }
        Text(lsString(rec.descRes), fontSize = 11.sp, color = lsColors.textSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(
        text,
        color = MaterialTheme.colorScheme.primary,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clickable(onClick = onClick).padding(vertical = 2.dp)
    )
}
