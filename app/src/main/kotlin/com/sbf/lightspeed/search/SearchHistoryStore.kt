package com.sbf.lightspeed.search

import android.content.Context
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs

/** Optional vertical history placement. */
enum class SearchHistoryMode(val value: String) {
    OFF("off"), TOP("top"), BOTTOM("bottom");

    companion object {
        fun from(raw: String?) = entries.firstOrNull { it.value == raw } ?: OFF
    }
}

/**
 * Query history kept in its own private preference file so it is never swept into Config Vault
 * exports (private search text must not leave the device through a backup).
 */
object SearchHistoryStore {
    private const val FILE = "search_hub_history"
    private const val KEY = "entries"
    private const val MAX = 20

    fun mode(context: Context): SearchHistoryMode =
        SearchHistoryMode.from(context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_HISTORY_MODE, null))

    fun recent(context: Context, limit: Int = 3): List<String> =
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).getString(KEY, "")
            .orEmpty().split('\n').filter { it.isNotBlank() }.take(limit)

    fun add(context: Context, query: String) {
        val q = query.trim().replace('\n', ' ')
        if (q.isBlank()) return
        val next = (listOf(q) + recent(context, MAX)).distinct().take(MAX)
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, next.joinToString("\n")).apply()
    }

    fun clear(context: Context) {
        context.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().remove(KEY).apply()
    }
}
