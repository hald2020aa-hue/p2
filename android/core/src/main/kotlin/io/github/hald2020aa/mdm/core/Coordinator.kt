package io.github.hald2020aa.mdm.core

import java.util.TimeZone

data class NewDownload(
    val url: String,
    val fileName: String? = null,
    val headers: Map<String, String> = emptyMap(),
    val checksum: String = "",
    val connections: Int? = null,
    val priority: Priority? = null,
    val startNow: Boolean = true,
    val startAt: Long? = null,
    val useScheduler: Boolean = false,
    /** For a torrent given as a file, the app's copy of it; [url] then names the same path. */
    val torrent: Boolean = false,
)

sealed interface AddResult {
    data class Added(val id: String) : AddResult
    data class Duplicate(val id: String) : AddResult
    data class Invalid(val reason: String) : AddResult
}

/** What a download is doing right now; not persisted. */
data class Live(
    val speed: Long = 0,
    val averageSpeed: Long = 0,
    val history: List<Long> = emptyList(),
    val snapshot: EngineSnapshot? = null,
)

data class AppState(
    val downloads: List<Download> = emptyList(),
    val live: Map<String, Live> = emptyMap(),
    val settings: Settings = Settings(),
    val totalSpeed: Long = 0,
    val totalHistory: List<Long> = emptyList(),
    val network: NetState = NetState(connected = true, metered = false),
)

sealed interface Event {
    data class Completed(val download: Download) : Event
    data class Failed(val download: Download) : Event
}

/**
 * Owns the download list: the queue, priorities, retries, network rules and the Scheduler.
 * Not thread safe — the app calls every method from one thread and calls [tick] about twice a
 * second. The engine does the transferring.
 */
