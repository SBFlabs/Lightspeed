package com.sbf.lightspeed.system.sync

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Log
import com.sbf.lightspeed.system.ConfigVaultDomainClassifier.VaultSyncDomain
import com.sbf.lightspeed.system.LightspeedBackupEngine
import com.sbf.lightspeed.system.LightspeedHotReloadCoordinator
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.PrefType
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SliceBookkeeping
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SlicePayload
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.SliceSyncAction
import com.sbf.lightspeed.system.sync.SafSyncGranularVaultLogic.TypedPrefValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

/**
 * Modular per-slice Config Vault SAF sync worker.
 * Each enabled slice syncs its own `vault_<sliceId>.json` file inside `LightspeedSync/`
 * with an independent `exportedAt`, `syncDeviceId`, and canonical `contentHash`, and
 * hot-reloads ONLY the specific changed [VaultSyncDomain]s via [LightspeedHotReloadCoordinator].
 */
internal object SafSyncVaultWorker {

    private const val TAG = "SafSyncVaultWorker"

    private suspend fun readVaultTextWithRetry(
        resolver: ContentResolver,
        treeUri: Uri,
        parentDocId: String,
        fileName: String,
        initialDocId: String
    ): String? {
        return try {
            SafSyncIoHelpers.readDocText(resolver, treeUri, initialDocId)
        } catch (e: SecurityException) {
            throw e
        } catch (e: IOException) {
            Log.w(TAG, "Transient read failure for '$fileName' (${e.message}); retrying once")
            val refreshed = SafSyncIoHelpers.listChildren(resolver, treeUri, parentDocId)
                .firstOrNull { !it.isDir && it.name == fileName } ?: return null
            SafSyncIoHelpers.readDocText(resolver, treeUri, refreshed.docId)
        }
    }

    suspend fun syncGranularVaultSlices(
        context: Context,
        resolver: ContentResolver,
        treeUri: Uri,
        syncRootId: String,
        deviceId: String,
        enabledSliceIds: Set<String>
    ): Set<VaultSyncDomain> {
        if (enabledSliceIds.isEmpty()) return emptySet()

        val rootChildren = SafSyncIoHelpers.listChildren(resolver, treeUri, syncRootId)
        val remoteByName = rootChildren.filter { !it.isDir }.associateBy { it.name }
        val sliceState = SafSyncIoHelpers.readVaultSliceState(context).toMutableMap()
        val allLocalTyped = readAllLocalTypedPrefs(context)

        val changedDomains = LinkedHashSet<VaultSyncDomain>()
        var stateDirty = false
        val nowMs = System.currentTimeMillis()

        for (sliceId in enabledSliceIds.sorted()) {
            val fileName = SafSyncGranularVaultLogic.fileNameForSliceId(sliceId) ?: continue
            val localEntries = SafSyncGranularVaultLogic.extractSliceEntries(allLocalTyped, sliceId)
            val remoteChild = remoteByName[fileName]
            val remotePayload = remoteChild?.let { child ->
                try {
                    val raw = readVaultTextWithRetry(resolver, treeUri, syncRootId, fileName, child.docId)
                    raw?.let { parseSlicePayloadJson(it, sliceId) }
                } catch (e: SecurityException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Skipping malformed or unreadable remote slice '$fileName'", e)
                    null
                }
            }

            val currentBookkeeping = sliceState[sliceId] ?: SliceBookkeeping()
            val plan = SafSyncGranularVaultLogic.planSliceSync(
                localEntries = localEntries,
                remotePayload = remotePayload,
                bookkeeping = currentBookkeeping,
                localDeviceId = deviceId,
                nowMs = nowMs
            )

            when (plan.action) {
                SliceSyncAction.NO_OP -> {
                    if (plan.nextBookkeeping != currentBookkeeping) {
                        sliceState[sliceId] = plan.nextBookkeeping
                        stateDirty = true
                    }
                }
                SliceSyncAction.PULL_REMOTE -> {
                    if (remotePayload != null) {
                        val applied = applySliceEntriesToPrefs(context, sliceId, remotePayload.entries)
                        sliceState[sliceId] = plan.nextBookkeeping
                        stateDirty = true
                        if (applied) {
                            SafSyncGranularVaultLogic.hotReloadDomainForSliceId(sliceId)?.let { domain ->
                                changedDomains.add(domain)
                            }
                        }
                    }
                }
                SliceSyncAction.PUSH_LOCAL -> {
                    val payload = SlicePayload(
                        sliceId = sliceId,
                        exportedAt = plan.pushExportedAt,
                        syncDeviceId = deviceId,
                        entries = localEntries
                    )
                    SafSyncIoHelpers.writeDocText(
                        resolver = resolver,
                        treeUri = treeUri,
                        parentDocId = syncRootId,
                        fileName = fileName,
                        mimeType = "application/json",
                        content = serializeSlicePayloadJson(payload)
                    )
                    sliceState[sliceId] = plan.nextBookkeeping
                    stateDirty = true
                }
            }
        }

        if (stateDirty) {
            SafSyncIoHelpers.writeVaultSliceState(context, sliceState)
        }

        if (changedDomains.isNotEmpty()) {
            LightspeedHotReloadCoordinator.reloadDomains(
                context = context,
                domains = changedDomains,
                includeAudioAndWidgets = (VaultSyncDomain.SYSTEM_DECKS_AND_WELLNESS in changedDomains),
                destroyCruiseWidgetHost = false
            )
        }

        return changedDomains
    }

