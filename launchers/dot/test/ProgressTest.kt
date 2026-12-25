package dev.mrrosoff.tv.dot

import dev.mrrosoff.tv.dot.homeassistant.Progress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProgressTest {

    private val minute = 60_000L

    @Test fun laundryCountsDownThenOver() {
        val run = Progress.Run.timed("Washer", 0, 60)
        assertEquals(0.5f, run.fraction(30 * minute)!!, 0.001f)
        assertEquals(30, run.minutesLeft(30 * minute))
        assertEquals(1f, run.fraction(75 * minute)!!, 0f)
        assertEquals(-15, run.minutesLeft(75 * minute))
    }

    @Test fun laundryWithoutAnEstimate() {
        val run = Progress.Run.timed("Dryer", 0, 0)
        assertNull(run.fraction(minute))
        assertNull(run.minutesLeft(minute))
    }

    @Test fun printsStopAtZero() {
        val run = Progress.Run.reported("Printer", 0.9f, 10 * minute, paused = false, needsAttention = false)
        assertEquals(1, run.minutesLeft(10 * minute - 1))
        assertEquals(0, run.minutesLeft(20 * minute))
        assertEquals(0.9f, run.fraction(0)!!, 0f)
    }

    @Test fun doneIsAFullRing() {
        val run = Progress.Run.done("Washer")
        assertTrue(run.done)
        assertEquals(1f, run.fraction(0)!!, 0f)
        assertNull(run.minutesLeft(0))
    }
}