class Coordinator(
    private val engine: Engine,
    private val store: Store,
    private val clock: () -> Long,
    private val newId: () -> String,
    private val folder: () -> String,
    private val zone: TimeZone = TimeZone.getDefault(),
) {
    private var downloads: List<Download>
    var settings: Settings
        private set
    private var network = NetState(connected = true, metered = false)
    private val meters = HashMap<String, SpeedMeter>()
    private val running = HashSet<String>()
    private val live = HashMap<String, Live>()
    private val totalHistory = ArrayDeque<Long>()
    private val events = ArrayList<Event>()
    private var dirty = false
    private var savedAt = 0L
    private var tickedAt = 0L

    init {
        val saved = store.load()
        settings = saved.settings
        // What was running when the process ended goes back to the queue, if the user wants that.
        downloads = saved.downloads.map { d ->
            if (d.status == Status.ACTIVE || d.status == Status.WAITING_RETRY || d.status == Status.WAITING_NETWORK || d.status == Status.QUEUED) {
                d.copy(status = if (settings.autoResume) Status.QUEUED else Status.PAUSED, retryAt = null)
            } else d
        }
        engine.setGlobalLimit(settings.globalSpeedLimit)
    }

    fun state(): AppState = AppState(
        downloads = downloads,
        live = HashMap(live),
        settings = settings,
        totalSpeed = live.values.sumOf { it.speed },
        totalHistory = totalHistory.toList(),
        network = network,
    )

    fun drainEvents(): List<Event> = events.toList().also { events.clear() }

    fun find(id: String) = downloads.firstOrNull { it.id == id }

    /** Whether the process should be kept alive for these downloads. */
    fun hasWork(): Boolean = downloads.any {
        it.status == Status.ACTIVE || it.status == Status.WAITING_RETRY || it.status == Status.WAITING_NETWORK ||
            (it.status == Status.QUEUED && (!it.useScheduler || Schedule.isOpen(settings, clock(), zone)))
    }

    fun nextWake(): Long? {
        val times = downloads.mapNotNull { if (it.status == Status.SCHEDULED) it.startAt else null }.toMutableList()
        if (downloads.any { it.useScheduler && it.status == Status.QUEUED }) {
            Schedule.nextStart(settings, clock(), zone)?.let { times += it }
        }
        return times.minOrNull()
    }

    fun add(request: NewDownload): AddResult {
        val url = request.url.trim()
        val torrent = request.torrent || Links.isMagnet(url)
        if (!request.torrent && !Links.isSupported(url)) return AddResult.Invalid("unsupported")
        downloads.firstOrNull { it.url == url && it.status != Status.CANCELLED }?.let { return AddResult.Duplicate(it.id) }
        val named = request.fileName?.let(Links::clean).orEmpty()
        val scheduled = request.startAt != null && request.startAt > clock()
        val download = Download(
            id = newId(),
            kind = if (torrent) Kind.TORRENT else Kind.FILE,
            url = url,
            fileName = named.ifEmpty { Links.fileName(url) },
            userNamed = named.isNotEmpty(),
            folder = folder(),
            status = when {
                scheduled -> Status.SCHEDULED
                request.startNow -> Status.QUEUED
                else -> Status.PAUSED
            },
            priority = request.priority ?: settings.defaultPriority,
            connections = (request.connections ?: settings.connections).coerceIn(1, 32),
            headers = request.headers,
            checksum = request.checksum.trim(),
            createdAt = clock(),
            startAt = if (scheduled) request.startAt else null,
            useScheduler = request.useScheduler,
        )
        downloads = listOf(download) + downloads
        changed()
        return AddResult.Added(download.id)
    }

    fun pause(id: String) = edit(id) { d ->
        if (d.status == Status.COMPLETED || d.status == Status.CANCELLED) d
        else {
            release(id)
            d.copy(status = Status.PAUSED, retryAt = null, startAt = null)
        }
    }

    fun resume(id: String) = edit(id) { d ->
        if (d.status == Status.COMPLETED || d.status == Status.ACTIVE) d
        else d.copy(status = Status.QUEUED, error = null, attempts = 0, retryAt = null, startAt = null,
            downloadedBytes = if (d.status == Status.CANCELLED) 0 else d.downloadedBytes)
    }

    /** Stops and deletes the partial data; the entry stays so it can be started again. */
    fun cancel(id: String) = edit(id) { d ->
        if (d.status == Status.COMPLETED) d
        else {
            release(id)
            engine.remove(d, deleteFile = false)
            live.remove(id)
            meters.remove(id)
            d.copy(status = Status.CANCELLED, downloadedBytes = 0, filePath = null, error = null, retryAt = null, startAt = null)
        }
    }

    fun remove(id: String, deleteFile: Boolean) {
        val d = find(id) ?: return
        release(id)
        engine.remove(d, deleteFile)
        live.remove(id)
        meters.remove(id)
        downloads = downloads.filterNot { it.id == id }
        changed()
    }

    /** Deletes what is there and downloads from the start. */
    fun restart(id: String) {
        val d = find(id) ?: return
        release(id)
        engine.remove(d, deleteFile = true)
        live.remove(id)
        meters.remove(id)
        edit(id) {
            it.copy(status = Status.QUEUED, downloadedBytes = 0, filePath = null, contentUri = null, error = null,
                warning = null, attempts = 0, retryAt = null, completedAt = null, activeMillis = 0, totalBytes = null)
        }
    }

    fun pauseAll() = downloads.filter { it.status.isRunningOrPending }.forEach { pause(it.id) }
    fun resumeAll() = downloads.filter { it.status == Status.PAUSED || it.status == Status.FAILED }.forEach { resume(it.id) }
    fun clearCompleted() = downloads.filter { it.status == Status.COMPLETED }.forEach { remove(it.id, deleteFile = false) }

    fun setPriority(id: String, priority: Priority) = edit(id) { it.copy(priority = priority) }

    fun setSpeedLimit(id: String, bytesPerSecond: Long) {
        edit(id) { it.copy(speedLimit = bytesPerSecond.coerceAtLeast(0)) }
        if (id in running) engine.setSpeedLimit(id, bytesPerSecond.coerceAtLeast(0))
    }

    /** A running download is stopped and started again to use the new number. */
    fun setConnections(id: String, connections: Int) {
        val d = find(id) ?: return
        val value = connections.coerceIn(1, 32)
        if (d.connections == value) return
        val wasRunning = id in running
        if (wasRunning) release(id)
        edit(id) { it.copy(connections = value, status = if (wasRunning) Status.QUEUED else it.status) }
    }

    /** Replaces an expired address; the partial data is kept and checked by the engine. */
    fun setAddress(id: String, url: String): Boolean {
        val d = find(id) ?: return false
        if (d.kind != Kind.FILE || d.status == Status.COMPLETED || !Links.isSupported(url.trim())) return false
        release(id)
        edit(id) { it.copy(url = url.trim(), status = Status.PAUSED, error = null) }
        return true
    }

    fun schedule(id: String, startAt: Long) = edit(id) { d ->
        if (d.status == Status.COMPLETED) d
        else {
            release(id)
            d.copy(status = Status.SCHEDULED, startAt = startAt, retryAt = null)
        }
    }

    fun setUseScheduler(id: String, use: Boolean) {
        edit(id) { it.copy(useScheduler = use) }
    }

    /** Moves a download one place up or down among those of the same priority. */
    fun move(id: String, up: Boolean) {
        val from = downloads.indexOfFirst { it.id == id }
        if (from < 0) return
        val priority = downloads[from].priority
        val to = if (up) (from - 1 downTo 0).firstOrNull { downloads[it].priority == priority }
        else (from + 1..downloads.lastIndex).firstOrNull { downloads[it].priority == priority }
        if (to == null) return
        downloads = downloads.toMutableList().also { java.util.Collections.swap(it, from, to) }
        changed()
    }

    /** Called after the app has moved a finished file into the chosen folder. */
    fun setMoved(id: String, contentUri: String?, fileName: String) =
        edit(id) { it.copy(contentUri = contentUri, fileName = fileName) }

    fun setFile(id: String, path: String, fileName: String) =
        edit(id) { it.copy(filePath = path, fileName = fileName, userNamed = true) }

    fun updateSettings(next: Settings) {
        settings = next
        engine.setGlobalLimit(next.globalSpeedLimit)
        changed()
    }

    fun setNetwork(state: NetState) {
        network = state
    }

    fun tick() {
        val now = clock()
        val elapsed = if (tickedAt == 0L) 0 else (now - tickedAt).coerceIn(0, 5_000)
        tickedAt = now

        for (id in running.toList()) poll(id, now, elapsed)

        val online = network.allows(settings)
        downloads = downloads.map { d ->
            when {
                !online && (d.status == Status.ACTIVE || d.status == Status.QUEUED || d.status == Status.WAITING_RETRY) -> {
                    release(d.id)
                    dirty = true
                    d.copy(status = Status.WAITING_NETWORK, retryAt = null)
                }
                online && d.status == Status.WAITING_NETWORK -> queued(d)
                d.status == Status.WAITING_RETRY && (d.retryAt ?: 0) <= now -> queued(d)
                d.status == Status.SCHEDULED && (d.startAt ?: 0) <= now -> queued(d)
                d.status == Status.ACTIVE && d.useScheduler && !Schedule.isOpen(settings, now, zone) -> {
                    release(d.id)
                    queued(d)
                }
                else -> d
            }
        }

        if (online) startQueued(now)

        totalHistory.addLast(live.values.sumOf { it.speed })
        while (totalHistory.size > 60) totalHistory.removeFirst()

        if (dirty || (running.isNotEmpty() && now - savedAt >= 3_000)) flush()
    }

    private fun queued(d: Download): Download {
        dirty = true
        return d.copy(status = Status.QUEUED, retryAt = null, startAt = null)
    }

    private fun startQueued(now: Long) {
        var free = settings.maxConcurrent - running.size
        // A lowered limit stops the least important ones.
        if (free < 0) {
            downloads.filter { it.id in running }.sortedBy { it.priority.ordinal }.take(-free).forEach { d ->
                release(d.id)
                replace(queued(d))
            }
            return
        }
        // `sortedByDescending` is stable: equal priorities keep the list's order, oldest last added first.
        val waiting = downloads.asReversed()
            .filter { it.status == Status.QUEUED && (!it.useScheduler || Schedule.isOpen(settings, now, zone)) }
            .sortedByDescending { it.priority.ordinal }
        for (d in waiting) {
            if (free <= 0) break
            val error = engine.start(d, settings)
            dirty = true
            if (error != null) {
                val failed = d.copy(status = Status.FAILED, error = error)
                replace(failed)
                events += Event.Failed(failed)
            } else {
                running += d.id
                meters.getOrPut(d.id) { SpeedMeter() }.idle()
                replace(d.copy(status = Status.ACTIVE, error = null))
                free--
            }
        }
    }

    private fun poll(id: String, now: Long, elapsed: Long) {
        val d = find(id) ?: run { running -= id; return }
        val snapshot = engine.snapshot(id) ?: return
        val meter = meters.getOrPut(id) { SpeedMeter() }
        // While the file is being checked the engine's bytes stop moving.
        meter.sample(snapshot.downloaded, now)
        var next = d.copy(
            totalBytes = snapshot.size ?: d.totalBytes,
            downloadedBytes = if (snapshot.state == EngineState.STARTING && snapshot.downloaded == 0L) d.downloadedBytes else snapshot.downloaded,
            resumable = snapshot.resumable ?: d.resumable,
            activeMillis = d.activeMillis + elapsed,
            warning = snapshot.warning ?: d.warning,
        )
        val path = snapshot.filePath
        if (path != null && path != d.filePath) {
            next = next.copy(filePath = path, fileName = path.substringAfterLast('/'))
            dirty = true
        }
        live[id] = Live(meter.current, meter.average, meter.samples, snapshot)
        when (snapshot.state) {
            EngineState.DONE -> {
                running -= id
                val size = snapshot.size ?: snapshot.downloaded
                next = next.copy(status = Status.COMPLETED, completedAt = now, totalBytes = size,
                    downloadedBytes = size, error = null, attempts = 0)
                live[id] = Live(0, meter.average, meter.samples, snapshot)
                events += Event.Completed(next)
                dirty = true
            }
            EngineState.FAILED -> {
                running -= id
                live[id] = Live(0, meter.average, meter.samples, snapshot)
                dirty = true
                next = when {
                    !network.allows(settings) -> next.copy(status = Status.WAITING_NETWORK, error = snapshot.error)
                    snapshot.retryable && settings.autoRetry && next.attempts < settings.maxRetries -> {
                        val attempt = next.attempts + 1
                        next.copy(status = Status.WAITING_RETRY, attempts = attempt, error = snapshot.error,
                            retryAt = now + Retry.delayMillis(attempt))
                    }
                    else -> next.copy(status = Status.FAILED, error = snapshot.error).also { events += Event.Failed(it) }
                }
            }
            else -> Unit
        }
        replace(next)
    }

    private fun release(id: String) {
        if (running.remove(id)) engine.stop(id)
        meters[id]?.idle()
        live[id]?.let { live[id] = it.copy(speed = 0) }
    }

    private fun replace(next: Download) {
        downloads = downloads.map { if (it.id == next.id) next else it }
    }

    private fun edit(id: String, change: (Download) -> Download) {
        val d = find(id) ?: return
        val next = change(d)
        if (next != d) {
            replace(next)
            changed()
        }
    }

    private fun changed() {
        dirty = true
        flush()
    }

    fun flush() {
        // A full disk must not take the app down; the next tick tries again.
        dirty = runCatching { store.save(Saved(downloads, settings)) }.isFailure
        savedAt = clock()
    }
}
