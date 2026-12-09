package io.github.hald2020aa.mdm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TimeZone

/** Records the calls; the test sets what each download's snapshot says. */
private class FakeEngine : Engine {
    val started = ArrayList<String>()
    val stopped = ArrayList<String>()
    val removed = ArrayList<Pair<String, Boolean>>()
    val snapshots = HashMap<String, EngineSnapshot>()
    var refuse: String? = null
    var global = -1L
    override fun start(download: Download, settings: Settings): String? {
        refuse?.let { return it }
        started += download.id
        snapshots[download.id] = EngineSnapshot(EngineState.DOWNLOADING, size = 1000, downloaded = download.downloadedBytes)
        return null
    }
    override fun stop(id: String) { stopped += id }
    override fun remove(download: Download, deleteFile: Boolean) { removed += download.id to deleteFile }
    override fun snapshot(id: String) = snapshots[id]
    override fun setSpeedLimit(id: String, bytesPerSecond: Long) {}
    override fun setGlobalLimit(bytesPerSecond: Long) { global = bytesPerSecond }
}

class CoordinatorTest {
    @get:Rule val temp = TemporaryFolder()
    private var now = 1_000_000L
    private var ids = 0
    private val engine = FakeEngine()

    private fun coordinator(file: File = File(temp.root, "state.json")) = Coordinator(
        engine, Store(file), clock = { now }, newId = { "d${++ids}" }, folder = { "/dl" },
        zone = TimeZone.getTimeZone("UTC"),
    )

    private fun Coordinator.addLink(name: String, priority: Priority? = null) =
        (add(NewDownload("https://example.test/$name", priority = priority)) as AddResult.Added).id

    private fun Coordinator.step(millis: Long = 500) { now += millis; tick() }
    private fun Coordinator.status(id: String) = find(id)!!.status

    @Test fun startsOnlyAsManyAsAllowedInOrderAdded() {
        val c = coordinator()
        c.updateSettings(c.settings.copy(maxConcurrent = 2))
        val a = c.addLink("a"); val b = c.addLink("b"); val d = c.addLink("c")
        c.step()
        assertEquals(listOf(a, b), engine.started)
        assertEquals(Status.QUEUED, c.status(d))
        engine.snapshots[a] = EngineSnapshot(EngineState.DONE, size = 1000, downloaded = 1000, filePath = "/dl/a")
        c.step(); c.step()
        assertEquals(Status.COMPLETED, c.status(a))
        assertEquals(Status.ACTIVE, c.status(d))
        assertTrue(c.drainEvents().any { it is Event.Completed })
    }

    @Test fun highPriorityStartsFirst() {
        val c = coordinator()
        c.updateSettings(c.settings.copy(maxConcurrent = 1))
        c.addLink("a"); val urgent = c.addLink("b", Priority.HIGH)
        c.step()
        assertEquals(listOf(urgent), engine.started)
    }

    @Test fun pauseStopsEngineAndResumeStartsAgain() {
        val c = coordinator()
        val a = c.addLink("a")
        c.step()
        c.pause(a)
        assertEquals(Status.PAUSED, c.status(a))
        assertEquals(listOf(a), engine.stopped)
        c.step()
        assertEquals(1, engine.started.size)
        c.resume(a); c.step()
        assertEquals(listOf(a, a), engine.started)
    }

    @Test fun retryableFailureBacksOffThenGivesUp() {
        val c = coordinator()
        c.updateSettings(c.settings.copy(maxRetries = 2))
        val a = c.addLink("a")
        c.step()
        val failure = EngineSnapshot(EngineState.FAILED, error = "reset", retryable = true)
        engine.snapshots[a] = failure
        c.step()
        assertEquals(Status.WAITING_RETRY, c.status(a))
        c.step(4_000)
        assertEquals(Status.WAITING_RETRY, c.status(a))
        c.step(2_000)
        assertEquals(Status.ACTIVE, c.status(a))
        engine.snapshots[a] = failure; c.step()
        assertEquals(2, c.find(a)!!.attempts)
        c.step(11_000)
        engine.snapshots[a] = failure; c.step()
        assertEquals(Status.FAILED, c.status(a))
        assertEquals("reset", c.find(a)!!.error)
    }

    @Test fun permanentFailureIsNotRetried() {
        val c = coordinator()
        val a = c.addLink("a")
        c.step()
        engine.snapshots[a] = EngineSnapshot(EngineState.FAILED, error = "404", retryable = false)
        c.step()
        assertEquals(Status.FAILED, c.status(a))
    }

