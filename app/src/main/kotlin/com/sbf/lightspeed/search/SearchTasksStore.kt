package com.sbf.lightspeed.search

import android.content.Context
import com.sbf.lightspeed.system.logSwallowed
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Locale

enum class HabitDayPhase(val wire: String) {
    MORNING("morning"),
    AFTERNOON("afternoon"),
    NIGHT("night"),
    ANYTIME("anytime");

    companion object {
        fun fromWire(raw: String?): HabitDayPhase =
            entries.firstOrNull { it.wire == raw } ?: ANYTIME
    }
}

enum class ActionRecurrenceMode(val wire: String) {
    ONE_TIME("one_time"),
    DAILY("daily"),
    WEEKLY("weekly"),
    MONTHLY("monthly"),
    YEARLY("yearly");

    companion object {
        fun fromWire(raw: String?): ActionRecurrenceMode =
            entries.firstOrNull { it.wire == raw } ?: ONE_TIME
    }
}

enum class ActionSortMode(val wire: String) {
    DUE_TIME("due_time"),
    TYPE("type"),
    NEWEST("newest"),
    ALPHA("alpha");

    companion object {
        fun fromWire(raw: String?): ActionSortMode =
            entries.firstOrNull { it.wire == raw } ?: DUE_TIME
    }
}

/** Unified task / no-streak habit / reminder item stored in `filesDir/search_action_items.json`. */
data class ActionItem(
    val id: String,
    val title: String,
    val done: Boolean = false,
    val repeatDaily: Boolean = false,
    val recurrence: ActionRecurrenceMode = if (repeatDaily) ActionRecurrenceMode.DAILY else ActionRecurrenceMode.ONE_TIME,
    val dayPhase: HabitDayPhase = HabitDayPhase.ANYTIME,
    val anchorDayOfWeek: Int? = null,
    val anchorMonth: Int? = null,
    val anchorDayOfMonth: Int? = null,
    val completedDates: List<String> = emptyList(),
    val reminderAtMs: Long? = null,
    val updatedAt: Long = System.currentTimeMillis(),
    val pinned: Boolean = false,
    val notifIcon: String? = null,
    val notifAccent: String? = null,
    val notifBehavior: String? = null,
    val notifCustomText: String? = null
) {
    fun effectiveRecurrence(): ActionRecurrenceMode =
        if (repeatDaily && recurrence == ActionRecurrenceMode.ONE_TIME) ActionRecurrenceMode.DAILY else recurrence

    fun isDoneToday(todayKey: String): Boolean =
        if (effectiveRecurrence() == ActionRecurrenceMode.DAILY) todayKey in completedDates else done
}

/** Pure JVM sorter for Actions (pinned items always first). */
fun sortActionItems(items: List<ActionItem>, mode: ActionSortMode): List<ActionItem> = when (mode) {
    ActionSortMode.DUE_TIME -> items.sortedWith(
        compareByDescending<ActionItem> { it.pinned }
            .thenBy { it.reminderAtMs == null }
            .thenBy { it.reminderAtMs ?: Long.MAX_VALUE }
            .thenByDescending { it.updatedAt }
    )
    ActionSortMode.TYPE -> items.sortedWith(
        compareByDescending<ActionItem> { it.pinned }
            .thenByDescending { it.effectiveRecurrence() == ActionRecurrenceMode.DAILY }
            .thenBy { if (it.effectiveRecurrence() == ActionRecurrenceMode.DAILY) it.dayPhase.ordinal else it.effectiveRecurrence().ordinal + 10 }
            .thenByDescending { it.updatedAt }
    )
    ActionSortMode.NEWEST -> items.sortedWith(
        compareByDescending<ActionItem> { it.pinned }.thenByDescending { it.updatedAt }
    )
    ActionSortMode.ALPHA -> items.sortedWith(
        compareByDescending<ActionItem> { it.pinned }.thenBy { it.title.lowercase(Locale.ROOT) }
    )
}

/** Pure JVM helper for creating, editing, or converting (Habit <-> One-time/Task) an ActionItem in-place. */
fun upsertActionItem(
    items: List<ActionItem>,
    existingId: String?,
    title: String,
    recurrence: ActionRecurrenceMode,
    dayPhase: HabitDayPhase,
    dayOfWeek: Int?,
    month: Int?,
    dayOfMonth: Int?,
    reminderMs: Long?,
    nowMs: Long = System.currentTimeMillis(),
    notifIcon: String? = null,
    notifAccent: String? = null,
    notifBehavior: String? = null,
    notifCustomText: String? = null
): Pair<ActionItem, List<ActionItem>> {
    val existing = existingId?.let { id -> items.firstOrNull { it.id == id } }
    val id = existing?.id ?: "t_$nowMs"
    val isDaily = recurrence == ActionRecurrenceMode.DAILY
    val updated = ActionItem(
        id = id,
        title = title,
        done = if (isDaily) false else (existing?.done ?: false),
        repeatDaily = isDaily,
        recurrence = recurrence,
        dayPhase = if (isDaily) dayPhase else HabitDayPhase.ANYTIME,
        anchorDayOfWeek = dayOfWeek,
        anchorMonth = month,
        anchorDayOfMonth = dayOfMonth,
        completedDates = if (isDaily) (existing?.completedDates ?: emptyList()) else emptyList(),
        reminderAtMs = reminderMs,
        updatedAt = nowMs,
        pinned = existing?.pinned ?: false,
        notifIcon = notifIcon ?: existing?.notifIcon,
        notifAccent = notifAccent ?: existing?.notifAccent,
        notifBehavior = notifBehavior ?: existing?.notifBehavior,
        notifCustomText = notifCustomText?.trim()?.takeIf { it.isNotBlank() } ?: if (notifCustomText != null) null else existing?.notifCustomText
    )
    val nextList = if (existing != null) {
        items.map { if (it.id == id) updated else it }
    } else {
        listOf(updated) + items.filterNot { it.id == id }
    }
    return updated to nextList
}

