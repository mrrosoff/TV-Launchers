package dev.mrrosoff.tv.dot.home

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import dev.mrrosoff.tv.dot.R

/** An on/off switch for a menu row: a filled pill with its knob at the right, or an outline with it at the left. */
class SwitchView(context: Context) : View(context) {

    var on = false
        set(value) {
            field = value
            contentDescription = context.getString(if (value) R.string.on else R.string.off)
            invalidate()
        }

    private val line = context.dp(1.5f)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = line }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        invalidate()
    }

    override fun onMeasure(w: Int, h: Int) = setMeasuredDimension(context.dp(34f).toInt(), context.dp(18f).toInt())

    override fun onDraw(canvas: Canvas) {
        // Dark on the focused row's white.
        val focused = android.R.attr.state_focused in drawableState
        val ink = if (focused) 0xFF000000.toInt() else 0xFFFFFFFF.toInt()
        val paper = if (focused) 0xFFFFFFFF.toInt() else context.getColor(R.color.panel)
        val w = width.toFloat()
        val h = height.toFloat()
        val inset = line / 2
        paint.color = ink
        paint.alpha = if (on) 255 else OFF_ALPHA
        paint.style = if (on) Paint.Style.FILL_AND_STROKE else Paint.Style.STROKE
        canvas.drawRoundRect(inset, inset, w - inset, h - inset, h / 2, h / 2, paint)
        paint.style = Paint.Style.FILL
        if (on) paint.color = paper
        canvas.drawCircle(if (on) w - h / 2 else h / 2, h / 2, h * 0.28f, paint)
    }

    private companion object {
        const val OFF_ALPHA = 110
    }
}
