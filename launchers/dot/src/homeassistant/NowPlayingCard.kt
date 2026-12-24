package dev.mrrosoff.tv.dot.homeassistant

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import dev.mrrosoff.tv.dot.home.dp
import kotlin.random.Random

/**
 * The song on the living room speaker, low and centred over the screensaver's photos, clear of its own captions
 * (album bottom left, clock and weather bottom right). Album art, title, artist on a smoky glass card.
 *
 * For the OLED: the card is never at full white, drifts to a new spot every [DRIFT_MS], fades out and back
 * between songs, and leaves once the music stops; the photos change underneath it all the while.
 */
class NowPlayingCard(private val service: AccessibilityService) {

    private val windows = service.getSystemService(WindowManager::class.java)
    private val handler = Handler(Looper.getMainLooper())
    private fun dp(v: Float) = service.dp(v)

    private val art = ImageView(service).apply {
        scaleType = ImageView.ScaleType.CENTER_CROP
        background = GradientDrawable().apply { setColor(0x26FFFFFF) }
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) = outline.setRoundRect(0, 0, view.width, view.height, dp(7f))
        }
        clipToOutline = true
    }
    private val title = line(TITLE_SP, 0xE6FFFFFF.toInt(), Typeface.create("sans-serif-medium", Typeface.NORMAL))
    private val artist = line(ARTIST_SP, 0x9EFFFFFF.toInt(), Typeface.create("sans-serif", Typeface.NORMAL))

    private val card = LinearLayout(service).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = GradientDrawable().apply {
            cornerRadius = dp(16f)
            setColor(0x8C0B0B0D.toInt())
            setStroke(dp(0.75f).toInt().coerceAtLeast(1), 0x1AFFFFFF)
        }
        val pad = dp(10f).toInt()
        setPadding(pad, pad, dp(22f).toInt(), pad)
        val size = dp(52f).toInt()
        addView(art, LinearLayout.LayoutParams(size, size))
        addView(LinearLayout(service).apply {
            orientation = LinearLayout.VERTICAL
            addView(title, LinearLayout.LayoutParams(-2, -2))
            addView(artist, LinearLayout.LayoutParams(-2, -2).apply { topMargin = dp(2f).toInt() })
        }, LinearLayout.LayoutParams(-2, -2).apply { marginStart = dp(14f).toInt() })
    }

    /** The window spans the bottom of the screen, with room above the card to drift into. */
    private val root = FrameLayout(service).apply {
        clipChildren = false
        setPadding(0, DRIFT_UP_DP.let { dp(it).toInt() }, 0, dp(BOTTOM_DP).toInt())
        addView(card, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER_HORIZONTAL or Gravity.BOTTOM))
    }

    private var attached = false
    private var leaving = false
    private var swapping = false
    private var shown: String? = null
    /** The newest of each, so a cover that arrives mid-fade still lands. */
    private var track: NowPlaying.Track? = null
    private var cover: Bitmap? = null

    fun show(track: NowPlaying.Track, cover: Bitmap?) {
        val key = "${track.title}\u0000${track.artist}"
        this.track = track
        this.cover = cover
        if (!attached) {
            fill()
            shown = key
            card.alpha = 0f
            card.translationX = 0f
            card.translationY = dp(10f)
            windows.addView(root, params())
            attached = true
            leaving = false
            card.animate().alpha(1f).translationY(0f).setStartDelay(400).setDuration(900).setInterpolator(EASE)
                .withEndAction(null).start()
            handler.postDelayed(drift, DRIFT_MS)
            return
        }
        if (leaving) {
            leaving = false
            card.animate().cancel()
            // Cancelling may have dropped a half-done swap; show what's playing now.
            swapping = false
            shown = key
            fill()
            card.animate().alpha(1f).setStartDelay(0).setDuration(500).setInterpolator(EASE).withEndAction(null).start()
            handler.postDelayed(drift, DRIFT_MS)
        }
        if (key == shown) {
            if (!swapping) art.setImageBitmap(cover)
            return
        }
        // A new song: out, swap, back in.
        shown = key
        swapping = true
        card.animate().alpha(0f).setStartDelay(0).setDuration(450).setInterpolator(EASE).withEndAction {
            swapping = false
            fill()
            card.animate().alpha(1f).setStartDelay(150).setDuration(700).setInterpolator(EASE).withEndAction(null).start()
        }.start()
    }

    fun hide(now: Boolean = false) {
        if (!attached || (leaving && !now)) return
        handler.removeCallbacks(drift)
        swapping = false
        leaving = true
        if (now) return detach()
        card.animate().alpha(0f).translationY(card.translationY + dp(8f)).setStartDelay(0).setDuration(700)
            .setInterpolator(EASE).withEndAction { detach() }.start()
    }

    private fun detach() {
        card.animate().cancel()
        swapping = false
        runCatching { windows.removeView(root) }
        attached = false
        leaving = false
        shown = null
    }

    private fun fill() {
        val track = track ?: return
        fit(title, track.title, TITLE_SP)
        fit(artist, track.artist.orEmpty(), ARTIST_SP)
        artist.visibility = if (track.artist.isNullOrEmpty()) View.GONE else View.VISIBLE
        art.setImageBitmap(cover)
    }

    /**
     * Sizes [view] to its text, measured here rather than left to wrap_content, which kept the last song's width
     * and cut a longer title short. Long titles step down in size; only past [MAX_TEXT_DP] at [MIN_SP] do they
     * end in an ellipsis.
     */
    private fun fit(view: TextView, text: String, sp: Float) {
        val max = dp(MAX_TEXT_DP)
        var size = sp
        view.textSize = size
        while (view.paint.measureText(text) > max && size > MIN_SP) {
            size = (size - 0.5f).coerceAtLeast(MIN_SP)
            view.textSize = size
        }
        // Room for the shadow, and a pixel of rounding.
        val width = minOf(view.paint.measureText(text), max) + dp(4f) + 1
        view.text = text
        view.layoutParams = (view.layoutParams as LinearLayout.LayoutParams).apply { this.width = width.toInt() }
    }

    /** Slowly, somewhere else in the free strip between the screensaver's captions. */
    private val drift = object : Runnable {
        override fun run() {
            if (!attached || leaving) return
            val x = (Random.nextFloat() * 2 - 1) * dp(DRIFT_X_DP)
            val y = -Random.nextFloat() * dp(DRIFT_UP_DP)
            card.animate().translationX(x).translationY(y).setStartDelay(0).setDuration(8000).setInterpolator(EASE)
                .withEndAction(null).start()
            handler.postDelayed(this, DRIFT_MS)
        }
    }

    private fun line(sp: Float, color: Int, face: Typeface) = TextView(service).apply {
        textSize = sp
        setTextColor(color)
        typeface = face
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        setShadowLayer(dp(4f), 0f, dp(1f), 0x66000000)
        includeFontPadding = false
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.WRAP_CONTENT,
        WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.TRANSLUCENT,
    ).apply { gravity = Gravity.BOTTOM }

    private companion object {
        const val DRIFT_MS = 40_000L
        const val DRIFT_X_DP = 70f
        const val DRIFT_UP_DP = 16f
        const val BOTTOM_DP = 18f
        const val TITLE_SP = 15f
        const val ARTIST_SP = 12.5f
        const val MIN_SP = 11f
        /** The widest the text gets: the card stays clear of the captions at either side. */
        const val MAX_TEXT_DP = 380f
        val EASE = PathInterpolator(0.4f, 0f, 0.2f, 1f)
    }
}
