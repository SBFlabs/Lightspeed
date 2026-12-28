package com.sbf.lightspeed.system

import android.content.Context
import android.content.SharedPreferences
import com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Reusable user-defined custom action lists for the Action Selection Menu ("My Lists").
 * Supports mixed items: apps (`app:*`), exported deep activities (`shortcut:*;type=activity`),
 * app shortcuts (`shortcut:*;type=app_shortcut` / `type=intent`), home screen shortcuts
 * (`shortcut:*;type=home_shortcut` / `type=pinned`), system actions (`system:*`), and macros (`bot:macro_*`).
 *
 * Persisted as a single JSON preference under [LightspeedPreferences.KEY_ACTION_CUSTOM_LISTS] so
 * Config Vault full backups and SAF Fleet Sync (`CC_MY_LISTS` slice) carry all lists seamlessly.
 */
data class ActionCustomList(
    val id: String,
    val name: String,
    val items: List<String> = emptyList()
)

object ActionCustomListsRepository {

    fun parseJson(raw: String?): List<ActionCustomList> {
        if (raw.isNullOrBlank()) return emptyList()
        return try {
            val root = JSONArray(raw)
            val result = ArrayList<ActionCustomList>(root.length())
            val seenIds = HashSet<String>()
            for (i in 0 until root.length()) {
                val obj = root.optJSONObject(i) ?: continue
                val id = obj.optString("id", "").trim().ifBlank { "list_${i + 1}" }
                if (!seenIds.add(id)) continue
                val name = obj.optString("name", "").trim().ifBlank { "List ${result.size + 1}" }
                val itemsArr = obj.optJSONArray("items")
                val items = mutableListOf<String>()
                if (itemsArr != null) {
                    val seenTokens = HashSet<String>()
                    for (j in 0 until itemsArr.length()) {
                        val tok = itemsArr.optString(j, "").trim()
                        if (tok.isNotBlank() && tok != "none" && seenTokens.add(tok)) {
                            items.add(tok)
                        }
                    }
                }
                result.add(ActionCustomList(id = id, name = name, items = items))
            }
            result
        } catch (e: Exception) {
            logSwallowed("ActionCustomListsRepository", "parseJson", e)
            emptyList()
        }
    }

    fun toJson(lists: List<ActionCustomList>): String {
        val root = JSONArray()
        lists.forEach { list ->
            val obj = JSONObject()
            obj.put("id", list.id)
            obj.put("name", list.name.trim().ifBlank { "List" })
            val arr = JSONArray()
            list.items.distinct().filter { it.isNotBlank() && it != "none" }.forEach { arr.put(it) }
            obj.put("items", arr)
            root.put(obj)
        }
        return root.toString()
    }

    fun load(prefs: SharedPreferences): List<ActionCustomList> =
        parseJson(prefs.getString(LightspeedPreferences.KEY_ACTION_CUSTOM_LISTS, null))

    fun load(context: Context): List<ActionCustomList> = load(context.defaultPrefs())

    fun save(context: Context, lists: List<ActionCustomList>) {
        context.defaultPrefs()
            .edit()
            .putString(LightspeedPreferences.KEY_ACTION_CUSTOM_LISTS, toJson(lists))
            .apply()
        LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }

    fun createList(context: Context, rawName: String): Pair<List<ActionCustomList>, ActionCustomList> {
        val current = load(context).toMutableList()
        val cleanName = rawName.trim().ifBlank { "List ${current.size + 1}" }
        val newList = ActionCustomList(
            id = "ml_${UUID.randomUUID().toString().take(8)}",
            name = cleanName,
            items = emptyList()
        )
        current.add(newList)
        save(context, current)
        return current to newList
    }

    fun renameList(context: Context, listId: String, rawName: String): List<ActionCustomList> {
        val cleanName = rawName.trim()
        if (cleanName.isBlank()) return load(context)
        val updated = load(context).map { if (it.id == listId) it.copy(name = cleanName) else it }
        save(context, updated)
        return updated
    }

    fun deleteList(context: Context, listId: String): List<ActionCustomList> {
        val updated = load(context).filterNot { it.id == listId }
        save(context, updated)
        return updated
    }

    fun moveList(context: Context, listId: String, delta: Int): List<ActionCustomList> {
        val current = load(context).toMutableList()
        val idx = current.indexOfFirst { it.id == listId }
        if (idx < 0) return current
        val target = (idx + delta).coerceIn(0, current.lastIndex)
        if (target == idx) return current
        val item = current.removeAt(idx)
        current.add(target, item)
        save(context, current)
        return current
    }

    fun toggleItemInList(context: Context, listId: String, token: String): Pair<List<ActionCustomList>, Boolean> {
        val clean = token.trim()
        if (clean.isBlank() || clean == "none") return load(context) to false
        var added = false
        val updated = load(context).map { list ->
            if (list.id != listId) {
                list
            } else {
                val next = list.items.toMutableList()
                if (next.contains(clean)) {
                    next.remove(clean)
                    added = false
                } else {
                    next.add(clean)
                    added = true
                }
                list.copy(items = next)
            }
        }
        save(context, updated)
        return updated to added
    }

    fun addItemToList(context: Context, listId: String, token: String): List<ActionCustomList> {
        val clean = token.trim()
        if (clean.isBlank() || clean == "none") return load(context)
        val updated = load(context).map { list ->
            if (list.id != listId || list.items.contains(clean)) list
            else list.copy(items = list.items + clean)
        }
        save(context, updated)
        return updated
    }

    fun removeItemFromList(context: Context, listId: String, token: String): List<ActionCustomList> {
        val updated = load(context).map { list ->
            if (list.id != listId) list else list.copy(items = list.items.filterNot { it == token })
        }
        save(context, updated)
        return updated
    }

    fun moveItemInList(context: Context, listId: String, token: String, delta: Int): List<ActionCustomList> {
        val updated = load(context).map { list ->
            if (list.id != listId) {
                list
            } else {
                val items = list.items.toMutableList()
                val idx = items.indexOf(token)
                if (idx < 0) list
                else {
                    val target = (idx + delta).coerceIn(0, items.lastIndex)
                    if (target == idx) list
                    else {
                        val moved = items.removeAt(idx)
                        items.add(target, moved)
                        list.copy(items = items)
                    }
                }
            }
        }
        save(context, updated)
        return updated
    }

    fun allSavedShortcutTokens(prefs: SharedPreferences): List<String> =
        load(prefs).flatMap { it.items }.filter { it.startsWith("shortcut:") }.distinct()
}
