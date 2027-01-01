package dev.mrrosoff.tv.dot.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VolumeStepsTest {

    @Test fun aPressIsTwo() {
        val steps = VolumeSteps()
        assertEquals(2, steps.changed(14, 15, 1000))
        assertEquals(-2, steps.changed(15, 14, 1500))
    }

    @Test fun quickPressesAllCount() {
        val steps = VolumeSteps()
        assertEquals(10, (0 until 5).sumOf { steps.changed(10 + it, 11 + it, 1000L + it * 110) })
    }

    @Test fun aHeldButtonIsSlowedDown() {
        val steps = VolumeSteps()
        val inOneSecond = (0 until 20).sumOf { steps.changed(10 + it, 11 + it, 1000L + it * 50) }
        assertTrue("$inOneSecond", inOneSecond in 10..14)
    }

    @Test fun jumpsAreNotPresses() {
        val steps = VolumeSteps()
        assertEquals(0, steps.changed(12, 81, 1000))
        assertEquals(0, steps.changed(12, 12, 2000))
    }
}
