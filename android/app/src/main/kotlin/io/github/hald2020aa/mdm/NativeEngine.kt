package io.github.hald2020aa.mdm

import android.content.Context
import io.github.hald2020aa.mdm.core.Connection
import io.github.hald2020aa.mdm.core.ConnectionState
import io.github.hald2020aa.mdm.core.Download
import io.github.hald2020aa.mdm.core.Engine
import io.github.hald2020aa.mdm.core.EngineSnapshot
import io.github.hald2020aa.mdm.core.EngineState
import io.github.hald2020aa.mdm.core.Segment
import io.github.hald2020aa.mdm.core.Settings
import io.github.hald2020aa.mdm.core.Status
import org.json.JSONArray
import org.json.JSONObject

data class Probe(val fileName: String, val size: Long?, val webPage: Boolean)

/** The Rust engines (crates/mobile). */
object NativeEngine : Engine {
    private var failure: String? = null

    @JvmStatic private external fun nativeInit(context: Context, dataDir: String): String
    @JvmStatic private external fun nativeCall(request: String): String

    fun init(context: Context) {
        failure = try {
            System.loadLibrary("mdmmobile")
            nativeInit(context.applicationContext, context.filesDir.resolve("engine").path).ifEmpty { null }
        } catch (e: UnsatisfiedLinkError) {
            "the download engine could not be loaded: ${e.message}"
        }
    }

    private fun call(request: JSONObject): JSONObject {
        failure?.let { return JSONObject().put("error", it) }
        return JSONObject(nativeCall(request.toString()))
    }

    private fun JSONObject.text(key: String): String? = if (isNull(key)) null else optString(key).ifEmpty { null }
    private fun JSONObject.number(key: String): Long? = if (isNull(key)) null else optLong(key)
    private fun request(op: String, id: String) = JSONObject().put("op", op).put("id", id)

    private fun options(o: JSONObject, settings: Settings, headers: Map<String, String>): JSONObject {
        val agent = headers.entries.firstOrNull { it.key.equals("User-Agent", true) }?.value ?: settings.userAgent
        val rest = JSONObject()
        headers.filterKeys { !it.equals("User-Agent", true) }.forEach { (k, v) -> rest.put(k, v) }
        return o.put("headers", rest).put("userAgent", agent).put("proxy", settings.proxy)
            .put("connectTimeout", settings.connectTimeoutSeconds)
    }

    override fun start(download: Download, settings: Settings): String? {
        val o = options(request("start", download.id), settings, download.headers)
            .put("kind", download.kind.name)
            .put("url", download.url)
            .put("folder", download.folder)
            .put("filePath", download.filePath ?: "")
            .put("fileName", download.fileName)
            .put("userNamed", download.userNamed)
            .put("downloaded", download.downloadedBytes)
            .put("connections", download.connections)
            .put("speedLimit", download.speedLimit)
            .put("checksum", download.checksum)
        return call(o).text("error")
    }

    override fun stop(id: String) { call(request("stop", id)) }

    override fun remove(download: Download, deleteFile: Boolean) {
        call(
            request("remove", download.id)
                .put("kind", download.kind.name)
                .put("filePath", download.filePath ?: "")
                .put("deleteFile", deleteFile)
                .put("completed", download.status == Status.COMPLETED),
        )
    }

    override fun snapshot(id: String): EngineSnapshot? {
        val o = call(request("snapshot", id))
        val state = o.text("state")?.let { name -> EngineState.values().firstOrNull { it.name == name } }
            ?: return o.text("error")?.let { EngineSnapshot(EngineState.FAILED, error = it) }
        val segments = o.optJSONArray("segments") ?: JSONArray()
        val connections = o.optJSONArray("connections") ?: JSONArray()
        return EngineSnapshot(
            state = state,
            size = o.number("size"),
            downloaded = o.optLong("downloaded"),
            filePath = o.text("filePath"),
            resumable = if (o.isNull("resumable")) null else o.optBoolean("resumable"),
            segments = List(segments.length()) { i ->
                val s = segments.getJSONArray(i)
                Segment(s.getLong(0), s.getLong(1), s.getLong(2))
            },
            connections = List(connections.length()) { i ->
                val c = connections.getJSONObject(i)
                Connection(c.getInt("id"), c.getLong("downloaded"), c.getLong("speed"), ConnectionState.valueOf(c.getString("state")))
            },
            error = o.text("error"),
            retryable = o.optBoolean("retryable"),
            warning = o.text("warning"),
            peers = if (o.isNull("peers")) null else o.optInt("peers"),
        )
    }

    override fun setSpeedLimit(id: String, bytesPerSecond: Long) {
        call(request("limit", id).put("bps", bytesPerSecond))
    }

    override fun setGlobalLimit(bytesPerSecond: Long) {
        call(JSONObject().put("op", "globalLimit").put("bps", bytesPerSecond))
    }

    /** Blocks until the server answers; call off the main thread. Throws with the reason. */
    fun probe(url: String, headers: Map<String, String>, settings: Settings): Probe {
        val o = call(options(JSONObject().put("op", "probe").put("url", url).put("connections", 1), settings, headers))
        o.text("error")?.let { error(it) }
        return Probe(o.optString("fileName"), o.number("size"), o.optBoolean("webPage"))
    }
}
