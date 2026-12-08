package com.sbf.lightspeed.search

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import org.json.JSONArray
import org.json.JSONObject

/** One search engine. [urlTemplate] contains the literal `{q}` placeholder. */
data class SearchEngine(
    val id: String,
    val name: String,
    val aliases: List<String>,
    val urlTemplate: String,
    val categoryId: String,
    val isCustom: Boolean = false
) {
    /** Primary 2-3 letter alias shown in the squashed wheel capsule. */
    val alias: String get() = aliases.firstOrNull().orEmpty()

    fun buildUrl(query: String): String = urlTemplate.replace(QUERY_TOKEN, Uri.encode(query))

    /** Live preview shown in Slot #1 (the empty query shows the template with a cursor hint). */
    fun previewUrl(query: String): String =
        urlTemplate.removePrefix("https://").removePrefix("http://")
            .replace(QUERY_TOKEN, if (query.isBlank()) "…" else Uri.encode(query))

    companion object {
        const val QUERY_TOKEN = "{q}"
    }
}

data class SearchCategory(val id: String, val name: String, val engines: List<SearchEngine>)

/** Offline engine catalog (assets/engines.json) plus user custom engines, toggles and target bindings. */
object SearchEngineCatalog {
    const val CATEGORY_CUSTOM = "custom"
    const val TARGET_CHOOSER = "chooser"
    const val TARGET_CUSTOM_TABS = "custom_tabs"
    private const val ASSET = "engines.json"

    @Volatile private var cachedBuiltIn: List<SearchCategory>? = null
    @Volatile private var cachedDefaultOn: Set<String> = emptySet()

    fun builtInCategories(context: Context): List<SearchCategory> {
        cachedBuiltIn?.let { return it }
        val parsed = try {
            val text = context.assets.open(ASSET).bufferedReader().use { it.readText() }
            val on = mutableSetOf<String>()
            val cats = JSONObject(text).getJSONArray("categories").let { arr ->
                (0 until arr.length()).map { i ->
                    val c = arr.getJSONObject(i)
                    val cid = c.getString("id")
                    val engines = c.getJSONArray("engines").let { ea ->
                        (0 until ea.length()).map { j ->
                            val e = ea.getJSONObject(j)
                            if (e.optBoolean("on", false)) on.add(e.getString("id"))
                            SearchEngine(
                                e.getString("id"), e.getString("name"),
                                e.getJSONArray("aliases").let { a -> (0 until a.length()).map { k -> a.getString(k) } },
                                e.getString("url"), cid
                            )
                        }
                    }
                    SearchCategory(cid, c.getString("name"), engines)
                }
            }
            cachedDefaultOn = on
            cats
        } catch (e: Exception) {
            logSwallowed("SearchEngineCatalog", "parse", e)
            emptyList()
        }
        cachedBuiltIn = parsed
        return parsed
    }

