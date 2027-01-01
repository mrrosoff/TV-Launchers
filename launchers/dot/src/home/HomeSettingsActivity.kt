package dev.mrrosoff.tv.dot.home

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.LinearLayout
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.data.Apps
import dev.mrrosoff.tv.dot.data.Prefs
import dev.mrrosoff.tv.dot.data.TvConfig
import dev.mrrosoff.tv.dot.dots.DotTextView
import dev.mrrosoff.tv.dot.remote.KeyService

/** Home screen settings on the TV: burn-in care, idle photos, the remote buttons, and which apps the wheel shows. */
class HomeSettingsActivity : Activity() {

    private lateinit var prefs: Prefs

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.panel)
        prefs = Prefs(this)
        findViewById<DotTextView>(R.id.panel_title).text = getString(R.string.home_settings)
        val list = findViewById<LinearLayout>(R.id.panel_rows)
        val rows = ArrayList<View>()

        fun toggle(label: Int, get: () -> Boolean, set: (Boolean) -> Unit) {
            rows += MenuRows.makeSwitch(this, getString(label), get) {
                set(it)
                KeyService.ensureEnabled(this)
            }.also { list.addView(it) }
        }
        toggle(R.string.pixel_shift, { prefs.pixelShift }, { prefs.pixelShift = it })
        toggle(R.string.idle_photos, { prefs.idlePhotos }, { prefs.idlePhotos = it })
        toggle(R.string.input_key, { prefs.inputKey }, { prefs.inputKey = it })
        toggle(R.string.settings_key, { prefs.settingsKey }, { prefs.settingsKey = it })
        if (getString(R.string.ha_soundbar).isNotEmpty()) {
            toggle(R.string.soundbar_volume, { prefs.soundbarVolume }, { prefs.soundbarVolume = it })
        }
        rows += MenuRows.make(this, getString(R.string.default_home)) {
            try {
                startActivity(Intent(Settings.ACTION_HOME_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: ActivityNotFoundException) {
                // Some builds have no home chooser.
            }
        }.also { list.addView(it) }

        list.addView(header(getString(R.string.apps_header)))
        val defaults = TvConfig.hiddenApps(this)
        val liveTv = TvConfig.liveTvPackage(this)
        for (app in Apps.cached(prefs).ifEmpty { Apps.load(this, prefs) }.filter { it.packageName != liveTv }) {
            rows += MenuRows.makeSwitch(this, app.label, { app.packageName !in prefs.hiddenApps(defaults) }) { shown ->
                val hidden = prefs.hiddenApps(defaults)
                prefs.setHiddenApps(if (shown) hidden - app.packageName else hidden + app.packageName)
            }.also { list.addView(it) }
        }

        MenuRows.chain(rows)
        rows.firstOrNull()?.requestFocus()
    }

    private fun header(text: String) = DotTextView(this).apply {
        this.text = text
        pitch = dp(1.6f)
        color = getColor(R.color.text_faint)
        val side = dp(16f).toInt()
        setPadding(side, dp(24f).toInt(), side, dp(10f).toInt())
    }
}
