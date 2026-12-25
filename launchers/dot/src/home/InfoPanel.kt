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
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.data.Occasion
import dev.mrrosoff.tv.dot.data.Occasions
import dev.mrrosoff.tv.dot.data.Prefs
import dev.mrrosoff.tv.dot.data.Weather
import dev.mrrosoff.tv.dot.dots.DotIconView
import dev.mrrosoff.tv.dot.dots.DotTextView
import dev.mrrosoff.tv.dot.dots.ParticleView
import dev.mrrosoff.tv.dot.homeassistant.Progress
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.Date

/**
 * The right side of Home: clock, date, the weather now, a progress ring for each machine running or waiting to be
 * emptied, and on themed days a greeting with its emblem, the corner glow and the ambient particles.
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
    private val cells = ArrayList<ProgressCell>()
    /** Everything that runs while Home is started. */
    private var scope = MainScope()

    init {
        clock.morph = true
    }

    /** A theme shown whatever the date, for trying one out over ADB; forgotten once Home is left. */
    var preview = ""
        set(id) {
            field = id
            applyOccasion()
        }
    private var occasionDay = -1
    private var visible = false

    private val clockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = tick()
    }
    /** When New Year's Eve's countdown ends; null on any other day. */
    private var midnight: Calendar? = null
    private val countdownTick = Runnable { countDown() }

    fun start() {
        applyOccasion()
        activity.registerSystemReceiver(clockReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        })
        scope = MainScope()
        scope.launch { keepWeather() }
        scope.launch { Progress.changes.collect { showProgress() } }
    }

    fun stop() {
        activity.unregisterReceiver(clockReceiver)
        preview = ""
        handler.removeCallbacks(countdownTick)
        scope.cancel()
    }

    /** Particles only move while Home is actually on screen. */
    fun setVisible(visible: Boolean) {
        this.visible = visible
        particles.running = visible && particles.visibility == View.VISIBLE
    }

    fun applyOccasion() {
        val today = Calendar.getInstance()
        occasionDay = today.get(Calendar.DAY_OF_YEAR)
        val birthdays = activity.getString(R.string.birthdays)
        val o = preview.takeIf { it.isNotEmpty() }?.let { Occasions.preview(it, birthdays) }
            ?: Occasions.on(today, birthdays)
        midnight = when {
            o?.id != Occasions.NEW_YEARS_EVE -> null
            preview.isEmpty() -> Countdown.nextYear(today)
            else -> (today.clone() as Calendar).apply { add(Calendar.MILLISECOND, PREVIEW_MS) }
        }
        show(o)
        tick()
        countDown()
    }

    private fun show(o: Occasion?) {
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
    }

    /** New Year's Eve: the time left in place of the greeting, the last minute's seconds on the clock, then fireworks. */
    private fun countDown() {
        handler.removeCallbacks(countdownTick)
        val end = midnight ?: return
        val now = System.currentTimeMillis()
        val left = Countdown.secondsLeft(now, end.timeInMillis)
        if (left <= 0) {
            midnight = null
            show(Occasions.newYear())
            tick()
            return
        }
        val year = if (preview.isEmpty()) end.get(Calendar.YEAR) else end.get(Calendar.YEAR) + 1
        if (left <= 60) {
            greeting.text = activity.getString(R.string.countdown_seconds, year)
            clock.text = left.toString()
        } else {
            val minutes = ((left + 59) / 60).toInt()
            greeting.text = if (minutes < 60) activity.getString(R.string.countdown_minutes, minutes, year)
            else activity.getString(R.string.countdown_hours, minutes / 60, minutes % 60, year)
        }
        handler.postDelayed(countdownTick, Countdown.untilNextChange(now, end.timeInMillis))
    }

    private fun tick() {
        if (Calendar.getInstance().get(Calendar.DAY_OF_YEAR) != occasionDay) {
            applyOccasion()
            return
        }
        val now = Date()
        val lastMinute = midnight?.let { Countdown.secondsLeft(now.time, it.timeInMillis) in 1..60 } == true
        if (!lastMinute) clock.text = DateFormat.getTimeFormat(activity).format(now)
        val pattern = DateFormat.getBestDateTimePattern(activity.resources.configuration.locales[0], "EEEEMMMMd")
        date.text = DateFormat.format(pattern, now).toString().replace(",", "")
        showProgress()
    }

    /** A [ProgressCell] for each run, kept from one update to the next. */
    private fun showProgress() {
        val runs = Progress.runs
        val now = System.currentTimeMillis()
        while (cells.size > runs.size) progress.removeView(cells.removeAt(cells.lastIndex).view)
        while (cells.size < runs.size) {
            val cell = ProgressCell(activity)
            progress.addView(cell.view, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT,
            ).apply { if (cells.isNotEmpty()) marginStart = activity.dp(28f).toInt() })
            cells += cell
        }
        progress.visibility = if (runs.isEmpty()) View.GONE else View.VISIBLE
        runs.forEachIndexed { i, run -> cells[i].show(run, now) }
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

    /** The last answer at once, then a new one whenever it's stale. */
    private suspend fun keepWeather() {
        showWeather(withContext(Dispatchers.IO) { Weather.cached(prefs) })
        while (true) {
            if (Weather.isStale(prefs)) Weather.fetch(activity, prefs)?.let { showWeather(it) }
            delay(WEATHER_CHECK_MS)
        }
    }

    private companion object {
        const val WEATHER_CHECK_MS = 10 * 60 * 1000L
        /** New Year's Eve previewed: the last few seconds of it. */
        const val PREVIEW_MS = 75_000
    }
}