    fun customEngines(context: Context): List<SearchEngine> {
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_CUSTOM_ENGINES, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                SearchEngine(o.getString("id"), o.getString("name"), listOf(o.getString("alias")), o.getString("url"), CATEGORY_CUSTOM, true)
            }
        } catch (e: Exception) {
            logSwallowed("SearchEngineCatalog", "customParse", e)
            emptyList()
        }
    }

    fun allCategories(context: Context): List<SearchCategory> {
        val custom = customEngines(context)
        val base = builtInCategories(context)
        return if (custom.isEmpty()) base else listOf(SearchCategory(CATEGORY_CUSTOM, "Custom", custom)) + base
    }

    fun allEngines(context: Context): List<SearchEngine> = allCategories(context).flatMap { it.engines }

    fun enabledIds(context: Context): Set<String> {
        builtInCategories(context)
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_ENGINES_ENABLED, null)
        return if (raw == null) cachedDefaultOn else raw.split(',').filter { it.isNotBlank() }.toSet()
    }

    /** Enabled engines in stable catalog order (custom first, then built-ins). */
    fun enabledEngines(context: Context): List<SearchEngine> {
        val ids = enabledIds(context)
        return allEngines(context).filter { it.id in ids }
    }

    fun setEnabled(context: Context, id: String, enabled: Boolean) {
        val next = enabledIds(context).toMutableSet().apply { if (enabled) add(id) else remove(id) }
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_ENGINES_ENABLED, next.joinToString(",")).apply()
    }

    fun saveCustomEngine(context: Context, engine: SearchEngine) {
        val list = customEngines(context).filter { it.id != engine.id } + engine
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("alias", it.alias).put("url", it.urlTemplate)) }
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_CUSTOM_ENGINES, arr.toString()).apply()
        setEnabled(context, engine.id, true)
    }

    fun deleteCustomEngine(context: Context, id: String) {
        val arr = JSONArray()
        customEngines(context).filter { it.id != id }.forEach {
            arr.put(JSONObject().put("id", it.id).put("name", it.name).put("alias", it.alias).put("url", it.urlTemplate))
        }
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_CUSTOM_ENGINES, arr.toString()).apply()
        setEnabled(context, id, false)
    }

    private fun targetsJson(context: Context): JSONObject = try {
        JSONObject(context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_ENGINE_TARGETS, "{}") ?: "{}")
    } catch (_: Exception) { JSONObject() }

    /** Per-engine target ("" = inherit the global Target Browser). */
    fun targetFor(context: Context, engineId: String): String = targetsJson(context).optString(engineId, "")

    fun setTargetFor(context: Context, engineId: String, target: String) {
        val json = targetsJson(context)
        if (target.isBlank()) json.remove(engineId) else json.put(engineId, target)
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_SEARCH_ENGINE_TARGETS, json.toString()).apply()
    }

    fun globalTargetBrowser(context: Context): String =
        context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_TARGET_BROWSER, "") ?: ""

    fun findEngine(context: Context, id: String?): SearchEngine? = allEngines(context).firstOrNull { it.id == id }

    /**
     * Smart URL Paste: [pasted] was a real search for [probe] ("test"). Replaces every occurrence
     * of the probe (case-insensitive) with `{q}`. Returns null when the probe is not present.
     */
    fun smartTemplate(pasted: String, probe: String = "test"): String? {
        val trimmed = pasted.trim()
        if (!trimmed.startsWith("http", ignoreCase = true)) return null
        if (!trimmed.contains(probe, ignoreCase = true)) return null
        return trimmed.replace(Regex(Regex.escape(probe), RegexOption.IGNORE_CASE), SearchEngine.QUERY_TOKEN)
    }

    /** Launch [engine] for [query] via ACTION_VIEW or Android Custom Tabs, honoring target bindings. */
    fun launch(context: Context, engine: SearchEngine, query: String): Boolean {
        val perEngine = targetFor(context, engine.id)
        val target = perEngine.ifBlank { globalTargetBrowser(context) }
        val customUrl = context.defaultPrefs()
            .getString(LightspeedPreferences.KEY_SEARCH_CUSTOM_TARGET_URL, "")
            ?.trim()
            .orEmpty()
        val resolvedUrl = if (target == TARGET_CUSTOM_TABS && customUrl.startsWith("http", ignoreCase = true)) {
            SearchEngineRouter.buildCustomTabsUrl(customUrl, query)
        } else {
            engine.buildUrl(query)
        }
        val uri = Uri.parse(resolvedUrl)
        val base = Intent(Intent.ACTION_VIEW, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (target == TARGET_CUSTOM_TABS) {
            base.putExtras(android.os.Bundle().apply {
                putBinder("android.support.customtabs.extra.SESSION", null)
            })
        }
        return try {
            when {
                target == TARGET_CHOOSER -> context.startActivity(
                    Intent.createChooser(base, null).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                target == TARGET_CUSTOM_TABS -> context.startActivity(base)
                target.isNotBlank() -> try {
                    context.startActivity(Intent(base).setPackage(target))
                } catch (_: Exception) {
                    context.startActivity(base)
                }
                else -> context.startActivity(base)
            }
            true
        } catch (e: Exception) {
            logSwallowed("SearchEngineCatalog", "launch", e)
            false
        }
    }
}