/** Pure JVM helper toggling [ActionItem.pinned] in-place. */
fun toggleActionItemPin(items: List<ActionItem>, id: String): List<ActionItem> =
    items.map { if (it.id == id) it.copy(pinned = !it.pinned) else it }

object ActionItemStore {
    private const val FILE = "search_action_items.json"

    fun load(context: Context): List<ActionItem> {
        val f = File(context.filesDir, FILE)
        if (!f.exists()) return emptyList()
        return try {
            parseJsonArray(JSONArray(f.readText()))
        } catch (e: Exception) {
            logSwallowed("ActionItemStore", "load", e)
            emptyList()
        }
    }

    fun parseJsonArray(arr: JSONArray): List<ActionItem> =
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val dates = o.optJSONArray("completedDates")?.let { da -> (0 until da.length()).map { j -> da.getString(j) } }.orEmpty()
            val repeatDaily = o.optBoolean("repeatDaily", false)
            val rec = if (o.has("recurrence") && !o.isNull("recurrence")) {
                ActionRecurrenceMode.fromWire(o.optString("recurrence"))
            } else if (repeatDaily) {
                ActionRecurrenceMode.DAILY
            } else {
                ActionRecurrenceMode.ONE_TIME
            }
            ActionItem(
                id = o.getString("id"),
                title = o.getString("title"),
                done = o.optBoolean("done", false),
                repeatDaily = repeatDaily || rec == ActionRecurrenceMode.DAILY,
                recurrence = rec,
                dayPhase = HabitDayPhase.fromWire(o.optString("dayPhase", HabitDayPhase.ANYTIME.wire)),
                anchorDayOfWeek = if (o.has("anchorDayOfWeek") && !o.isNull("anchorDayOfWeek")) o.optInt("anchorDayOfWeek") else null,
                anchorMonth = if (o.has("anchorMonth") && !o.isNull("anchorMonth")) o.optInt("anchorMonth") else null,
                anchorDayOfMonth = if (o.has("anchorDayOfMonth") && !o.isNull("anchorDayOfMonth")) o.optInt("anchorDayOfMonth") else null,
                completedDates = dates,
                reminderAtMs = if (o.has("reminderAtMs") && !o.isNull("reminderAtMs")) o.getLong("reminderAtMs") else null,
                updatedAt = o.optLong("updatedAt", 0L),
                pinned = o.optBoolean("pinned", false),
                notifIcon = o.optString("notifIcon", "").takeIf { it.isNotBlank() },
                notifAccent = o.optString("notifAccent", "").takeIf { it.isNotBlank() },
                notifBehavior = o.optString("notifBehavior", "").takeIf { it.isNotBlank() },
                notifCustomText = o.optString("notifCustomText", "").takeIf { it.isNotBlank() }
            )
        }

    fun toJsonArray(items: List<ActionItem>): JSONArray {
        val arr = JSONArray()
        items.forEach { item ->
            val rec = item.effectiveRecurrence()
            arr.put(JSONObject().apply {
                put("id", item.id)
                put("title", item.title)
                put("done", item.done)
                put("repeatDaily", rec == ActionRecurrenceMode.DAILY)
                put("recurrence", rec.wire)
                put("dayPhase", item.dayPhase.wire)
                if (item.anchorDayOfWeek != null) put("anchorDayOfWeek", item.anchorDayOfWeek) else put("anchorDayOfWeek", JSONObject.NULL)
                if (item.anchorMonth != null) put("anchorMonth", item.anchorMonth) else put("anchorMonth", JSONObject.NULL)
                if (item.anchorDayOfMonth != null) put("anchorDayOfMonth", item.anchorDayOfMonth) else put("anchorDayOfMonth", JSONObject.NULL)
                put("completedDates", JSONArray(item.completedDates))
                if (item.reminderAtMs != null) put("reminderAtMs", item.reminderAtMs) else put("reminderAtMs", JSONObject.NULL)
                put("updatedAt", item.updatedAt)
                put("pinned", item.pinned)
                if (!item.notifIcon.isNullOrBlank()) put("notifIcon", item.notifIcon)
                if (!item.notifAccent.isNullOrBlank()) put("notifAccent", item.notifAccent)
                if (!item.notifBehavior.isNullOrBlank()) put("notifBehavior", item.notifBehavior)
                if (!item.notifCustomText.isNullOrBlank()) put("notifCustomText", item.notifCustomText)
            })
        }
        return arr
    }

    fun saveWithoutTombstoneDiff(context: Context, items: List<ActionItem>) {
        try {
            File(context.filesDir, FILE).writeText(toJsonArray(items).toString())
        } catch (e: Exception) {
            logSwallowed("ActionItemStore", "saveWithoutTombstoneDiff", e)
        }
    }

    fun save(context: Context, items: List<ActionItem>) {
        try {
            val previousIds = load(context).map { it.id }.toSet()
            val newIds = items.map { it.id }.toSet()
            val removedIds = previousIds - newIds
            if (removedIds.isNotEmpty()) {
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordLocalActionDeletions(context, removedIds)
            }
            File(context.filesDir, FILE).writeText(toJsonArray(items).toString())
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
        } catch (e: Exception) {
            logSwallowed("ActionItemStore", "save", e)
        }
    }
}
