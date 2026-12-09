package io.github.hald2020aa.mdm

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import io.github.hald2020aa.mdm.core.Category
import io.github.hald2020aa.mdm.core.Download
import java.io.File

/** A file or folder, either a plain one or a document in the tree the user chose. */
data class Entry(
    val name: String,
    val size: Long,
    val modified: Long,
    val isFolder: Boolean,
    val file: File? = null,
    val uri: Uri? = null,
)

object Storage {
    fun publicFolder(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "MisterDownloadManager")

    private fun staging(context: Context): File = File(context.getExternalFilesDir(null) ?: context.filesDir, "working")

    fun isStaging(context: Context, path: String) = path.startsWith(staging(context).path)

    /** Where the engine writes: the engine needs real paths, so a chosen tree is filled afterwards. */
    fun workFolder(context: Context, treeUri: String): File =
        (if (treeUri.isEmpty()) publicFolder() else staging(context)).apply { mkdirs() }

    private fun entry(f: File) = Entry(f.name, if (f.isDirectory) 0 else f.length(), f.lastModified(), f.isDirectory, file = f)
    private fun entry(d: DocumentFile) =
        Entry(d.name ?: "?", if (d.isDirectory) 0 else d.length(), d.lastModified(), d.isDirectory, uri = d.uri)

    fun entryOf(context: Context, d: Download): Entry? {
        d.contentUri?.let { stored ->
            val uri = Uri.parse(stored)
            val doc = DocumentFile.fromSingleUri(context, uri)
            return doc?.takeIf { it.exists() }?.let(::entry)
        }
        return d.filePath?.let(::File)?.takeIf { it.exists() }?.let(::entry)
    }

    /** What a folder holds, unfinished downloads left out. `folder` null = the download folder. */
    fun list(context: Context, treeUri: String, folder: Entry?): List<Entry> {
        val entries = when {
            folder?.file != null -> folder.file.listFiles().orEmpty().map(::entry)
            folder?.uri != null -> DocumentFile.fromTreeUri(context, folder.uri)?.listFiles().orEmpty().map(::entry)
            treeUri.isNotEmpty() -> DocumentFile.fromTreeUri(context, Uri.parse(treeUri))?.listFiles().orEmpty().map(::entry)
            else -> publicFolder().listFiles().orEmpty().map(::entry)
        }
        return entries.filterNot { it.name.endsWith(".mdm.part") || it.name.startsWith(".") }
            .sortedWith(compareByDescending<Entry> { it.isFolder }.thenByDescending { it.modified })
    }

    fun moveToTree(context: Context, source: File, treeUri: String): Entry {
        val tree = DocumentFile.fromTreeUri(context, Uri.parse(treeUri)) ?: error("the chosen folder is not available")
        val moved = copyInto(context, source, tree)
        // Only once every byte has been copied.
        source.deleteRecursively()
        return entry(moved)
    }

    private fun copyInto(context: Context, source: File, folder: DocumentFile): DocumentFile {
        if (source.isDirectory) {
            val made = folder.createDirectory(source.name) ?: error("can't create ${source.name}")
            source.listFiles().orEmpty().forEach { copyInto(context, it, made) }
            return made
        }
        val target = folder.createFile(mimeOf(source.name), source.name) ?: error("can't create ${source.name}")
        try {
            val copied = context.contentResolver.openOutputStream(target.uri).use { out ->
                checkNotNull(out)
                source.inputStream().use { it.copyTo(out, 1 shl 16) }
            }
            check(copied == source.length()) { "the copy is incomplete" }
        } catch (e: Exception) {
            target.delete()
            throw e
        }
        return target
    }

    fun mimeOf(name: String): String {
        val extension = Category.extensionOf(name)
        return when (extension) {
            "apk" -> "application/vnd.android.package-archive"
            "mkv" -> "video/x-matroska"
            else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        }
    }

    fun shareUri(context: Context, entry: Entry): Uri? =
        entry.uri ?: entry.file?.let {
            runCatching { FileProvider.getUriForFile(context, "${context.packageName}.files", it) }.getOrNull()
        }

    private fun launch(context: Context, intent: Intent, failure: String) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            .onFailure { Toast.makeText(context, failure, Toast.LENGTH_LONG).show() }
    }

    fun open(context: Context, entry: Entry, failure: String) {
        val uri = shareUri(context, entry) ?: return Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(entry.name))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(context, intent, failure)
    }

    fun share(context: Context, entry: Entry, failure: String) {
        val uri = shareUri(context, entry) ?: return Toast.makeText(context, failure, Toast.LENGTH_LONG).show()
        val send = Intent(Intent.ACTION_SEND).setType(mimeOf(entry.name)).putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        launch(context, Intent.createChooser(send, entry.name), failure)
    }

    fun rename(context: Context, entry: Entry, name: String): Entry {
        val clean = io.github.hald2020aa.mdm.core.Links.clean(name)
        require(clean.isNotEmpty())
        entry.file?.let { from ->
            val to = File(from.parentFile, clean)
            check(!to.exists() && from.renameTo(to)) { "can't rename" }
            return entry(to)
        }
        val uri = android.provider.DocumentsContract.renameDocument(context.contentResolver, entry.uri!!, clean)
            ?: error("can't rename")
        return entry.copy(name = clean, uri = uri)
    }

    fun delete(context: Context, entry: Entry): Boolean =
        entry.file?.deleteRecursively()
            ?: runCatching { android.provider.DocumentsContract.deleteDocument(context.contentResolver, entry.uri!!) }
                .getOrDefault(false)
}
