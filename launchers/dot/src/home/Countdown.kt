package dev.mrrosoff.tv.dot.home

import java.util.Calendar

/** The arithmetic of New Year's Eve's countdown; [InfoPanel] shows it. Times are epoch milliseconds. */
object Countdown {

    /** How long before and after midnight Home stays put rather than going idle, so the countdown is seen. */
    private const val AWAKE_MS = 10 * 60_000L

    /** The start of the year after [now]'s. */
    fun nextYear(now: Calendar): Calendar = (now.clone() as Calendar).apply {
        val next = get(Calendar.YEAR) + 1
        clear()
        set(next, Calendar.JANUARY, 1)
    }

    /** Whole seconds left, rounded up, so it reads 1 until the moment itself. */
    fun secondsLeft(now: Long, midnight: Long): Long = Math.floorDiv(midnight - now + 999, 1000L)

    /** Until the text next changes: each minute, then each second of the last one. */
    fun untilNextChange(now: Long, midnight: Long): Long {
        val left = midnight - now
        val step = if (left > 60_000) 60_000L else 1000L
        return (left - 1).mod(step) + 1
    }

    /** Whether [now] is close enough to a new year, either side, for Home to stay awake. */
    fun isNear(now: Calendar): Boolean {
        val sinceMidnight = (now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)) * 60_000L
        return when (now.get(Calendar.DAY_OF_YEAR)) {
            1 -> sinceMidnight < AWAKE_MS
            now.getActualMaximum(Calendar.DAY_OF_YEAR) -> sinceMidnight >= 24 * 60 * 60_000L - AWAKE_MS
            else -> false
        }
    }
}
