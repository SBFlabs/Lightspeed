package com.sbf.lightspeed.search

import android.content.Context
import com.sbf.lightspeed.R
import com.sbf.lightspeed.system.LightspeedPreferences
import com.sbf.lightspeed.system.defaultPrefs
import com.sbf.lightspeed.system.logSwallowed
import com.sbf.lightspeed.system.lsString
import org.json.JSONArray
import java.io.File
import java.util.Locale

enum class NoteSortMode(val wire: String) {
    MODIFIED("modified"),
    CREATED("created"),
    ALPHA("alpha"),
    CUSTOM("custom");

    companion object {
        fun fromWire(raw: String?): NoteSortMode =
            entries.firstOrNull { it.wire == raw } ?: MODIFIED
    }
}

/** Pure JVM helper applying a persisted custom fileName order (pinned notes first, unknown appended by modifiedMs). */
fun applyCustomNoteOrder(notes: List<MdNote>, customOrder: List<String>): List<MdNote> {
    if (customOrder.isEmpty()) {
        return notes.sortedWith(compareByDescending<MdNote> { it.isPinned }.thenByDescending { it.modifiedMs })
    }
    val rank = customOrder.withIndex().associate { (idx, name) -> name to idx }
    return notes.sortedWith(
        compareByDescending<MdNote> { it.isPinned }
            .thenBy { rank[it.fileName] ?: Int.MAX_VALUE }
            .thenByDescending { it.modifiedMs }
    )
}

/** Pure JVM helper moving an entry in a custom order list from [fromIndex] to [toIndex]. */
fun reorderCustomNoteOrder(current: List<String>, fromIndex: Int, toIndex: Int): List<String> {
    if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return current
    val mutable = current.toMutableList()
    val moved = mutable.removeAt(fromIndex)
    mutable.add(toIndex, moved)
    return mutable
}

data class MdNote(
    val fileName: String,
    val title: String,
    val preview: String,
    val body: String,
    val modifiedMs: Long,
    val isPinned: Boolean = false,
    val createdMs: Long = modifiedMs
)

data class ActiveNoteDraft(
    val fileName: String,
    val content: String,
    val persisted: Boolean = false,
    val isScratchpad: Boolean = false
)

data class DeletedNoteUndoItem(
    val fileName: String,
    val wasPinned: Boolean
)

/**
 * Pure JVM repository for Search Hub notes, single persistent Scratchpad Draft, Pinned flags,
 * and Trash (soft-delete + undo). No Android Context required so unit tests run offline.
 */
class SearchNotesRepo(private val rootDir: File) {
    companion object {
        const val DRAFT_FILE = "_scratchpad_draft.md"
        private const val PINNED_FILE = "_pinned.txt"
        private const val TRASH_DIR = "trash"
        private val NOTE_CREATED_REGEX = Regex("""^note_(\d+)\.md$""")
    }

    private fun ensureDir(dir: File): File = dir.apply { if (!exists()) mkdirs() }
    private fun trashDir(): File = ensureDir(File(rootDir, TRASH_DIR))
    private fun pinnedFile(): File = File(ensureDir(rootDir), PINNED_FILE)
    private fun draftFile(): File = File(ensureDir(rootDir), DRAFT_FILE)

    fun readPinnedSet(): Set<String> = try {
        val f = pinnedFile()
        if (!f.exists()) emptySet()
        else f.readLines().map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    } catch (_: Exception) {
        emptySet()
    }

    private fun writePinnedSet(pins: Set<String>) {
        try {
            val f = pinnedFile()
            if (pins.isEmpty()) {
                if (f.exists()) f.delete()
            } else {
                f.writeText(pins.sorted().joinToString("\n"))
            }
        } catch (_: Exception) {
        }
    }

    fun isPinned(fileName: String): Boolean = fileName in readPinnedSet()

    fun togglePin(fileName: String): Boolean {
        val pins = readPinnedSet().toMutableSet()
        val nowPinned = if (pins.contains(fileName)) {
            pins.remove(fileName)
            false
        } else {
            pins.add(fileName)
            true
        }
        writePinnedSet(pins)
        return nowPinned
    }

    fun readDraft(): String = try {
        val f = draftFile()
        if (f.exists()) f.readText() else ""
    } catch (_: Exception) {
        ""
    }

    fun hasDraftContent(): Boolean = readDraft().trim().let { it.isNotEmpty() && it != "#" }

    fun saveDraft(content: String) {
        try {
            val f = draftFile()
            if (content.trim().isEmpty()) {
                if (f.exists()) f.delete()
            } else {
                f.writeText(content)
            }
        } catch (_: Exception) {
        }
    }

