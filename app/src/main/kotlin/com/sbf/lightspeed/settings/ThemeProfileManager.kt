package com.sbf.lightspeed.settings

import android.content.Context
import android.content.SharedPreferences

/**
 * Manages saved optical tuning profiles for all 12 Deck themes.
 * Stores presets in SharedPreferences using the key `pref_deck_theme_profiles_<styleId>`.
 * Each profile contains a label, styleId, float optical parameters, and optional exact 64-bit ARGB tint.
 */
object ThemeProfileManager {

    data class ThemeProfile(
        val raw: String,
        val label: String,
        val styleId: String,
        val params: Map<String, Float>,
        val customTintArgb: Long? = null
    ) {
        val displayTitle: String get() = label
    }

    private const val TINT_LONG_KEY = "tint_argb"

    private fun prefKey(styleId: String) = "pref_deck_theme_profiles_$styleId"

    private fun sanitizeLabel(label: String): String =
        label.trim()
            .replace(";;;", " ")
            .replace(":::=", " ")
            .replace(",", " ")
            .trim()

    private fun serializeEntry(
        label: String,
        params: Map<String, Float>,
        customTintArgb: Long?
    ): String {
        val parts = mutableListOf<String>()
        for ((k, v) in params) {
            if (k == "tint" || k == TINT_LONG_KEY) continue
            parts.add("$k=$v")
        }
        if (customTintArgb != null && customTintArgb >= 0L) {
            parts.add("$TINT_LONG_KEY=$customTintArgb")
        } else {
            parts.add("$TINT_LONG_KEY=-1")
        }
        return "$label:::=${parts.joinToString(",")}"
    }

    fun getProfiles(prefs: SharedPreferences, styleId: String): List<ThemeProfile> {
        val raw = prefs.getString(prefKey(styleId), null) ?: return emptyList()
        return raw.split(";;;").mapNotNull { entry ->
            val clean = entry.trim()
            if (clean.isEmpty()) null
            else parseProfile(clean, styleId)
        }
    }

    internal fun parseProfile(rawEntry: String, fallbackStyleId: String): ThemeProfile? {
        val parts = rawEntry.split(":::=")
        if (parts.size < 2) return null
        val label = parts[0].trim()
        if (label.isEmpty()) return null
        val dataStr = parts[1].trim()
        val paramMap = mutableMapOf<String, Float>()
        var parsedTintLong: Long? = null
        var legacyTintFloat: Float? = null
        dataStr.split(",").forEach { kv ->
            val pair = kv.split("=")
            if (pair.size == 2) {
                val key = pair[0].trim()
                val rawVal = pair[1].trim()
                if (key == TINT_LONG_KEY) {
                    val l = rawVal.toLongOrNull()
                    if (l != null && l >= 0L) {
                        parsedTintLong = l
                    }
                } else {
                    rawVal.toFloatOrNull()?.let { v ->
                        paramMap[key] = v
                        if (key == "tint" && v > 0f) {
                            legacyTintFloat = v
                        }
                    }
                }
            }
        }
        val effectiveTint = parsedTintLong ?: legacyTintFloat?.toLong()?.takeIf { it > 0L }
        return ThemeProfile(rawEntry, label, fallbackStyleId, paramMap, effectiveTint)
    }

    fun saveProfile(
        prefs: SharedPreferences,
        styleId: String,
        label: String,
        params: Map<String, Float>,
        customTintArgb: Long? = null,
        context: Context? = null
    ): Boolean {
        val cleanLabel = sanitizeLabel(label)
        if (cleanLabel.isBlank()) return false
        val current = getProfiles(prefs, styleId).toMutableList()
        val resolvedTint = customTintArgb ?: params["tint"]?.takeIf { it > 0f }?.toLong()
        val rawEntry = serializeEntry(cleanLabel, params, resolvedTint)
        val newProfile = ThemeProfile(rawEntry, cleanLabel, styleId, params, resolvedTint)
        val existingIdx = current.indexOfFirst { it.label.equals(cleanLabel, ignoreCase = true) }
        if (existingIdx != -1) {
            current[existingIdx] = newProfile
        } else {
            current.add(0, newProfile)
        }
        prefs.edit().putString(prefKey(styleId), current.joinToString(";;;") { it.raw }).apply()
        context?.let { com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(it) }
        return true
    }

    fun deleteProfile(
        prefs: SharedPreferences,
        styleId: String,
        profile: ThemeProfile,
        context: Context? = null
    ) {
        val current = getProfiles(prefs, styleId).toMutableList()
        current.removeAll { it.label == profile.label }
        prefs.edit().putString(prefKey(styleId), current.joinToString(";;;") { it.raw }).apply()
        context?.let { com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(it) }
    }

    fun renameProfile(
        prefs: SharedPreferences,
        styleId: String,
        oldProfile: ThemeProfile,
        newLabel: String,
        context: Context? = null
    ): Boolean {
        val cleanLabel = sanitizeLabel(newLabel)
        if (cleanLabel.isBlank()) return false
        val current = getProfiles(prefs, styleId).toMutableList()
        val index = current.indexOfFirst { it.label == oldProfile.label }
        if (index == -1) return false
        val newRaw = serializeEntry(cleanLabel, oldProfile.params, oldProfile.customTintArgb)
        current[index] = ThemeProfile(newRaw, cleanLabel, styleId, oldProfile.params, oldProfile.customTintArgb)
        prefs.edit().putString(prefKey(styleId), current.joinToString(";;;") { it.raw }).apply()
        context?.let { com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(it) }
        return true
    }
}
