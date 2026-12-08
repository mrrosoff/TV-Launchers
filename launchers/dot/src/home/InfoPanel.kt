package dev.mrrosoff.tv.dot.home

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.text.format.DateFormat
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.data.Occasion
import dev.mrrosoff.tv.dot.data.Occasions
import dev.mrrosoff.tv.dot.data.Prefs
import dev.mrrosoff.tv.dot.data.Weather
import dev.mrrosoff.tv.dot.dots.DotIconView
import dev.mrrosoff.tv.dot.dots.DotRingView
import dev.mrrosoff.tv.dot.dots.DotTextView
import dev.mrrosoff.tv.dot.dots.ParticleView
import dev.mrrosoff.tv.dot.homeassistant.Progress
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.roundToInt

/**
 * The right side of Home: clock, date, the weather now, a progress ring for each machine running, and on themed days a
 * greeting with its emblem, the corner glow and the ambient particles.
 */
class InfoPanel(
    private val activity: Activity,
    private val prefs: Prefs,
    private val handler: Handler,
) {
    private val occasionRow: View = activity.findViewById(R.id.occasion)
    private val emblem: ImageView = activity.findViewById(R.id.emblem)
    private val greeting: DotTextView = activity.findViewById(R.id.greeting)
    private val clock: DotTextView = activity.findViewById(R.id.clock)
    private val date: DotTextView = activity.findViewById(R.id.date)
    private val weather: View = activity.findViewById(R.id.weather)
    private val weatherIcon: DotIconView = activity.findViewById(R.id.weather_icon)
    private val temperature: DotTextView = activity.findViewById(R.id.temperature)
    private val condition: DotTextView = activity.findViewById(R.id.condition)
    private val particles: ParticleView = activity.findViewById(R.id.particles)
    private val occasionGlow: View = activity.findViewById(R.id.occasion_glow)
    private val progress: LinearLayout = activity.findViewById(R.id.progress)
    private var scope = MainScope()

    init {
        clock.morph = true
    }

    private val background = Executors.newSingleThreadExecutor()
    private var occasion: Occasion? = null
    private var occasionDay = -1
    private var visible = false

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tick()
    }
    private val weatherRefresh = Runnable { refreshWeather() }

    fun start() {
        applyOccasion()
        activity.registerSystemReceiver(clockReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        showWeather(Weather.cached(prefs))
        refreshWeather()
        scope = MainScope()
        scope.launch { Progress.changes.collect { showProgress() } }
    }

    fun stop() {
        activity.unregisterReceiver(clockReceiver)
        handler.removeCallbacks(weatherRefresh)
        scope.cancel()
    }

    fun destroy() = background.shutdownNow()

    /** Particles only move while Home is actually on screen. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        particles.running = visible && particles.visibility == View.VISIBLE
    }

    fun applyOccasion() {
        val today = Calendar.getInstance()
        occasionDay = today.get(Calendar.DAY_OF_YEAR)
        val birthdays = activity.getString(R.string.birthdays)
        val o = prefs.themePreview.takeIf { it.isNotEmpty() }?.let { Occasions.preview(it, birthdays) }
            ?: Occasions.on(today, birthdays)
        occasion = o
        if (o == null) {
            occasionRow.visibility = View.GONE
            occasionGlow.visibility = View.GONE
            particles.show(ParticleView.Effect.NONE, intArrayOf())
        } else {
            emblem.setImageResource(o.emblem)
            emblem.imageTintList = ColorStateList.valueOf(o.accent)
            greeting.text = o.greeting
            greeting.color = o.accent
            occasionRow.visibility = View.VISIBLE
            occasionGlow.background = GradientDrawable().apply {
                gradientType = GradientDrawable.RADIAL_GRADIENT
                setGradientCenter(0.88f, 0.22f)
                gradientRadius = activity.resources.displayMetrics.widthPixels * 0.55f
                colors = intArrayOf((o.secondary and 0x00FFFFFF) or 0x33000000, o.secondary and 0x00FFFFFF)
            }
            occasionGlow.visibility = View.VISIBLE
            particles.show(o.effect, intArrayOf(o.accent, o.secondary, 0xFFFFFFFF.toInt()))
        }
        setVisible(visible)
        tick()
    }

    private fun tick() {
        if (Calendar.getInstance().get(Calendar.DAY_OF_YEAR) != occasionDay) {
            applyOccasion()
            return
        }
        val now = Date()
        clock.text = DateFormat.getTimeFormat(activity).format(now)
        val pattern = DateFormat.getBestDateTimePattern(activity.resources.configuration.locales[0], "EEEEMMMMd")
        date.text = DateFormat.format(pattern, now).toString().replace(",", "")
        showProgress()
    }

    /**
     * A ring of dots for each machine running, filling as it goes: the time left inside and its name below. Laundry
     * past its expected time counts minutes over, red from 10 over; a print that stopped for help is red too.
     */
    private fun showProgress() {
        val runs = Progress.runs
        progress.removeAllViews()
        progress.visibility = if (runs.isEmpty()) View.GONE else View.VISIBLE
        val now = System.currentTimeMillis()
        for ((i, run) in runs.withIndex()) {
            val left = run.minutesLeft(now)
            val alarm = run.needsAttention || (left != null && left <= -OVERDUE_MIN)
            val (number, unit) = when {
                left == null -> "--" to ""
                left >= 0 -> timeLeft(left)
                else -> timeLeft(-left).let { (n, u) -> "+$n" to activity.getString(R.string.over, u) }
            }
            progress.addView(progressCell(
                fraction = if (alarm) 1f else run.fraction(now),
                ringColor = activity.getColor(
                    when {
                        alarm -> R.color.overdue
                        run.paused -> R.color.text_faint
                        else -> R.color.accent
                    },
                ),
                number = number,
                numberColor = activity.getColor(if (alarm) R.color.overdue else R.color.text),
                unit = unit,
                label = if (run.paused) activity.getString(R.string.paused, run.name) else run.name,
            ), wrap().apply {
                if (i > 0) marginStart = activity.dp(28f).toInt()
            })
        }
    }

    /** A vertical LinearLayout's children fill its width by default, which would draw them from its left edge. */
    private fun wrap() = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT)

    /** Minutes up to 99, then whole hours, as Muni-Display shows them. */
    private fun timeLeft(minutes: Int): Pair<String, String> =
        if (minutes < 100) minutes.toString() to activity.getString(R.string.minutes_short)
        else (minutes / 60.0).roundToInt().toString() to activity.getString(R.string.hours_short)

    private fun progressCell(fraction: Float?, ringColor: Int, number: String, numberColor: Int, unit: String, label: String): View {
        val ringSize = activity.dp(RING_DP).toInt()
        val centre = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(DotTextView(activity).apply {
                text = number
                pitch = activity.dp(3f)
                color = numberColor
            }, wrap())
            if (unit.isNotEmpty()) addView(DotTextView(activity).apply {
                text = unit
                pitch = activity.dp(1.3f)
                color = activity.getColor(R.color.text_faint)
                setPadding(0, activity.dp(5f).toInt(), 0, 0)
            }, wrap())
        }
        val ring = FrameLayout(activity).apply {
            addView(DotRingView(activity).apply {
                this.fraction = fraction
                color = ringColor
            }, FrameLayout.LayoutParams(ringSize, ringSize))
            addView(centre, FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER,
            ))
        }
        return LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            addView(ring, wrap())
            addView(DotTextView(activity).apply {
                text = label
                pitch = activity.dp(1.8f)
                color = activity.getColor(R.color.text_faint)
                setPadding(0, activity.dp(12f).toInt(), 0, 0)
            }, wrap())
        }
    }

    private fun showWeather(now: Weather.Now?) {
        if (now == null) {
            weather.visibility = View.GONE
            return
        }
        weatherIcon.icon = Weather.icon(now.code, now.isDay)
        temperature.text = activity.getString(R.string.degrees, now.temperature)
        condition.text = Weather.describe(activity, now.code)
        weather.visibility = View.VISIBLE
    }

    private fun refreshWeather() {
        handler.removeCallbacks(weatherRefresh)
        handler.postDelayed(weatherRefresh, WEATHER_CHECK_MS)
        if (!Weather.isStale(prefs) && Weather.cached(prefs) != null) return
        background.execute {
            val now = Weather.fetch(activity, prefs)
            if (now != null) handler.post { showWeather(now) }
        }
    }

    private companion object {
        const val WEATHER_CHECK_MS = 10 * 60 * 1000L
        const val OVERDUE_MIN = 10
        const val RING_DP = 88f
    }
}