    fun clearDraft() {
        try {
            val f = draftFile()
            if (f.exists()) f.delete()
        } catch (_: Exception) {
        }
    }

    /** Promotes non-blank scratchpad content into a regular `.md` note and clears the draft. */
    fun promoteDraftToNote(nowMs: Long = System.currentTimeMillis()): String? {
        val content = readDraft()
        if (content.trim().isEmpty()) return null
        val fileName = "note_${nowMs}.md"
        saveNote(fileName, content)
        clearDraft()
        return fileName
    }

    fun saveNote(fileName: String, content: String) {
        try {
            if (fileName == DRAFT_FILE) {
                saveDraft(content)
                return
            }
            val cleanName = if (fileName.endsWith(".md")) fileName else "$fileName.md"
            File(ensureDir(rootDir), cleanName).writeText(content)
        } catch (_: Exception) {
        }
    }

    fun listNotes(
        untitledLabel: String,
        sortMode: NoteSortMode = NoteSortMode.MODIFIED,
        customOrder: List<String> = emptyList()
    ): List<MdNote> {
        val pins = readPinnedSet()
        val raw = listDir(ensureDir(rootDir), untitledLabel, excludeName = DRAFT_FILE, pinned = pins)
        if (sortMode == NoteSortMode.CUSTOM) {
            return applyCustomNoteOrder(raw, customOrder)
        }
        val comparator = when (sortMode) {
            NoteSortMode.MODIFIED -> compareByDescending<MdNote> { it.isPinned }.thenByDescending { it.modifiedMs }
            NoteSortMode.CREATED -> compareByDescending<MdNote> { it.isPinned }.thenByDescending { it.createdMs }
            NoteSortMode.ALPHA -> compareByDescending<MdNote> { it.isPinned }.thenBy { it.title.lowercase(Locale.ROOT) }
            NoteSortMode.CUSTOM -> compareByDescending<MdNote> { it.isPinned }.thenByDescending { it.modifiedMs }
        }
        return raw.sortedWith(comparator)
    }

    fun listTrash(untitledLabel: String): List<MdNote> =
        listDir(trashDir(), untitledLabel, excludeName = null, pinned = emptySet())

    private fun listDir(
        dir: File,
        untitledLabel: String,
        excludeName: String?,
        pinned: Set<String>
    ): List<MdNote> = try {
        dir.listFiles { f -> f.isFile && f.name.endsWith(".md") && f.name != excludeName }.orEmpty()
            .sortedByDescending { it.lastModified() }
            .map { f ->
                val raw = f.readText()
                val lines = raw.lines()
                val first = lines.firstOrNull().orEmpty().removePrefix("#").trim()
                val title = first.ifBlank { untitledLabel }
                val preview = lines.drop(1).firstOrNull { it.isNotBlank() }.orEmpty().trim()
                val modMs = f.lastModified()
                val createdMs = NOTE_CREATED_REGEX.matchEntire(f.name)?.groupValues?.get(1)?.toLongOrNull() ?: modMs
                MdNote(f.name, title, preview, raw, modMs, isPinned = f.name in pinned, createdMs = createdMs)
            }
    } catch (_: Exception) {
        emptyList()
    }

    fun softDeleteToTrash(fileName: String): DeletedNoteUndoItem? {
        val src = File(ensureDir(rootDir), fileName)
        if (!src.exists()) return null
        val wasPinned = isPinned(fileName)
        val dst = File(trashDir(), fileName)
        if (!moveFile(src, dst)) return null
        if (wasPinned) {
            writePinnedSet(readPinnedSet() - fileName)
        }
        return DeletedNoteUndoItem(fileName = fileName, wasPinned = wasPinned)
    }

    fun restoreFromTrash(item: DeletedNoteUndoItem): Boolean {
        val src = File(trashDir(), item.fileName)
        if (!src.exists()) return false
        val dst = File(ensureDir(rootDir), item.fileName)
        if (!moveFile(src, dst)) return false
        if (item.wasPinned) {
            writePinnedSet(readPinnedSet() + item.fileName)
        }
        return true
    }

    fun permanentlyDeleteFromTrash(fileName: String): Boolean = try {
        File(trashDir(), fileName).delete()
    } catch (_: Exception) {
        false
    }

    fun emptyTrash() {
        try {
            trashDir().listFiles()?.forEach { it.delete() }
        } catch (_: Exception) {
        }
    }