    @Test fun losingTheNetworkWaitsAndComingBackResumes() {
        val c = coordinator()
        val a = c.addLink("a")
        c.step()
        c.setNetwork(NetState(connected = false, metered = false))
        c.step()
        assertEquals(Status.WAITING_NETWORK, c.status(a))
        assertEquals(listOf(a), engine.stopped)
        c.setNetwork(NetState(connected = true, metered = false))
        c.step()
        assertEquals(Status.ACTIVE, c.status(a))
    }

    @Test fun wifiOnlyHoldsDownloadsOnMobileData() {
        val c = coordinator()
        c.updateSettings(c.settings.copy(allowMobile = false))
        c.setNetwork(NetState(connected = true, metered = true))
        val a = c.addLink("a")
        c.step()
        assertEquals(Status.WAITING_NETWORK, c.status(a))
        assertTrue(engine.started.isEmpty())
    }

    @Test fun duplicatesAndBadLinksAreRefused() {
        val c = coordinator()
        val a = c.addLink("a")
        assertEquals(AddResult.Duplicate(a), c.add(NewDownload("https://example.test/a")))
        assertTrue(c.add(NewDownload("not a link")) is AddResult.Invalid)
        assertTrue(c.add(NewDownload("file:///etc/passwd")) is AddResult.Invalid)
        assertEquals(1, c.state().downloads.size)
    }

    @Test fun restartingTheProcessRestoresTheList() {
        val file = File(temp.root, "s.json")
        val first = coordinator(file)
        val a = first.addLink("a")
        first.step()
        engine.snapshots[a] = EngineSnapshot(EngineState.DOWNLOADING, size = 1000, downloaded = 400, filePath = "/dl/real.bin")
        first.step(4_000)
        val second = coordinator(file)
        val restored = second.find(a)!!
        assertEquals(Status.QUEUED, restored.status)
        assertEquals(400, restored.downloadedBytes)
        assertEquals("/dl/real.bin", restored.filePath)
        assertEquals("real.bin", restored.fileName)
    }

    @Test fun withoutAutoResumeARestartLeavesThemPaused() {
        val file = File(temp.root, "s.json")
        val first = coordinator(file)
        first.updateSettings(first.settings.copy(autoResume = false))
        val a = first.addLink("a")
        first.step()
        assertEquals(Status.PAUSED, coordinator(file).status(a))
    }

    @Test fun cancelDeletesPartialDataAndRemoveCanKeepOrDelete() {
        val c = coordinator()
        val a = c.addLink("a"); val b = c.addLink("b")
        c.step()
        c.cancel(a)
        assertEquals(Status.CANCELLED, c.status(a))
        c.remove(b, deleteFile = true)
        assertNull(c.find(b))
        assertEquals(listOf(a to false, b to true), engine.removed)
    }

    @Test fun scheduledStartWaitsForItsTime() {
        val c = coordinator()
        val id = (c.add(NewDownload("https://example.test/later", startAt = now + 60_000)) as AddResult.Added).id
        c.step()
        assertEquals(Status.SCHEDULED, c.status(id))
        assertEquals(now - 500 + 60_000, c.nextWake())
        c.step(61_000)
        assertEquals(Status.ACTIVE, c.status(id))
    }

    @Test fun schedulerWindowStartsAndStopsItsDownloads() {
        now = 0 // 1970-01-01 00:00 UTC
        val c = coordinator()
        c.updateSettings(c.settings.copy(scheduleEnabled = true, scheduleStart = 60, scheduleStop = 120))
        val id = (c.add(NewDownload("https://example.test/night", useScheduler = true)) as AddResult.Added).id
        c.step()
        assertEquals(Status.QUEUED, c.status(id))
        assertFalse(c.hasWork())
        assertNotNull(c.nextWake())
        now = 61 * 60_000L; c.tick()
        assertEquals(Status.ACTIVE, c.status(id))
        now = 121 * 60_000L; c.tick()
        assertEquals(Status.QUEUED, c.status(id))
    }

    @Test fun loweringTheLimitStopsTheLeastImportant() {
        val c = coordinator()
        val high = c.addLink("a", Priority.HIGH); val low = c.addLink("b", Priority.LOW)
        c.step()
        c.updateSettings(c.settings.copy(maxConcurrent = 1))
        c.step()
        assertEquals(Status.ACTIVE, c.status(high))
        assertEquals(Status.QUEUED, c.status(low))
    }

    @Test fun engineRefusalMarksTheDownloadFailed() {
        engine.refuse = "no space"
        val c = coordinator()
        val a = c.addLink("a")
        c.step()
        assertEquals(Status.FAILED, c.status(a))
        assertEquals("no space", c.find(a)!!.error)
    }
}