    private fun readAllLocalTypedPrefs(context: Context): Map<String, TypedPrefValue> {
        val rawMap = context.defaultPrefs().all
        val out = LinkedHashMap<String, TypedPrefValue>(rawMap.size)
        for ((key, value) in rawMap) {
            if (value == null) continue
            if (LightspeedBackupEngine.isExcludedKey(key)) continue
            if (SafSyncGranularVaultLogic.isStrictlyBlockedFromSync(key)) continue
            val typed = when (value) {
                is Boolean -> TypedPrefValue(PrefType.BOOL, value)
                is Int -> TypedPrefValue(PrefType.INT, value)
                is Long -> TypedPrefValue(PrefType.LONG, value)
                is Float -> TypedPrefValue(PrefType.FLOAT, value)
                is String -> TypedPrefValue(PrefType.STRING, value)
                is Set<*> -> TypedPrefValue(PrefType.SET, value.mapNotNull { it?.toString() }.toSet())
                else -> null
            }
            if (typed != null) {
                out[key] = typed
            }
        }
        return out
    }

    private fun serializeSlicePayloadJson(payload: SlicePayload): String {
        val settingsObj = JSONObject()
        val typesObj = JSONObject()
        for (key in payload.entries.keys.sorted()) {
            val typed = payload.entries[key] ?: continue
            typesObj.put(key, typed.type.wire)
            when (typed.type) {
                PrefType.BOOL -> settingsObj.put(key, typed.value as? Boolean ?: typed.value.toString().toBoolean())
                PrefType.INT -> settingsObj.put(key, (typed.value as? Number)?.toInt() ?: typed.value.toString().toIntOrNull() ?: 0)
                PrefType.LONG -> settingsObj.put(key, (typed.value as? Number)?.toLong() ?: typed.value.toString().toLongOrNull() ?: 0L)
                PrefType.FLOAT -> settingsObj.put(key, ((typed.value as? Number)?.toFloat() ?: typed.value.toString().toFloatOrNull() ?: 0f).toDouble())
                PrefType.STRING -> settingsObj.put(key, typed.value.toString())
                PrefType.SET -> {
                    val arr = JSONArray()
                    val items = when (val v = typed.value) {
                        is Collection<*> -> v.mapNotNull { it?.toString() }.sorted()
                        else -> listOf(v.toString())
                    }
                    for (item in items) arr.put(item)
                    settingsObj.put(key, arr)
                }
            }
        }
        return JSONObject().apply {
            put("schemaVersion", SafSyncGranularVaultLogic.SLICE_SCHEMA_VERSION)
            put("sliceId", payload.sliceId)
            put("exportedAt", payload.exportedAt)
            put("syncDeviceId", payload.syncDeviceId)
            put("contentHash", payload.contentHash)
            put("settings", settingsObj)
            put("types", typesObj)
        }.toString()
    }

