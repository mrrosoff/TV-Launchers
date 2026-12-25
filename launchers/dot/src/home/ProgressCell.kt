package dev.mrrosoff.tv.dot.home

import android.content.Context
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.dots.DotRingView
import dev.mrrosoff.tv.dot.dots.DotTextView
import dev.mrrosoff.tv.dot.homeassistant.Progress
import kotlin.math.roundToInt

/**
 * A ring of dots for one machine, filling as it goes: the time left inside and its name below. Laundry past its
 * expected time counts minutes over, red from 10 over, and says "Done" until it's emptied; a print that stopped for
 * help is red too.
 */
class ProgressCell(private val context: Context) {

    private val ring = DotRingView(context)
    private val number = DotTextView(context)
    private val unit = DotTextView(context).apply {
        pitch = context.dp(1.3f)
        color = context.getColor(R.color.text_faint)
        setPadding(0, context.dp(5f).toInt(), 0, 0)
    }
    private val label = DotTextView(context).apply {
        pitch = context.dp(1.8f)
        color = context.getColor(R.color.text_faint)
        setPadding(0, context.dp(12f).toInt(), 0, 0)
    }

    val view: View = column().apply {
        addView(FrameLayout(context).apply {
            val size = context.dp(RING_DP).toInt()
            addView(ring, FrameLayout.LayoutParams(size, size))
            addView(column().apply {
                addView(number, wrap())
                addView(unit, wrap())
            }, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        }, wrap())
        addView(label, wrap())
    }

    /** Only what changed is laid out or drawn again. */
    fun show(run: Progress.Run, now: Long) {
        val left = run.minutesLeft(now)
        val alarm = run.needsAttention || (left != null && left <= -OVERDUE_MIN)
        val (value, units) = when {
            run.done -> context.getString(R.string.done) to ""
            left == null -> "--" to ""
            left >= 0 -> timeLeft(left)
            else -> timeLeft(-left).let { (n, u) -> "+$n" to context.getString(R.string.over, u) }
        }
        ring.fraction = if (alarm) 1f else run.fraction(now)
        ring.color = context.getColor(
            when {
                alarm -> R.color.overdue
                run.paused -> R.color.text_faint
                else -> R.color.accent
            },
        )
        number.text = value
        number.pitch = context.dp(if (run.done) 2.4f else 3f)
        number.color = context.getColor(if (alarm) R.color.overdue else R.color.text)
        unit.text = units
        unit.visibility = if (units.isEmpty()) View.GONE else View.VISIBLE
        label.text = if (run.paused) context.getString(R.string.paused, run.name) else run.name
    }

    /** Minutes up to 99, then whole hours, as Muni-Display shows them. */
    private fun timeLeft(minutes: Int): Pair<String, String> =
        if (minutes < 100) minutes.toString() to context.getString(R.string.minutes_short)
        else (minutes / 60.0).roundToInt().toString() to context.getString(R.string.hours_short)

    private fun column() = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
    }

    /** A vertical LinearLayout's children fill its width by default, which would draw them from its left edge. */
    private fun wrap() = LinearLayout.LayoutParams(WRAP, WRAP)

    private companion object {
        const val WRAP = LinearLayout.LayoutParams.WRAP_CONTENT
        const val OVERDUE_MIN = 10
        const val RING_DP = 88f
    }
}
