package io.github.hald2020aa.mdm.core

enum class EngineState { STARTING, DOWNLOADING, VERIFYING, STOPPING, DONE, FAILED, STOPPED }

enum class ConnectionState { CONNECTING, RECEIVING, RETRYING, FINISHED, FAILED }

data class Connection(val id: Int, val downloaded: Long, val speed: Long, val state: ConnectionState)

data class EngineSnapshot(
    val state: EngineState,
    val size: Long? = null,
    val downloaded: Long = 0,
    val filePath: String? = null,
    val resumable: Boolean? = null,
    val segments: List<Segment> = emptyList(),
    val connections: List<Connection> = emptyList(),
    val error: String? = null,
    /** The failure may pass by itself (network, busy server). */
    val retryable: Boolean = false,
    val warning: String? = null,
    val peers: Int? = null,
)

/** The native engine, as the coordinator needs it. Every call returns quickly. */
interface Engine {
    /** Starts or resumes. Returns why it could not, or null. */
    fun start(download: Download, settings: Settings): String?
    /** Stops and keeps the partial data. */
    fun stop(id: String)
    /** Stops and forgets; deletes partial data, and the finished file too when asked. */
    fun remove(download: Download, deleteFile: Boolean)
    fun snapshot(id: String): EngineSnapshot?
    fun setSpeedLimit(id: String, bytesPerSecond: Long)
    fun setGlobalLimit(bytesPerSecond: Long)
}
