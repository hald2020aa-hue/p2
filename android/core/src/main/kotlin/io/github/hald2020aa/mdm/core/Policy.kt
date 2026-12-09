package io.github.hald2020aa.mdm.core

import java.util.Calendar
import java.util.TimeZone

data class NetState(val connected: Boolean, val metered: Boolean) {
    fun allows(settings: Settings): Boolean =
        connected && if (metered) settings.allowMobile else settings.allowWifi
}

object Retry {
    /** 5 s, 10 s, 20 s … capped at five minutes. */
    fun delayMillis(attempt: Int): Long = (5_000L shl (attempt - 1).coerceIn(0, 10)).coerceAtMost(300_000L)
}

object Schedule {
    /** Whether `now` is inside the daily window; a window may cross midnight. */
    fun isOpen(settings: Settings, now: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        if (!settings.scheduleEnabled) return true
        val c = Calendar.getInstance(zone).apply { timeInMillis = now }
        val minute = c.get(Calendar.HOUR_OF_DAY) * 60 + c.get(Calendar.MINUTE)
        val day = c.get(Calendar.DAY_OF_WEEK)
        val yesterday = if (day == 1) 7 else day - 1
        val start = settings.scheduleStart
        val stop = settings.scheduleStop
        return when {
            start == stop -> day in settings.scheduleDays
            start < stop -> day in settings.scheduleDays && minute in start until stop
            else -> (day in settings.scheduleDays && minute >= start) || (yesterday in settings.scheduleDays && minute < stop)
        }
    }

    /** The next moment the window opens, or null when it never does. */
    fun nextStart(settings: Settings, now: Long, zone: TimeZone = TimeZone.getDefault()): Long? {
        if (!settings.scheduleEnabled || settings.scheduleDays.isEmpty()) return null
        for (offset in 0..7) {
            val c = Calendar.getInstance(zone).apply {
                timeInMillis = now
                add(Calendar.DAY_OF_YEAR, offset)
                set(Calendar.HOUR_OF_DAY, settings.scheduleStart / 60)
                set(Calendar.MINUTE, settings.scheduleStart % 60)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            if (c.get(Calendar.DAY_OF_WEEK) in settings.scheduleDays && c.timeInMillis > now) return c.timeInMillis
        }
        return null
    }
}

/** Which of the two designs to draw, from the window the app has now (not from the device model). */
data class PaneLayout(val twoPane: Boolean, val listWidthDp: Float) {
    companion object {
        /**
         * @param separatingHingeDp the x position of a vertical fold that separates the window
         * (half-opened book posture); a flat unfolded screen passes null and keeps the design's ratio.
         */
        fun of(widthDp: Float, heightDp: Float, separatingHingeDp: Float? = null): PaneLayout {
            val hinge = separatingHingeDp?.takeIf { it > 200f && widthDp - it > 300f }
            val two = widthDp >= 600f && (heightDp >= 480f || hinge != null)
            if (!two) return PaneLayout(false, widthDp)
            return PaneLayout(true, hinge ?: (widthDp * 0.30f).coerceIn(210f, 380f))
        }
    }
}

data class Segment(val start: Long, val cursor: Long, val end: Long)

enum class Cell { EMPTY, ACTIVE, DONE }

object SegmentMap {
    /** The file as `count` blocks: wholly written, being written, or not there yet. */
    fun cells(count: Int, size: Long?, segments: List<Segment>, completed: Boolean): List<Cell> {
        if (completed) return List(count) { Cell.DONE }
        if (size == null || size <= 0 || segments.isEmpty()) return List(count) { Cell.EMPTY }
        val sorted = segments.sortedBy { it.start }
        return List(count) { i ->
            val from = size * i / count
            val to = (size * (i + 1) / count).coerceAtLeast(from + 1)
            // Bytes of this block not yet written, over all segments that have work left.
            var missing = 0L
            var touched = false
            for (s in sorted) {
                val lo = maxOf(from, s.cursor)
                val hi = minOf(to, s.end)
                if (hi > lo) missing += hi - lo
                if (s.cursor < s.end && s.cursor > s.start && s.cursor in from until to) touched = true
            }
            when {
                missing == 0L -> Cell.DONE
                touched || missing < to - from -> Cell.ACTIVE
                else -> Cell.EMPTY
            }
        }
    }
}
