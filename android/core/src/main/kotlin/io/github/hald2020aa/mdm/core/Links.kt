package io.github.hald2020aa.mdm.core

import java.net.URI
import java.net.URLDecoder

object Links {
    private val schemes = listOf("http://", "https://", "ftp://", "ftps://", "ftpes://")
    private val found = Regex("""(?i)\b(?:https?|ftps?|ftpes)://[^\s<>"']+|magnet:\?[^\s<>"']+""")
    private val pattern = Regex("""\[(\d{1,9})-(\d{1,9})]|\[([a-z])-([a-z])]|\[([A-Z])-([A-Z])]""")
    const val MAX_BATCH = 1000

    fun isMagnet(text: String) = text.trim().startsWith("magnet:?", ignoreCase = true)

    fun isSupported(text: String): Boolean {
        val t = text.trim()
        if (t.any { it.isWhitespace() }) return false
        if (isMagnet(t)) return t.contains("xt=urn:bt", ignoreCase = true)
        val scheme = schemes.firstOrNull { t.startsWith(it, ignoreCase = true) } ?: return false
        val authority = t.substring(scheme.length).substringBefore('/').substringBefore('?').substringBefore('#')
        return authority.substringAfterLast('@').isNotEmpty()
    }

    fun extract(text: String): List<String> =
        found.findAll(text).map { it.value.trimEnd('.', ',', ';', ')') }.filter(::isSupported).distinct().toList()

    /**
     * IDM-style batch patterns: `file[1-20].zip`, `img[001-100].jpg`, `part[a-f].bin`.
     * Several patterns make every combination. Throws if the list would pass [MAX_BATCH].
     */
    fun expandBatch(template: String): List<String> {
        val match = pattern.find(template) ?: return listOf(template)
        val g = match.groupValues
        val values: List<String> = if (g[1].isNotEmpty()) {
            val from = g[1].toLong()
            val to = g[2].toLong()
            require(from <= to) { "range is reversed" }
            require(to - from < MAX_BATCH) { "too many links" }
            val width = if (g[1].length > 1 && g[1].startsWith("0")) g[1].length else 0
            (from..to).map { it.toString().padStart(width, '0') }
        } else {
            val from = g[3].ifEmpty { g[5] }[0]
            val to = g[4].ifEmpty { g[6] }[0]
            require(from <= to) { "range is reversed" }
            (from..to).map { it.toString() }
        }
        val out = ArrayList<String>()
        for (value in values) {
            out += expandBatch(template.replaceRange(match.range, value))
            require(out.size <= MAX_BATCH) { "too many links" }
        }
        return out
    }

    fun fileName(url: String): String {
        if (isMagnet(url)) {
            val name = url.substringAfter("dn=", "").substringBefore('&')
            return clean(decode(name)).ifEmpty { "torrent" }
        }
        val path = runCatching { URI(url.trim()).rawPath }.getOrNull()
            ?: url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#')
        val last = path.trimEnd('/').substringAfterLast('/')
        return clean(decode(last)).ifEmpty { "download" }
    }

    private fun decode(s: String): String =
        runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)

    /** A single safe path component. */
    fun clean(name: String): String =
        name.map { if (it.code < 32 || it in "/\\:*?\"<>|") '_' else it }.joinToString("")
            .trim().trim('.').take(180)

    /** What the browser's address bar should load for what was typed. */
    fun address(typed: String, engine: SearchEngine): String {
        val t = typed.trim()
        if (t.startsWith("http://", true) || t.startsWith("https://", true)) return t
        val host = t.substringBefore('/').substringBefore(':')
        val looksLikeHost = !t.contains(' ') && host.contains('.') && !host.startsWith('.') && !host.endsWith('.')
        return if (looksLikeHost) "https://$t" else engine.template.format(java.net.URLEncoder.encode(t, "UTF-8"))
    }

    private val directMedia = setOf("mp4", "mkv", "webm", "mov", "m4v", "mp3", "m4a", "flac", "ogg", "wav", "aac")

    /** A page resource that is a whole video or audio file (not a streaming playlist). */
    fun isDirectMedia(url: String): Boolean =
        (url.startsWith("http://") || url.startsWith("https://")) &&
            Category.extensionOf(url.substringBefore('?').substringBefore('#').substringAfterLast('/')) in directMedia
}