    private fun moveFile(src: File, dst: File): Boolean = try {
        if (dst.exists()) dst.delete()
        if (src.renameTo(dst)) {
            true
        } else {
            src.copyTo(dst, overwrite = true)
            src.delete()
        }
    } catch (_: Exception) {
        false
    }
}

object SearchNotesStore {
    const val DIR = "search_notes"

    private fun repo(context: Context): SearchNotesRepo = SearchNotesRepo(File(context.filesDir, DIR))

    fun readCustomOrder(context: Context): List<String> = try {
        val raw = context.defaultPrefs().getString(LightspeedPreferences.KEY_SEARCH_NOTES_CUSTOM_ORDER, null)
        if (raw.isNullOrBlank()) emptyList()
        else {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i -> arr.optString(i).takeIf { it.isNotBlank() } }
        }
    } catch (_: Exception) {
        emptyList()
    }

    fun saveCustomOrder(context: Context, order: List<String>) {
        try {
            val arr = JSONArray()
            order.distinct().forEach { arr.put(it) }
            context.defaultPrefs().edit()
                .putString(LightspeedPreferences.KEY_SEARCH_NOTES_CUSTOM_ORDER, arr.toString())
                .apply()
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
        } catch (e: Exception) {
            logSwallowed("SearchNotesStore", "saveCustomOrder", e)
        }
    }

    fun list(context: Context, sortMode: NoteSortMode = NoteSortMode.MODIFIED): List<MdNote> = try {
        val customOrder = if (sortMode == NoteSortMode.CUSTOM) readCustomOrder(context) else emptyList()
        repo(context).listNotes(lsString(R.string.search_note_untitled), sortMode, customOrder)
    } catch (e: Exception) {
        logSwallowed("SearchNotesStore", "list", e)
        emptyList()
    }

    fun listTrash(context: Context): List<MdNote> = try {
        repo(context).listTrash(lsString(R.string.search_note_untitled))
    } catch (e: Exception) {
        logSwallowed("SearchNotesStore", "listTrash", e)
        emptyList()
    }

    fun readDraft(context: Context): String = repo(context).readDraft()
    fun hasDraftContent(context: Context): Boolean = repo(context).hasDraftContent()
    fun saveDraft(context: Context, content: String) = repo(context).saveDraft(content)
    fun flushDraftForSync(context: Context, content: String) {
        repo(context).saveDraft(content)
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordScratchpadFlush(
            context = context,
            content = content,
            cleared = content.trim().isEmpty()
        )
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }
    fun clearDraft(context: Context) {
        repo(context).clearDraft()
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordScratchpadFlush(
            context = context,
            content = "",
            cleared = true
        )
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }
    fun promoteDraftToNote(context: Context): String? = repo(context).promoteDraftToNote()?.also { promotedName ->
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.clearLocalNoteDeletion(context, promotedName)
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordScratchpadFlush(
            context = context,
            content = "",
            cleared = true
        )
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }
    fun togglePin(context: Context, fileName: String): Boolean = repo(context).togglePin(fileName).also {
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }
    fun softDeleteToTrash(context: Context, fileName: String): DeletedNoteUndoItem? =
        repo(context).softDeleteToTrash(fileName)?.also {
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordLocalNoteDeletions(context, listOf(fileName))
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
        }
    fun restoreFromTrash(context: Context, item: DeletedNoteUndoItem): Boolean =
        repo(context).restoreFromTrash(item).also { ok ->
            if (ok) {
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.clearLocalNoteDeletion(context, item.fileName)
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
            }
        }
    fun permanentlyDeleteFromTrash(context: Context, fileName: String): Boolean =
        repo(context).permanentlyDeleteFromTrash(fileName).also { ok ->
            if (ok) {
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordLocalNoteDeletions(context, listOf(fileName))
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
            }
        }
    fun emptyTrash(context: Context) {
        val trashedNames = listTrash(context).map { it.fileName }
        repo(context).emptyTrash()
        if (trashedNames.isNotEmpty()) {
            com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.recordLocalNoteDeletions(context, trashedNames)
        }
        com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
    }

    fun save(context: Context, fileName: String, content: String) {
        try {
            repo(context).saveNote(fileName, content)
            if (fileName != SearchNotesRepo.DRAFT_FILE) {
                val cleanName = if (fileName.endsWith(".md")) fileName else "$fileName.md"
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.clearLocalNoteDeletion(context, cleanName)
                com.sbf.lightspeed.system.sync.LightspeedSafSyncEngine.scheduleDebouncedSync(context)
            }
        } catch (e: Exception) {
            logSwallowed("SearchNotesStore", "save", e)
        }
    }
}
