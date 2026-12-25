package dev.mrrosoff.tv.dot.homeassistant

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The machines at work, and finished laundry waiting to be emptied, kept current by [Laundry] and [Printer] for Home's progress rings. */
object Progress {

    /** Who published a run; Home shows them in this order. */
    enum class Source { LAUNDRY, PRINTER }

    /** One machine at work, or [done]. Times are epoch milliseconds. */
    class Run private constructor(
        val name: String,
        private val startedAt: Long,
        private val endsAt: Long?,
        private val reported: Float?,
        /** Stopped part way: by hand, or because it needs someone. */
        val paused: Boolean,
        /** Stopped and wants a human (out of filament, a clog...). */
        val needsAttention: Boolean,
        /** Finished, and not emptied yet. */
        val done: Boolean = false,
    ) {
        /** How far along, 0-1; null when there is no estimate. */
        fun fraction(now: Long): Float? = reported ?: endsAt?.let { end ->
            if (end <= startedAt) 1f else ((now - startedAt).toFloat() / (end - startedAt)).coerceIn(0f, 1f)
        }

        /** Minutes left; laundry goes negative past its expected time, a print stops at 0. Null without an estimate. */
        fun minutesLeft(now: Long): Int? {
            val end = endsAt ?: return null
            return if (reported == null) ((end - now) / 60_000.0).roundToInt()
            else ceil((end - now).coerceAtLeast(0) / 60_000.0).toInt()
        }

        companion object {
            /** A washer or dryer: progress is time since it started over the time it is expected to take. */
            fun timed(name: String, startedAt: Long, expectedMinutes: Int) = Run(
                name, startedAt, if (expectedMinutes > 0) startedAt + expectedMinutes * 60_000L else null,
                reported = null, paused = false, needsAttention = false,
            )

            /** A washer or dryer that has finished, until it is emptied. */
            fun done(name: String) =
                Run(name, 0, null, reported = 1f, paused = false, needsAttention = false, done = true)

            /** A print: progress as the printer reports it, finishing at [endsAt]. */
            fun reported(name: String, fraction: Float, endsAt: Long?, paused: Boolean, needsAttention: Boolean) =
                Run(name, 0, endsAt, fraction.coerceIn(0f, 1f), paused, needsAttention)
        }
    }

    private val state = MutableStateFlow<Map<Source, List<Run>>>(emptyMap())
    val changes: StateFlow<Map<Source, List<Run>>> = state.asStateFlow()

    /** Everything running, laundry first. */
    val runs: List<Run> get() = state.value.toSortedMap().values.flatten()

    internal fun publish(source: Source, runs: List<Run>) = state.update { it + (source to runs) }
}
