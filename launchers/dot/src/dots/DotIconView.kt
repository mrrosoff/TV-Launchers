package dev.mrrosoff.tv.dot.dots

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View

/** A [DotIcon] drawn dot by dot, the same dots as [DotTextView]'s text at the same [pitch]. */
class DotIconView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var icon: DotIcon? = null
        set(value) {
            if (value == field) return
            field = value
            requestLayout()
            invalidate()
        }

    /** Centre-to-centre distance between dots, in pixels. */
    var pitch: Float = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, 2.4f, resources.displayMetrics)
        set(value) {
            if (value == field) return
            field = value
            requestLayout()
            invalidate()
        }

    var color: Int = Color.WHITE
        set(value) {
            if (value == field) return
            field = value
            invalidate()
        }

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val i = icon
        val w = (if (i == null) 0f else i.cols * pitch) + paddingLeft + paddingRight
        val h = (if (i == null) 0f else i.rows.size * pitch) + paddingTop + paddingBottom
        setMeasuredDimension(resolveSize(w.toInt(), widthMeasureSpec), resolveSize(h.toInt(), heightMeasureSpec))
    }

    override fun onDraw(canvas: Canvas) {
        val i = icon ?: return
        paint.color = color
        val radius = pitch * 0.36f
        for ((y, row) in i.rows.withIndex()) {
            for ((x, c) in row.withIndex()) {
                if (c != '#') continue
                canvas.drawCircle(paddingLeft + (x + 0.5f) * pitch, paddingTop + (y + 0.5f) * pitch, radius, paint)
            }
        }
    }
}
