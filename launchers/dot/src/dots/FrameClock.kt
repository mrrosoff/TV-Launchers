package dev.mrrosoff.tv.dot.dots

import android.view.Choreographer
import android.view.View

/**
 * One timer for everything on Home that keeps moving, so [DotFieldView] and [ParticleView] redraw in the same frame:
 * on timers of their own, each would make the whole screen draw again for itself. It ticks as often as the quickest
 * running view asks, and stops when none is running. Main thread only.
 */
internal object FrameClock {

    /** Half a frame at 60 Hz: asked for this much early, a tick lands on the screen refresh it is meant for. */
    private const val EARLY_MS = 8L

    private val running = LinkedHashMap<View, Long>()
    private var ticking = false

    private val tick = Choreographer.FrameCallback {
        ticking = false
        for (view in running.keys) view.invalidate()
        schedule()
    }

    /** Redraws [view] at least every [everyMs] until [stop]. */
    fun start(view: View, everyMs: Long) {
        running[view] = everyMs
        view.invalidate()
        schedule()
    }

    fun stop(view: View) {
        running.remove(view)
        if (running.isNotEmpty()) return
        Choreographer.getInstance().removeFrameCallback(tick)
        ticking = false
    }

    private fun schedule() {
        val every = running.values.minOrNull() ?: return
        if (ticking) return
        ticking = true
        Choreographer.getInstance().postFrameCallbackDelayed(tick, every - EARLY_MS)
    }
}
