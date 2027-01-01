package dev.mrrosoff.tv.dot.homeassistant

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import dev.mrrosoff.tv.dot.dots.DotTextView
import dev.mrrosoff.tv.dot.home.dp

/** The soundbar's volume in dots: a number and a row that fills, on smoky glass in the bottom left corner. */
class VolumeDisplay(private val service: AccessibilityService) {

    private val windows = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private val number = DotTextView(service).apply { pitch = service.dp(3f) }
    private val row = Row(service)
    private val card = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = service.dp(16f)
            setColor(0xB30B0B0D.toInt())
            setStroke(service.dp(0.75f).toInt().coerceAtLeast(1), 0x1AFFFFFF)
        }
        val pad = service.dp(16f).toInt()
        setPadding(pad, pad, pad, pad)
        addView(number)
        addView(row, LinearLayout.LayoutParams(-2, -2).apply { marginStart = service.dp(16f).toInt() })
        alpha = 0f
    }
    private var attached = false

    /** Over the photos it goes to the top left: their captions and the song take up the bottom. */
    var overPhotos = false
        set(value) {
            if (value == field) return
            field = value
            hide()
        }

    private val leave = Runnable { card.animate().alpha(0f).setDuration(FADE_MS).withEndAction { hide() }.start() }

    fun show(level: Int, muted: Boolean) {
        number.text = if (muted) "MUTE" else level.toString()
        number.color = if (muted) DIM else LIT
        row.set(level, muted)
        if (!attached) {
            windows.addView(card, params())
            attached = true
        }
        handler.removeCallbacks(leave)
        card.animate().cancel()
        card.animate().alpha(1f).setDuration(FADE_MS / 2).withEndAction(null).start()
        handler.postDelayed(leave, SHOWN_MS)
    }

    fun hide() {
        handler.removeCallbacks(leave)
        if (!attached) return
        attached = false
        card.animate().cancel()
        card.alpha = 0f
        runCatching { windows.removeView(card) }
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
        PixelFormat.TRANSLUCENT,
    ).apply {
        gravity = (if (overPhotos) Gravity.TOP else Gravity.BOTTOM) or Gravity.START
        x = service.dp(MARGIN_DP).toInt()
        y = x
    }

    /** [DOTS] dots for 0 to 100; the last one lit is as bright as its share. */
    private class Row(context: Context) : View(context) {
        private val pitch = context.dp(7f)
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private var level = 0
        private var muted = false

        fun set(level: Int, muted: Boolean) {
            this.level = level
            this.muted = muted
            invalidate()
        }

        override fun onMeasure(w: Int, h: Int) = setMeasuredDimension((DOTS * pitch).toInt(), pitch.toInt())

        override fun onDraw(canvas: Canvas) {
            val full = level * DOTS / 100f
            for (i in 0 until DOTS) {
                val lit = if (muted) 0f else (full - i).coerceIn(0f, 1f)
                paint.color = LIT
                paint.alpha = (OFF + (255 - OFF) * lit).toInt()
                canvas.drawCircle((i + 0.5f) * pitch, height / 2f, pitch * 0.34f, paint)
            }
        }
    }

    private companion object {
        /** The same from both edges of the corner. */
        const val MARGIN_DP = 18f
        const val DOTS = 25
        const val OFF = 40
        const val SHOWN_MS = 1800L
        const val FADE_MS = 300L
        const val LIT = 0xE6FFFFFF.toInt()
        const val DIM = 0x8CFFFFFF.toInt()
    }
}
