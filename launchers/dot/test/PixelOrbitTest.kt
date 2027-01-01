package dev.mrrosoff.tv.dot.homeassistant

import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.math.abs

class PixelOrbitTest {

    @Test fun startsInPlace() = assertEquals(0 to 0, PixelOrbit.at(0))

    @Test fun movesOnePixelAtATimeOverTheWholeSquare() {
        val spots = (0..200).map(PixelOrbit::at)
        spots.zipWithNext { (ax, ay), (bx, by) -> assertEquals(1, abs(ax - bx) + abs(ay - by)) }
        assertEquals(25, spots.toSet().size)
        assertEquals(2, spots.maxOf { maxOf(abs(it.first), abs(it.second)) })
    }
}
