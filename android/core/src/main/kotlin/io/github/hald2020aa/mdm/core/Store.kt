package io.github.hald2020aa.mdm.core

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonObjectBuilder
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class Saved(val downloads: List<Download>, val settings: Settings)

fun JsonObject.str(key: String): String? = (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.content
fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.content?.toLongOrNull()
fun JsonObject.int(key: String): Int? = long(key)?.toInt()
fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.content?.toBooleanStrictOrNull()
private inline fun <reified E : Enum<E>> JsonObject.enum(key: String, default: E): E =
    str(key)?.let { name -> enumValues<E>().firstOrNull { it.name == name } } ?: default
private fun JsonObjectBuilder.opt(key: String, value: String?) { if (value != null) put(key, value) }
private fun JsonObjectBuilder.opt(key: String, value: Long?) { if (value != null) put(key, value) }

object Codec {
    /** Headers that carry credentials are saved apart from the list (see [Store]). */
    private val secretHeaders = setOf("cookie", "authorization", "proxy-authorization")
    fun isSecret(header: String) = header.lowercase() in secretHeaders

    fun download(d: Download, withSecrets: Boolean = true): JsonObject = buildJsonObject {
        put("id", d.id); put("kind", d.kind.name); put("url", d.url); put("fileName", d.fileName)
        put("userNamed", d.userNamed); put("folder", d.folder); opt("filePath", d.filePath)
        opt("contentUri", d.contentUri); opt("totalBytes", d.totalBytes); put("downloadedBytes", d.downloadedBytes)
        put("status", d.status.name); put("priority", d.priority.name); put("connections", d.connections)
        put("speedLimit", d.speedLimit)
        put("headers", buildJsonObject { d.headers.filter { withSecrets || !isSecret(it.key) }.forEach { (k, v) -> put(k, v) } })
        put("checksum", d.checksum); opt("error", d.error); opt("warning", d.warning)
        d.resumable?.let { put("resumable", it) }
        put("createdAt", d.createdAt); opt("completedAt", d.completedAt); put("activeMillis", d.activeMillis)
        put("attempts", d.attempts); opt("retryAt", d.retryAt); opt("startAt", d.startAt)
        put("useScheduler", d.useScheduler)
    }

    fun download(o: JsonObject): Download? {
        val id = o.str("id") ?: return null
        val url = o.str("url") ?: return null
        return Download(
            id = id, kind = o.enum("kind", Kind.FILE), url = url,
            fileName = o.str("fileName") ?: Links.fileName(url), userNamed = o.bool("userNamed") ?: false,
            folder = o.str("folder") ?: return null, filePath = o.str("filePath"), contentUri = o.str("contentUri"),
            totalBytes = o.long("totalBytes"), downloadedBytes = o.long("downloadedBytes") ?: 0,
            status = o.enum("status", Status.PAUSED), priority = o.enum("priority", Priority.NORMAL),
            connections = o.int("connections") ?: 8, speedLimit = o.long("speedLimit") ?: 0,
            headers = (o["headers"] as? JsonObject)?.mapValues { it.value.jsonPrimitive.content } ?: emptyMap(),
            checksum = o.str("checksum") ?: "", error = o.str("error"), warning = o.str("warning"),
            resumable = o.bool("resumable"), createdAt = o.long("createdAt") ?: 0,
            completedAt = o.long("completedAt"), activeMillis = o.long("activeMillis") ?: 0,
            attempts = o.int("attempts") ?: 0, retryAt = o.long("retryAt"), startAt = o.long("startAt"),
            useScheduler = o.bool("useScheduler") ?: false,
        )
    }

    fun settings(s: Settings): JsonObject = buildJsonObject {
        put("treeUri", s.treeUri); put("maxConcurrent", s.maxConcurrent); put("connections", s.connections)
        put("globalSpeedLimit", s.globalSpeedLimit); put("allowWifi", s.allowWifi); put("allowMobile", s.allowMobile)
        put("notifications", s.notifications); put("autoResume", s.autoResume); put("autoRetry", s.autoRetry)
        put("maxRetries", s.maxRetries); put("defaultPriority", s.defaultPriority.name); put("theme", s.theme.name)
        put("glow", s.glow); put("language", s.language.name); put("searchEngine", s.searchEngine.name)
        put("homePage", s.homePage); put("javaScript", s.javaScript); put("thirdPartyCookies", s.thirdPartyCookies)
        put("userAgent", s.userAgent); put("proxy", s.proxy); put("connectTimeoutSeconds", s.connectTimeoutSeconds)
        put("scheduleEnabled", s.scheduleEnabled); put("scheduleStart", s.scheduleStart); put("scheduleStop", s.scheduleStop)
        put("scheduleDays", buildJsonArray { s.scheduleDays.sorted().forEach { add(JsonPrimitive(it)) } })
        put("compactList", s.compactList)
    }

    fun settings(o: JsonObject): Settings {
        val d = Settings()
        return Settings(
            treeUri = o.str("treeUri") ?: d.treeUri,
            maxConcurrent = (o.int("maxConcurrent") ?: d.maxConcurrent).coerceIn(1, 10),
            connections = (o.int("connections") ?: d.connections).coerceIn(1, 32),
            globalSpeedLimit = o.long("globalSpeedLimit") ?: d.globalSpeedLimit,
            allowWifi = o.bool("allowWifi") ?: d.allowWifi, allowMobile = o.bool("allowMobile") ?: d.allowMobile,
            notifications = o.bool("notifications") ?: d.notifications, autoResume = o.bool("autoResume") ?: d.autoResume,
            autoRetry = o.bool("autoRetry") ?: d.autoRetry, maxRetries = (o.int("maxRetries") ?: d.maxRetries).coerceIn(0, 50),
            defaultPriority = o.enum("defaultPriority", d.defaultPriority), theme = o.enum("theme", d.theme),
            glow = o.bool("glow") ?: d.glow, language = o.enum("language", d.language),
            searchEngine = o.enum("searchEngine", d.searchEngine), homePage = o.str("homePage") ?: d.homePage,
            javaScript = o.bool("javaScript") ?: d.javaScript,
            thirdPartyCookies = o.bool("thirdPartyCookies") ?: d.thirdPartyCookies,
            userAgent = o.str("userAgent") ?: d.userAgent, proxy = o.str("proxy") ?: d.proxy,
            connectTimeoutSeconds = (o.int("connectTimeoutSeconds") ?: d.connectTimeoutSeconds).coerceIn(5, 120),
            scheduleEnabled = o.bool("scheduleEnabled") ?: d.scheduleEnabled,
            scheduleStart = (o.int("scheduleStart") ?: d.scheduleStart).coerceIn(0, 1439),
            scheduleStop = (o.int("scheduleStop") ?: d.scheduleStop).coerceIn(0, 1439),
            scheduleDays = (o["scheduleDays"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.content.toIntOrNull() }?.toSet() ?: d.scheduleDays,
            compactList = o.bool("compactList") ?: d.compactList,
        )
    }
}

/** Transforms the credential headers before they reach the disk (the app encrypts them). */
interface SecretBox {
    fun seal(plain: String): String
    fun open(sealed: String): String?
}

/**
 * The list and the settings in one JSON file, replaced atomically, with the previous version kept
 * beside it. Cookies and logins are only written when a [SecretBox] can seal them.
 */
class Store(private val file: File, private val secrets: SecretBox? = null) {
    private val backup = File(file.path + ".bak")

    fun load(): Saved = read(file) ?: read(backup) ?: Saved(emptyList(), Settings())

    private fun read(from: File): Saved? = runCatching {
        if (!from.isFile) return null
        val root = Json.parseToJsonElement(from.readText()).jsonObject
        val downloads = root.getValue("downloads").jsonArray.mapNotNull { element ->
            val o = element.jsonObject
            Codec.download(o)?.let { d ->
                val opened = o.str("sealed")?.let { secrets?.open(it) }
                    ?.let { Json.parseToJsonElement(it).jsonObject.mapValues { e -> e.value.jsonPrimitive.content } }
                if (opened == null) d else d.copy(headers = d.headers + opened)
            }
        }
        Saved(downloads, Codec.settings(root.getValue("settings").jsonObject))
    }.getOrNull()

    fun save(saved: Saved) {
        val root = buildJsonObject {
            put("version", 1)
            put("settings", Codec.settings(saved.settings))
            put("downloads", buildJsonArray {
                for (d in saved.downloads) {
                    val plain = Codec.download(d, withSecrets = false)
                    val secret = d.headers.filter { Codec.isSecret(it.key) }
                    if (secret.isEmpty() || secrets == null) add(plain) else {
                        val sealed = secrets.seal(buildJsonObject { secret.forEach { (k, v) -> put(k, v) } }.toString())
                        add(JsonObject(plain + ("sealed" to JsonPrimitive(sealed))))
                    }
                }
            })
        }
        file.parentFile?.mkdirs()
        val temp = File(file.path + ".tmp")
        FileOutputStream(temp).use { out ->
            out.write(root.toString().toByteArray())
            out.fd.sync()
        }
        if (read(file) != null) Files.copy(file.toPath(), backup.toPath(), StandardCopyOption.REPLACE_EXISTING)
        Files.move(temp.toPath(), file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
    }
}
