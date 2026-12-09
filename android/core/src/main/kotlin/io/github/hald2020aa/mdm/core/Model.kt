package io.github.hald2020aa.mdm.core

/** HTTP(S)/FTP downloads go to the MDM engine; torrents and magnets to its torrent crate. */
enum class Kind { FILE, TORRENT }

enum class Status {
    QUEUED, ACTIVE, PAUSED, COMPLETED, FAILED, CANCELLED, WAITING_NETWORK, WAITING_RETRY, SCHEDULED;

    val isRunningOrPending get() = this == QUEUED || this == ACTIVE || this == WAITING_NETWORK || this == WAITING_RETRY
    val isStopped get() = this == PAUSED || this == FAILED || this == CANCELLED
}

enum class Priority { LOW, NORMAL, HIGH }

enum class Category { VIDEO, AUDIO, ARCHIVE, DOCUMENT, APP, IMAGE, OTHER;
    companion object {
        private val byExtension: Map<String, Category> = buildMap {
            listOf("mp4", "mkv", "avi", "mov", "webm", "flv", "wmv", "m4v", "3gp", "ts", "mpg", "mpeg").forEach { put(it, VIDEO) }
            listOf("mp3", "m4a", "flac", "wav", "ogg", "opus", "aac", "wma").forEach { put(it, AUDIO) }
            listOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "zst", "tgz", "iso", "img").forEach { put(it, ARCHIVE) }
            listOf("pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "odt", "csv", "rtf").forEach { put(it, DOCUMENT) }
            listOf("apk", "apks", "xapk", "apkm", "exe", "msi", "deb", "dmg").forEach { put(it, APP) }
            listOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "svg", "heic", "avif").forEach { put(it, IMAGE) }
        }

        fun of(fileName: String): Category = byExtension[extensionOf(fileName)] ?: OTHER

        fun extensionOf(fileName: String): String =
            fileName.substringAfterLast('.', "").lowercase().takeIf { it.length in 1..8 && it.all(Char::isLetterOrDigit) } ?: ""
    }
}

data class Download(
    val id: String,
    val kind: Kind = Kind.FILE,
    val url: String,
    /** Shown name; replaced by the name the server gives unless [userNamed]. */
    val fileName: String,
    val userNamed: Boolean = false,
    /** Folder the engine writes into. */
    val folder: String,
    /** The engine's actual destination, known once it has started. */
    val filePath: String? = null,
    /** Where a finished file was moved when the chosen folder is a Storage Access Framework tree. */
    val contentUri: String? = null,
    val totalBytes: Long? = null,
    val downloadedBytes: Long = 0,
    val status: Status = Status.QUEUED,
    val priority: Priority = Priority.NORMAL,
    val connections: Int = 8,
    /** Bytes per second; 0 = unlimited. */
    val speedLimit: Long = 0,
    val headers: Map<String, String> = emptyMap(),
    val checksum: String = "",
    val error: String? = null,
    val warning: String? = null,
    val resumable: Boolean? = null,
    val createdAt: Long = 0,
    val completedAt: Long? = null,
    val activeMillis: Long = 0,
    val attempts: Int = 0,
    val retryAt: Long? = null,
    val startAt: Long? = null,
    /** Runs only inside the Scheduler's window. */
    val useScheduler: Boolean = false,
) {
    val category get() = Category.of(fileName)
    val extension get() = if (kind == Kind.TORRENT && Category.extensionOf(fileName).isEmpty()) "torrent" else Category.extensionOf(fileName)
    val progress: Float?
        get() = when {
            status == Status.COMPLETED -> 1f
            totalBytes == null || totalBytes <= 0 -> null
            else -> (downloadedBytes.toDouble() / totalBytes).toFloat().coerceIn(0f, 1f)
        }
}

enum class ThemeStyle { NEON, AMOLED }
enum class Language { SYSTEM, ARABIC, ENGLISH }
enum class SearchEngine(val template: String) {
    GOOGLE("https://www.google.com/search?q=%s"),
    DUCKDUCKGO("https://duckduckgo.com/?q=%s"),
    BING("https://www.bing.com/search?q=%s"),
}

data class Settings(
    /** Empty = the app's folder in the public Download directory. */
    val treeUri: String = "",
    val maxConcurrent: Int = 3,
    val connections: Int = 8,
    /** Bytes per second across all downloads; 0 = unlimited. */
    val globalSpeedLimit: Long = 0,
    val allowWifi: Boolean = true,
    val allowMobile: Boolean = true,
    val notifications: Boolean = true,
    val autoResume: Boolean = true,
    val autoRetry: Boolean = true,
    val maxRetries: Int = 5,
    val defaultPriority: Priority = Priority.NORMAL,
    val theme: ThemeStyle = ThemeStyle.NEON,
    val glow: Boolean = true,
    val language: Language = Language.SYSTEM,
    val searchEngine: SearchEngine = SearchEngine.GOOGLE,
    val homePage: String = "",
    val javaScript: Boolean = true,
    val thirdPartyCookies: Boolean = false,
    /** Empty = the engine's automatic User-Agent. */
    val userAgent: String = "",
    /** http://host:port or socks5://host:port; empty = direct. */
    val proxy: String = "",
    val connectTimeoutSeconds: Int = 30,
    val scheduleEnabled: Boolean = false,
    /** Minutes from midnight. */
    val scheduleStart: Int = 2 * 60,
    val scheduleStop: Int = 7 * 60,
    /** java.util.Calendar days: 1 = Sunday … 7 = Saturday. */
    val scheduleDays: Set<Int> = setOf(1, 2, 3, 4, 5, 6, 7),
    val compactList: Boolean = false,
)
