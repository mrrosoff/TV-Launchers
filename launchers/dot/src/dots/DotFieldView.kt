package dev.mrrosoff.tv.dot.dots

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Shader
import android.util.AttributeSet
import android.util.TypedValue
import android.view.View
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * The LED panel behind Home: a grid of faint dots with slow waves of light flowing across it. Two wave
 * fronts travel the screen at different angles and speeds, so where they meet a soft lattice of brighter
 * dots drifts by, and the whole field breathes on a [BREATH_S]-second rhythm. [energy] (0 to 1) speeds the
 * waves and brightens them, for idle mode. The dots dim toward the left edge, where the wheel's glow is.
 *
 * Drawn as round points, every dot would be a shape of its own for the GPU to be handed, thousands a frame. Instead a
 * small bitmap holds each dot's brightness as one pixel, and is stretched over a repeating picture of a dot, so a
 * frame is two draw calls. Brighter dots are also larger: the second call adds their rims. Runs at about 20 fps, or at [ParticleView]'s pace on a
 * themed day (see [FrameClock]), and only while [running].
 */
class DotFieldView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var running = false
        set(value) {
            field = value
            if (value) FrameClock.start(this, FRAME_MS) else FrameClock.stop(this)
        }

    /** 0 on Home, 1 in idle mode. */
    var energy = 0f

    /** Whole pixels, so the repeated dot always lands the same. */
    private val pitch = dp(12f).roundToInt()
    private val baseDiameter = dp(1.8f)
    private val start = System.nanoTime()

    /** Each dot's brightness scale: [LEFT_EDGE] at the left edge, rising to full by the middle of the screen. */
    private var fades = FloatArray(0)
    /** Each dot's place along the two waves. A wave is sin(place - time), and its place never changes. */
    private var sinA = FloatArray(0)
    private var cosA = FloatArray(0)
    private var sinC = FloatArray(0)
    private var cosC = FloatArray(0)
    private var cores: Layer? = null
    private var rims: Layer? = null
    private val area = Rect()

    /** One pixel of [bitmap] per dot, drawn through [paint]'s repeating dot. */
    private class Layer(cols: Int, rows: Int, dot: Bitmap) {
        val bitmap: Bitmap = Bitmap.createBitmap(cols, rows, Bitmap.Config.ALPHA_8)
        val stride = bitmap.rowBytes
        val pixels: ByteArray = ByteArray(stride * rows)
        private val buffer = ByteBuffer.wrap(pixels)
        // Unfiltered: a dot's pixel covers its whole cell and nothing of the next one's.
        private val paint = Paint().apply {
            isFilterBitmap = false
            shader = BitmapShader(dot, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
        }

        fun draw(canvas: Canvas, area: Rect, alpha: Int) {
            buffer.rewind()
            bitmap.copyPixelsFromBuffer(buffer)
            paint.alpha = alpha
            canvas.drawBitmap(bitmap, null, area, paint)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w == 0 || h == 0) return
        val cols = w / pitch + 1
        val rows = h / pitch + 1
        val n = cols * rows
        val xs = FloatArray(n) { (it % cols + 0.5f) * pitch }
        val ys = FloatArray(n) { (it / cols + 0.5f) * pitch }
        fades = FloatArray(n) {
            val x = (xs[it] / w / FADE_TO).coerceIn(0f, 1f)
            LEFT_EDGE + (1f - LEFT_EDGE) * x * x * (3f - 2f * x)
        }
        val placeA = FloatArray(n) { TWO_PI * (xs[it] / w * 1.2f + ys[it] / h * 0.6f) }
        val placeC = FloatArray(n) { TWO_PI * (ys[it] / h - xs[it] / w * 0.5f) }
        sinA = FloatArray(n) { sin(placeA[it]) }
        cosA = FloatArray(n) { cos(placeA[it]) }
        sinC = FloatArray(n) { sin(placeC[it]) }
        cosC = FloatArray(n) { cos(placeC[it]) }
        area.set(0, 0, cols * pitch, rows * pitch)
        val (core, rim) = dotAndRim()
        cores = Layer(cols, rows, core)
        rims = Layer(cols, rows, rim)
    }

    /** The smallest dot, and what the largest one adds around it. */
    private fun dotAndRim(): Pair<Bitmap, Bitmap> {
        fun dot(diameter: Float) = Bitmap.createBitmap(pitch, pitch, Bitmap.Config.ARGB_8888).also {
            Canvas(it).drawCircle(pitch / 2f, pitch / 2f, diameter / 2, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
        }
        val core = dot(baseDiameter * SMALLEST)
        val rim = dot(baseDiameter * LARGEST)
        for (y in 0 until pitch) for (x in 0 until pitch) {
            val a = (Color.alpha(rim.getPixel(x, y)) - Color.alpha(core.getPixel(x, y))).coerceAtLeast(0)
            rim.setPixel(x, y, Color.argb(a, 255, 255, 255))
        }
        return core to rim
    }

    override fun onDetachedFromWindow() {
        FrameClock.stop(this)
        super.onDetachedFromWindow()
    }

    override fun onDraw(canvas: Canvas) {
        val cores = cores ?: return
        val rims = rims ?: return
        val t = (System.nanoTime() - start) / 1e9f
        val speed = 1f + energy * 1.2f
        val breath = 0.7f + 0.3f * (0.5f + 0.5f * sin(t * TWO_PI / BREATH_S))
        // sin(place - time) from the saved sines, so a frame works out four of them rather than two per dot.
        val sinTa = sin(t * 0.3f * speed)
        val cosTa = cos(t * 0.3f * speed)
        val sinTc = sin(t * 0.19f * speed)
        val cosTc = cos(t * 0.19f * speed)
        val cols = cores.bitmap.width
        for (i in fades.indices) {
            val a = 0.5f + 0.5f * (sinA[i] * cosTa - cosA[i] * sinTa)
            val c = 0.5f + 0.5f * (sinC[i] * cosTc - cosC[i] * sinTc)
            val wave = a * 0.6f + c * 0.4f
            val b = (FLOOR + (1f - FLOOR) * wave * wave * breath) * fades[i]
            val at = i / cols * cores.stride + i % cols
            cores.pixels[at] = (b * 255f).toInt().toByte()
            // The rim fills in as the dot brightens, on top of its light growing.
            rims.pixels[at] = (b * b * 255f).toInt().toByte()
        }
        val alpha = (MAX_ALPHA + (IDLE_ALPHA - MAX_ALPHA) * energy).toInt()
        cores.draw(canvas, area, alpha)
        rims.draw(canvas, area, alpha)
    }

    private fun dp(v: Float) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private companion object {
        /** The dimmest and the brightest dot's size, to the base diameter. */
        const val SMALLEST = 0.85f
        const val LARGEST = 1.25f
        /** Every dot keeps at least this share of its brightness, so no part of the grid goes black. */
        const val FLOOR = 0.35f
        const val LEFT_EDGE = 0.35f
        /** Where the left-edge dimming ends, as a fraction of the screen's width. */
        const val FADE_TO = 0.5f
        const val MAX_ALPHA = 50f
        const val IDLE_ALPHA = 80f
        const val BREATH_S = 10f
        const val FRAME_MS = 50L
        const val TWO_PI = (2 * PI).toFloat()
    }
}
