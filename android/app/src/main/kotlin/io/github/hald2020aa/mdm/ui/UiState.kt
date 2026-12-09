package io.github.hald2020aa.mdm.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.listSaver
import io.github.hald2020aa.mdm.Controller
import io.github.hald2020aa.mdm.Storage
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Status

enum class Tab { HOME, BROWSER, DOWNLOADS, SCHEDULER, FILES }

enum class Filter {
    ALL, ACTIVE, COMPLETED, STOPPED;

    fun accepts(d: Download) = when (this) {
        ALL -> true
        ACTIVE -> d.status.isRunningOrPending || d.status == Status.SCHEDULED
        COMPLETED -> d.status == Status.COMPLETED
        STOPPED -> d.status.isStopped
    }

    fun label() = when (this) {
        ALL -> tr("All downloads", "جميع التنزيلات")
        ACTIVE -> tr("Active", "النشطة")
        COMPLETED -> tr("Completed", "المكتملة")
        STOPPED -> tr("Stopped", "المتوقفة")
    }
}

/** The dialogs, one at a time. */
sealed interface Sheet {
    data class AddLink(val url: String = "", val name: String = "", val headers: Map<String, String> = emptyMap()) : Sheet
    data class Batch(val text: String = "") : Sheet
    data object Torrent : Sheet
    data object Video : Sheet
    data class Properties(val id: String) : Sheet
    data class Rename(val id: String) : Sheet
    data class Delete(val id: String) : Sheet
    data class Cancel(val id: String) : Sheet
    data class Address(val id: String) : Sheet
    data class Schedule(val id: String) : Sheet
    data object About : Sheet
}

/** A media file a web page loaded, with what the server needs to give it again. */
data class Media(val url: String, val page: String, val headers: Map<String, String>)

/** What the screens show. Kept across recreation; folding and unfolding don't recreate. */
class UiState(
    tab: Tab = Tab.DOWNLOADS,
    filter: Filter = Filter.ALL,
    category: Category? = null,
    selected: String? = null,
    details: Boolean = false,
    settings: Boolean = false,
    search: String? = null,
    folder: String? = null,
    others: Boolean = false,
    pages: List<String> = listOf(""),
    page: Int = 0,
) {
    var tab by mutableStateOf(tab)
    var filter by mutableStateOf(filter)
    var category by mutableStateOf(category)
        private set
    /** The two-pane design's "Other" tab: everything that is not video, music or compressed. */
    var others by mutableStateOf(others)
        private set
    var selected by mutableStateOf(selected)
    /** The phone layout's full-screen details. */
    var details by mutableStateOf(details)
    var settings by mutableStateOf(settings)
    var search by mutableStateOf(search)
    /** A folder path the files screen should open at. */
    var folder by mutableStateOf(folder)
    var sheet by mutableStateOf<Sheet?>(null)
    /** The browser's tabs; kept while moving between screens and layouts. */
    val browser = Browser(pages, page)
    /** Whole video and audio files the browser's pages loaded, newest first. */
    val media = mutableStateListOf<Media>()

    fun pick(filter: Filter, category: Category? = null, others: Boolean = false) {
        this.filter = filter
        this.category = category
        this.others = others
    }

    fun inKind(d: Download) = when {
        others -> isOther(d)
        else -> category == null || d.category == category
    }

    fun filtered(all: List<Download>): List<Download> {
        val query = search?.trim().orEmpty()
        return all.filter { d ->
            filter.accepts(d) && inKind(d) &&
                (query.isEmpty() || d.fileName.contains(query, true) || d.url.contains(query, true))
        }
    }

    fun back(): Boolean {
        when {
            sheet != null -> sheet = null
            settings -> settings = false
            details -> details = false
            search != null -> search = null
            tab != Tab.DOWNLOADS -> tab = Tab.DOWNLOADS
            else -> return false
        }
        return true
    }

    companion object {
        fun isOther(d: Download) = d.category != Category.VIDEO && d.category != Category.AUDIO && d.category != Category.ARCHIVE

        val saver: Saver<UiState, Any> = listSaver(
            save = {
                listOf(it.tab.name, it.filter.name, it.category?.name ?: "", it.selected ?: "", it.details,
                    it.settings, it.search ?: "\u0000", it.folder ?: "", it.others, it.browser.addresses().joinToString("\n"), it.browser.current)
            },
            restore = {
                UiState(
                    tab = Tab.valueOf(it[0] as String),
                    filter = Filter.valueOf(it[1] as String),
                    category = (it[2] as String).takeIf(String::isNotEmpty)?.let(Category::valueOf),
                    selected = (it[3] as String).ifEmpty { null },
                    details = it[4] as Boolean,
                    settings = it[5] as Boolean,
                    search = (it[6] as String).takeIf { s -> s != "\u0000" },
                    folder = (it[7] as String).ifEmpty { null },
                    others = it[8] as Boolean,
                    pages = (it[9] as String).split("\n"),
                    page = it[10] as Int,
                )
            },
        )
    }
}

/** What the screens can do to a download. */
class Actions(private val context: Context, private val controller: Controller, private val ui: UiState) {
    private val missing get() = tr("The file can't be opened", "تعذر فتح الملف")

    fun open(d: Download) {
        val entry = Storage.entryOf(context, d)
        if (entry == null) android.widget.Toast.makeText(context, tr("The file is no longer there", "الملف لم يعد موجوداً"), android.widget.Toast.LENGTH_LONG).show()
        else if (entry.isFolder) openFolder(d)
        else Storage.open(context, entry, missing)
    }

    fun share(d: Download) {
        Storage.entryOf(context, d)?.takeUnless { it.isFolder }?.let { Storage.share(context, it, missing) }
    }

    fun openFolder(d: Download) {
        val path = d.filePath?.let { java.io.File(it) }
        ui.folder = when {
            d.contentUri != null || path == null -> null
            path.isDirectory -> path.path
            else -> path.parent
        }
        ui.details = false
        ui.tab = Tab.FILES
    }

    fun toggle(d: Download) {
        if (d.status.isRunningOrPending || d.status == Status.SCHEDULED) controller.run { pause(d.id) }
        else controller.run { resume(d.id) }
    }
}
