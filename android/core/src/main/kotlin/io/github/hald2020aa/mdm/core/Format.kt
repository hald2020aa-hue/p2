package io.github.hald2020aa.mdm.core

import java.util.Locale

/** Figures are always written with Latin digits, as in the design. */
object Format {
    private val units = arrayOf("B", "KB", "MB", "GB", "TB")

    fun bytes(value: Long): String {
        var v = value.coerceAtLeast(0).toDouble()
        var unit = 0
        while (v >= 1024 && unit < units.lastIndex) { v /= 1024; unit++ }
        return if (unit == 0) "${v.toLong()} B"
        else String.format(Locale.US, if (unit == 1) "%.1f %s" else "%.2f %s", v, units[unit])
    }

    fun speed(bytesPerSecond: Long): String = bytes(bytesPerSecond) + "/s"

    fun percent(progress: Float?): String =
        if (progress == null) "—" else if (progress >= 1f) "100%" else String.format(Locale.US, "%.1f%%", progress * 100)

    fun duration(seconds: Long?): String {
        if (seconds == null || seconds < 0) return "--:--:--"
        return String.format(Locale.US, "%02d:%02d:%02d", seconds / 3600, seconds % 3600 / 60, seconds % 60)
    }

    fun etaSeconds(total: Long?, done: Long, bytesPerSecond: Long): Long? {
        if (total == null || bytesPerSecond <= 0 || total < done) return null
        return (total - done + bytesPerSecond - 1) / bytesPerSecond
    }

    fun minuteOfDay(minute: Int): String = String.format(Locale.US, "%02d:%02d", minute / 60, minute % 60)
}

/** Smoothed current speed, average speed and a rolling history for the graphs. */
class SpeedMeter(private val capacity: Int = 60) {
    private val history = ArrayDeque<Long>()
    private var lastBytes = -1L
    private var lastAt = 0L
    var current = 0L
        private set
    private var movedBytes = 0L
    private var movedMillis = 0L

    val average: Long get() = if (movedMillis == 0L) 0 else movedBytes * 1000 / movedMillis
    val samples: List<Long> get() = history.toList()

    fun sample(totalDownloaded: Long, now: Long) {
        if (lastBytes < 0) { lastBytes = totalDownloaded; lastAt = now; return }
        val millis = now - lastAt
        if (millis < 400) return
        val delta = (totalDownloaded - lastBytes).coerceAtLeast(0)
        val instant = delta * 1000 / millis
        current = if (current == 0L) instant else (current * 2 + instant * 3) / 5
        if (instant == 0L && current < 1024) current = 0
        movedBytes += delta
        movedMillis += millis
        history.addLast(current)
        while (history.size > capacity) history.removeFirst()
        lastBytes = totalDownloaded
        lastAt = now
    }

    fun idle() {
        current = 0
        lastBytes = -1
    }
}
