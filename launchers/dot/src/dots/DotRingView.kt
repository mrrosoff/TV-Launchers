package dev.mrrosoff.tv.dot.dots

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin

/** A ring of [DOTS] LED dots filling clockwise from the top: [fraction] of them lit in [color], the rest [dim]. */
class DotRingView(context: Context) : View(context) {

    /** 0-1; null lights none. */
    var fraction: Float? = 0f
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    var color: Int = Color.WHITE
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    var dim: Int = 0x26FFFFFF
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(canvas: Canvas) {
        val dotRadius = resources.displayMetrics.density * DOT_DP
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(cx, cy) - dotRadius
        val lit = ((fraction ?: 0f) * DOTS).roundToInt()
        for (i in 0 until DOTS) {
            val angle = 2 * PI * i / DOTS - PI / 2
            paint.color = if (i < lit) color else dim
            canvas.drawCircle(cx + radius * cos(angle).toFloat(), cy + radius * sin(angle).toFloat(), dotRadius, paint)
        }
    }

    private companion object {
        const val DOTS = 36
        const val DOT_DP = 2.2f
    }
}
