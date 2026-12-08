package com.sbf.lightspeed.search

import android.content.Context
import android.content.Intent
import com.sbf.lightspeed.LightspeedAccessibilityService
import com.sbf.lightspeed.LightspeedDataBridge
import com.sbf.lightspeed.system.logSwallowed

/** Entry gesture: lift opens SEARCH (keyboard up), inward swipe opens DASHBOARD (keyboard collapsed). */
enum class SearchHubMode { SEARCH, DASHBOARD }

/**
 * Landing-view target for the `system:search_hub` action token.
 * Encoded as `system:search_hub` (default Search) or `system:search_hub:<suffix>` so every gesture
 * mapping stores its own landing view with automatic Config Vault backup parity.
 */
enum class SearchHubTarget(
    val suffix: String,
    val mode: SearchHubMode,
    val initialTab: Int,
    val openQuickNote: Boolean
) {
    SEARCH("", SearchHubMode.SEARCH, 0, false),
    AGENDA("agenda", SearchHubMode.DASHBOARD, 0, false),
    TASKS("tasks", SearchHubMode.DASHBOARD, 1, false),
    NOTES("notes", SearchHubMode.DASHBOARD, 2, false),
    QUICK_NOTE("quick_note", SearchHubMode.DASHBOARD, 2, true);

    fun toActionToken(): String = if (suffix.isEmpty()) TOKEN_BASE else "$TOKEN_BASE:$suffix"

    companion object {
        const val TOKEN_BASE = "system:search_hub"

        fun isSearchHubToken(raw: String?): Boolean {
            val clean = raw?.trim()?.lowercase().orEmpty()
            return clean == TOKEN_BASE || clean == "search_hub" || clean.startsWith("$TOKEN_BASE:")
        }

        fun fromActionToken(raw: String?): SearchHubTarget {
            val clean = raw?.trim()?.lowercase().orEmpty()
            if (clean == TOKEN_BASE || clean == "search_hub") return SEARCH
            if (!clean.startsWith("$TOKEN_BASE:")) return SEARCH
            val suffix = clean.removePrefix("$TOKEN_BASE:")
            return entries.firstOrNull { it.suffix == suffix } ?: SEARCH
        }

        fun canonicalizeToken(raw: String?): String = fromActionToken(raw).toActionToken()
    }
}

/** Pre-lowercased in-memory app row so per-keystroke matching never touches PackageManager. */
data class SearchIndexEntry(val label: String, val packageName: String, val labelLower: String)

/**
 * Hand-off between the Cruise overlay (or System Action) and [SearchHubOverlayHost]. The overlay passes
 * the app list it has already loaded; the hub only reads this snapshot.
 */
object SearchHubSession {
    const val EXTRA_MODE = "search_hub_mode"
    const val EXTRA_FROM_LEFT = "search_hub_from_left"
    const val EXTRA_INITIAL_TAB = "search_hub_initial_tab"
    const val EXTRA_OPEN_QUICK_NOTE = "search_hub_open_quick_note"
    private const val MAX_RESULTS = 40

    @Volatile var index: List<SearchIndexEntry> = emptyList()
        private set

    /** Last typed query preserved across reopens so Search Hub restores it fully selected. */
    @Volatile var lastQuery: String = ""

    /** Opens the Hub via zero-PiP [SearchHubOverlayHost] when the accessibility service is active. */
    fun open(
        context: Context,
        apps: List<LightspeedDataBridge.LaunchTarget>,
        mode: SearchHubMode,
        fromLeftFlank: Boolean,
        options: android.os.Bundle? = null,
        initialTab: Int = 0,
        openQuickNote: Boolean = false
    ) {
        index = apps.asSequence()
            .filter { !it.isWidget && it.packageName.isNotBlank() }
            .distinctBy { it.packageName }
            .map { SearchIndexEntry(it.label, it.packageName, it.label.lowercase()) }
            .sortedBy { it.labelLower }
            .toList()
        val service = LightspeedAccessibilityService.instance
        if (service != null) {
            SearchHubOverlayHost.show(service, mode, fromLeftFlank, initialTab, openQuickNote)
            return
        }
        try {
            context.startActivity(
                Intent(context, SearchHubActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_EXCLUDE_FROM_RECENTS)
                    .putExtra(EXTRA_MODE, mode.name)
                    .putExtra(EXTRA_FROM_LEFT, fromLeftFlank)
                    .putExtra(EXTRA_INITIAL_TAB, initialTab)
                    .putExtra(EXTRA_OPEN_QUICK_NOTE, openQuickNote),
                options
            )
        } catch (e: Exception) {
            logSwallowed("SearchHubSession", "open", e)
        }
    }

    /**
     * Returns true when Search Results should cover the Dashboard.
     * Explicit Dashboard/Agenda/Actions/Notes/Scratchpad launches land on the requested view even if
     * [lastQuery] is non-empty, only jumping to results when invoked in SEARCH mode or after typing.
     */
    fun shouldShowSearchResults(
        mode: SearchHubMode,
        queryText: String,
        userEditedQuery: Boolean
    ): Boolean = queryText.isNotEmpty() && (mode == SearchHubMode.SEARCH || userEditedQuery)

    /** Label/package match: prefix > word-start > contains > package. */
    fun match(query: String): List<SearchIndexEntry> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return emptyList()
        val scored = ArrayList<Pair<Int, SearchIndexEntry>>()
        for (e in index) {
            val score = when {
                e.labelLower.startsWith(q) -> 0
                e.labelLower.contains(" $q") -> 1
                e.labelLower.contains(q) -> 2
                e.packageName.contains(q) -> 3
                else -> continue
            }
            scored.add(score to e)
        }
        return scored.sortedWith(compareBy({ it.first }, { it.second.labelLower })).take(MAX_RESULTS).map { it.second }
    }
}