    private fun parseSlicePayloadJson(raw: String, expectedSliceId: String): SlicePayload? {
        val obj = JSONObject(raw)
        val exportedAt = obj.optLong("exportedAt", 0L)
        val syncDeviceId = obj.optString("syncDeviceId", "")
        val settingsObj = obj.optJSONObject("settings") ?: return null
        val typesObj = obj.optJSONObject("types")

        val parsedEntries = LinkedHashMap<String, TypedPrefValue>()
        val keys = settingsObj.keys()
        while (keys.hasNext()) {
            val key = keys.next()
            if (settingsObj.isNull(key)) continue
            if (LightspeedBackupEngine.isExcludedKey(key)) continue
            if (!SafSyncGranularVaultLogic.belongsToSlice(key, expectedSliceId)) continue

            val rawVal = settingsObj.get(key)
            val declaredType = PrefType.fromWire(typesObj?.optString(key, ""))
            val typed = when (declaredType) {
                PrefType.BOOL -> TypedPrefValue(PrefType.BOOL, if (rawVal is Boolean) rawVal else rawVal.toString().toBoolean())
                PrefType.INT -> TypedPrefValue(PrefType.INT, if (rawVal is Number) rawVal.toInt() else rawVal.toString().toIntOrNull() ?: 0)
                PrefType.LONG -> TypedPrefValue(PrefType.LONG, if (rawVal is Number) rawVal.toLong() else rawVal.toString().toLongOrNull() ?: 0L)
                PrefType.FLOAT -> TypedPrefValue(PrefType.FLOAT, if (rawVal is Number) rawVal.toFloat() else rawVal.toString().toFloatOrNull() ?: 0f)
                PrefType.STRING -> TypedPrefValue(PrefType.STRING, rawVal.toString())
                PrefType.SET -> {
                    val set = linkedSetOf<String>()
                    if (rawVal is JSONArray) {
                        for (i in 0 until rawVal.length()) {
                            set.add(rawVal.optString(i, ""))
                        }
                    }
                    TypedPrefValue(PrefType.SET, set)
                }
                null -> when (rawVal) {
                    is Boolean -> TypedPrefValue(PrefType.BOOL, rawVal)
                    is Int -> TypedPrefValue(PrefType.INT, rawVal)
                    is Long -> TypedPrefValue(PrefType.LONG, rawVal)
                    is Double -> TypedPrefValue(PrefType.FLOAT, rawVal.toFloat())
                    is JSONArray -> {
                        val set = linkedSetOf<String>()
                        for (i in 0 until rawVal.length()) set.add(rawVal.optString(i, ""))
                        TypedPrefValue(PrefType.SET, set)
                    }
                    else -> TypedPrefValue(PrefType.STRING, rawVal.toString())
                }
            }
            parsedEntries[key] = typed
        }
        val sanitized = SafSyncGranularVaultLogic.extractSliceEntries(parsedEntries, expectedSliceId)
        return SlicePayload(
            sliceId = expectedSliceId,
            exportedAt = exportedAt,
            syncDeviceId = syncDeviceId,
            entries = sanitized
        )
    }

    private fun applySliceEntriesToPrefs(
        context: Context,
        sliceId: String,
        incomingEntries: Map<String, TypedPrefValue>
    ): Boolean {
        if (incomingEntries.isEmpty()) return false
        val prefs = context.defaultPrefs()
        val editor = prefs.edit()
        var wroteAny = false

        for ((key, typedVal) in incomingEntries) {
            if (LightspeedBackupEngine.isExcludedKey(key)) continue
            if (!SafSyncGranularVaultLogic.belongsToSlice(key, sliceId)) continue

            // Category Cruise HUD items: preserve device-local app_widget:* entries
            if (sliceId == SafSyncGranularVaultLogic.VaultSlice.CRUISE_HUD_WIDGETS.id &&
                key.startsWith("pref_category_hud_items_") &&
                typedVal.type == PrefType.STRING
            ) {
                val existing = prefs.getString(key, null)
                val merged = SafSyncGranularVaultLogic.mergeCategoryHudItemsPreservingLocalWidgets(
                    localRaw = existing,
                    incomingSyncedRaw = typedVal.value.toString()
                )
                editor.putString(key, merged)
                wroteAny = true
                continue
            }

            // Cockpit Gear Sets: preserve all tokens verbatim (including apps not installed locally)
            when (typedVal.type) {
                PrefType.BOOL -> editor.putBoolean(key, typedVal.value as? Boolean ?: typedVal.value.toString().toBoolean())
                PrefType.INT -> editor.putInt(key, (typedVal.value as? Number)?.toInt() ?: typedVal.value.toString().toIntOrNull() ?: 0)
                PrefType.LONG -> editor.putLong(key, (typedVal.value as? Number)?.toLong() ?: typedVal.value.toString().toLongOrNull() ?: 0L)
                PrefType.FLOAT -> editor.putFloat(key, (typedVal.value as? Number)?.toFloat() ?: typedVal.value.toString().toFloatOrNull() ?: 0f)
                PrefType.STRING -> editor.putString(key, typedVal.value.toString())
                PrefType.SET -> {
                    val set = when (val v = typedVal.value) {
                        is Collection<*> -> v.mapNotNull { it?.toString() }.toSet()
                        else -> setOf(v.toString())
                    }
                    editor.putStringSet(key, set)
                }
            }
            wroteAny = true
        }

        if (wroteAny) {
            if (!editor.commit()) {
                editor.apply()
            }
        }
        return wroteAny
    }
}
