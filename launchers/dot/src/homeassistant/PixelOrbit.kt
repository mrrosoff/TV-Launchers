package dev.mrrosoff.tv.dot.homeassistant

/**
 * Burn-in care for something that should look still: one pixel at a time through a [SIDE] by [SIDE] square around
 * its place, row by row like a snake, and back the same way.
 */
internal object PixelOrbit {
    const val SIDE = 5

    /** Pixels right and down of its place at [step]; one step moves one pixel. */
    fun at(step: Int): Pair<Int, Int> {
        val last = SIDE * SIDE - 1
        // From the middle of the square, so it starts in its place.
        val along = (step + last / 2).mod(last * 2).let { if (it > last) last * 2 - it else it }
        val row = along / SIDE
        val column = (along % SIDE).let { if (row % 2 == 0) it else SIDE - 1 - it }
        return column - SIDE / 2 to row - SIDE / 2
    }
}
