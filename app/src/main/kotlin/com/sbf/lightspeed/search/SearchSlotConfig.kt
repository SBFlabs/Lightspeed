package com.sbf.lightspeed.search

import android.content.Context
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.NightlyFeatures
import com.sbf.lightspeed.system.defaultPrefs

/** Target of a hidden Category Cruise overscroll slot (top or bottom). */
sealed class OverscrollSlot {
    data object SearchHub : OverscrollSlot()
    data object CentralCommand : OverscrollSlot()
    data class ExternalApp(val packageName: String) : OverscrollSlot()

    fun encode(): String = when (this) {
        SearchHub -> SearchSlotConfig.VALUE_SEARCH_HUB
        CentralCommand -> SearchSlotConfig.VALUE_CENTRAL_COMMAND
        is ExternalApp -> SearchSlotConfig.APP_PREFIX + packageName
    }
}

/** Reads/writes the configurable hidden overscroll slots. Defaults: Top = Search Hub, Bottom = Central Command. */
object SearchSlotConfig {
    const val VALUE_SEARCH_HUB = "search_hub"
    const val VALUE_CENTRAL_COMMAND = "central_command"
    const val APP_PREFIX = "app:"

    fun decode(raw: String?, fallback: OverscrollSlot): OverscrollSlot = when {
        raw == VALUE_SEARCH_HUB -> OverscrollSlot.SearchHub
        raw == VALUE_CENTRAL_COMMAND -> OverscrollSlot.CentralCommand
        raw != null && raw.startsWith(APP_PREFIX) && raw.length > APP_PREFIX.length ->
            OverscrollSlot.ExternalApp(raw.removePrefix(APP_PREFIX))
        else -> fallback
    }

    /** Stable builds never expose the Nightly-only Search Hub: it degrades to Central Command. */
    private fun gate(slot: OverscrollSlot): OverscrollSlot =
        if (slot == OverscrollSlot.SearchHub && !NightlyFeatures.isSearchHubEnabled) OverscrollSlot.CentralCommand else slot

    fun top(context: Context): OverscrollSlot = gate(decode(
        context.defaultPrefs().getString(LightspeedPreferences.KEY_OVERSCROLL_TOP_SLOT, null), OverscrollSlot.SearchHub
    ))

    fun bottom(context: Context): OverscrollSlot = gate(decode(
        context.defaultPrefs().getString(LightspeedPreferences.KEY_OVERSCROLL_BOTTOM_SLOT, null), OverscrollSlot.CentralCommand
    ))

    fun setTop(context: Context, slot: OverscrollSlot) {
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_OVERSCROLL_TOP_SLOT, slot.encode()).apply()
    }

    fun setBottom(context: Context, slot: OverscrollSlot) {
        context.defaultPrefs().edit().putString(LightspeedPreferences.KEY_OVERSCROLL_BOTTOM_SLOT, slot.encode()).apply()
    }
}
