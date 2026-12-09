package io.github.hald2020aa.mdm.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.TimeZone

class CoreTest {
    @get:Rule val temp = TemporaryFolder()

    @Test fun formatsSizesAndTimes() {
        assertEquals("512 B", Format.bytes(512))
        assertEquals("1.5 KB", Format.bytes(1536))
        assertEquals("14.62 GB", Format.bytes((14.62 * 1024 * 1024 * 1024).toLong()))
        assertEquals("00:01:08", Format.duration(68))
        assertEquals("64.1%", Format.percent(0.641f))
        assertEquals(10L, Format.etaSeconds(1000, 0, 100))
        assertNull(Format.etaSeconds(null, 0, 100))
        assertNull(Format.etaSeconds(1000, 0, 0))
    }

    @Test fun measuresSpeed() {
        val meter = SpeedMeter()
        meter.sample(0, 0)
        meter.sample(1_000_000, 1000)
        assertEquals(1_000_000, meter.current)
        meter.sample(2_000_000, 2000)
        assertEquals(1_000_000, meter.average)
        meter.idle()
        assertEquals(0, meter.current)
    }

    @Test fun expandsBatchPatterns() {
        assertEquals(listOf("a08", "a09", "a10"), Links.expandBatch("a[08-10]"))
        assertEquals(listOf("1x", "1y", "2x", "2y"), Links.expandBatch("[1-2][x-y]"))
        assertEquals(listOf("http://[::1]/f"), Links.expandBatch("http://[::1]/f"))
        assertTrue(runCatching { Links.expandBatch("[1-5000]") }.isFailure)
        assertTrue(runCatching { Links.expandBatch("[1-100][1-100]") }.isFailure)
    }

    @Test fun findsLinksAndNames() {
        val text = "see https://a.test/x.zip, and magnet:?xt=urn:btih:abc&dn=My+Film. ftp://h/f"
        assertEquals(3, Links.extract(text).size)
        assertEquals("x y.zip", Links.fileName("https://a.test/dir/x%20y.zip?token=1"))
        assertEquals("download", Links.fileName("https://a.test/"))
        assertFalse(Links.fileName("https://a.test/..%2F..%2Fetc").contains('/'))
        assertFalse(Links.isSupported("javascript:alert(1)"))
        assertFalse(Links.isSupported("https://"))
    }

    @Test fun addressBarSearchesOrOpens() {
        assertEquals("https://example.com/a", Links.address("example.com/a", SearchEngine.GOOGLE))
        assertEquals("https://duckduckgo.com/?q=two+words", Links.address("two words", SearchEngine.DUCKDUCKGO))
        assertTrue(Links.isDirectMedia("https://a.test/v.mp4?x=1"))
        assertFalse(Links.isDirectMedia("https://a.test/v.m3u8"))
    }

    @Test fun categorises() {
        assertEquals(Category.VIDEO, Category.of("a.MKV"))
        assertEquals(Category.APP, Category.of("a.apk"))
        assertEquals(Category.OTHER, Category.of("noextension"))
    }

    @Test fun picksTheLayoutFromTheWindow() {
        assertFalse(PaneLayout.of(360f, 780f).twoPane)          // phone / Fold cover screen
        assertFalse(PaneLayout.of(800f, 360f).twoPane)          // phone on its side
        assertTrue(PaneLayout.of(690f, 830f).twoPane)           // Fold opened
        assertTrue(PaneLayout.of(1280f, 800f).twoPane)          // tablet
        assertEquals(345f, PaneLayout.of(690f, 830f, 345f).listWidthDp)
        assertEquals(210f, PaneLayout.of(690f, 830f).listWidthDp)
    }

    @Test fun mapsSegmentsToBlocks() {
        val cells = SegmentMap.cells(4, 400, listOf(Segment(0, 100, 100), Segment(100, 150, 300), Segment(300, 300, 400)), false)
        assertEquals(listOf(Cell.DONE, Cell.ACTIVE, Cell.EMPTY, Cell.EMPTY), cells)
        assertTrue(SegmentMap.cells(3, 10, emptyList(), true).all { it == Cell.DONE })
    }

    @Test fun scheduleWindowMayCrossMidnight() {
        val utc = TimeZone.getTimeZone("UTC")
        val s = Settings(scheduleEnabled = true, scheduleStart = 23 * 60, scheduleStop = 60)
        assertTrue(Schedule.isOpen(s, 23 * 3_600_000L + 60_000, utc))
        assertTrue(Schedule.isOpen(s, 30 * 60_000L, utc))
        assertFalse(Schedule.isOpen(s, 12 * 3_600_000L, utc))
        assertEquals(23 * 3_600_000L, Schedule.nextStart(s, 12 * 3_600_000L, utc))
    }

    private val box = object : SecretBox {
        override fun seal(plain: String) = plain.reversed()
        override fun open(sealed: String) = sealed.reversed()
    }

    private val sample = Download("1", url = "https://a.test/f", fileName = "f", folder = "/d",
        headers = mapOf("Cookie" to "session=SECRET", "Referer" to "https://a.test/"), speedLimit = 5)

    @Test fun storesAndRestoresEverythingWithSealedSecrets() {
        val file = File(temp.root, "s.json")
        val saved = Saved(listOf(sample), Settings(maxConcurrent = 7, scheduleDays = setOf(2, 3), language = Language.ARABIC))
        Store(file, box).save(saved)
        assertFalse(file.readText().contains("SECRET"))
        assertEquals(saved, Store(file, box).load())
    }

    @Test fun secretsAreDroppedWithoutASecretBox() {
        val file = File(temp.root, "s.json")
        Store(file).save(Saved(listOf(sample), Settings()))
        assertFalse(file.readText().contains("SECRET"))
        assertEquals(mapOf("Referer" to "https://a.test/"), Store(file).load().downloads.single().headers)
    }

    @Test fun aDamagedFileFallsBackToTheBackup() {
        val file = File(temp.root, "s.json")
        val store = Store(file)
        store.save(Saved(listOf(sample), Settings()))
        store.save(Saved(listOf(sample), Settings(maxConcurrent = 5)))
        file.writeText("{ cut off")
        assertEquals(1, store.load().downloads.size)
    }
}
