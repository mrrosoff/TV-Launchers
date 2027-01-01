package dev.mrrosoff.tv.dot.homeassistant

/**
 * Turns the TV's own volume going up or down by one, which is what a press of the remote does, into steps for the
 * soundbar. A held button repeats about 20 times a second, so repeats count only every [HELD_MS].
 */
internal class VolumeSteps {

    private var lastSeen = Long.MIN_VALUE / 2
    private var lastCounted = Long.MIN_VALUE / 2

    /** The change for the soundbar, or 0: a held button's extra repeats, or a jump that no press makes. */
    fun changed(from: Int, to: Int, atMs: Long): Int {
        val by = to - from
        if (by != 1 && by != -1) return 0
        val held = atMs - lastSeen < REPEAT_MS
        lastSeen = atMs
        if (held && atMs - lastCounted < HELD_MS) return 0
        lastCounted = atMs
        return by * STEP
    }

    companion object {
        const val STEP = 2
        /** Closer together than presses by hand. */
        const val REPEAT_MS = 90L
        const val HELD_MS = 150L
    }
}
