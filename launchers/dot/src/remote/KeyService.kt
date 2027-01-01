package dev.mrrosoff.tv.dot.remote

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import dev.mrrosoff.tv.dot.data.Inputs
import dev.mrrosoff.tv.dot.data.Prefs
import dev.mrrosoff.tv.dot.data.TvConfig
import dev.mrrosoff.tv.dot.home.MainActivity
import dev.mrrosoff.tv.dot.home.registerSystemReceiver
import dev.mrrosoff.tv.dot.homeassistant.HomeAssistant
import dev.mrrosoff.tv.dot.homeassistant.Laundry
import dev.mrrosoff.tv.dot.homeassistant.NowPlaying
import dev.mrrosoff.tv.dot.homeassistant.Printer
import dev.mrrosoff.tv.dot.homeassistant.Lights
import dev.mrrosoff.tv.dot.homeassistant.SoundbarVolume

/**
 * While Home is on screen, Input opens Home's Inputs menu and Settings opens the TV's full Settings.
 *
 * Filtering keys stops held buttons from auto-repeating (holding Volume+ moves one step), so the
 * filter is only requested while Home is visible; in apps and on HDMI the remote is untouched. Some
 * remotes send their own scancodes for these buttons (set in the TV's tv.properties), so scancodes are
 * matched as well as keycodes.
 */
class KeyService : AccessibilityService() {

    private lateinit var prefs: Prefs
    private var inputScancode = 0
    private var settingsScancode = 0
    private var laundry: Laundry? = null
    private var printer: Printer? = null
    private var nowPlaying: NowPlaying? = null
    private var soundbar: SoundbarVolume? = null
    private var foreground: String? = null
    private val launchable = mutableMapOf<String, Boolean>()
    private var movieApps = emptySet<String>()

    override fun onServiceConnected() {
        prefs = Prefs(this)
        inputScancode = TvConfig.inputScancode(this)
        settingsScancode = TvConfig.settingsScancode(this)
        instance = this
        applyFilter()
        movieApps = TvConfig.movieApps(this)
        laundry = Laundry(this).also { it.start() }
        printer = Printer(this).also { it.start() }
        nowPlaying = NowPlaying(this) { homeVisible }.also { it.start() }
        soundbar = SoundbarVolume(this).also { it.start() }
        registerSystemReceiver(screen, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_DREAMING_STARTED)
            addAction(Intent.ACTION_DREAMING_STOPPED)
        })
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(screen) }
        laundry?.stop()
        printer?.stop()
        nowPlaying?.stop()
        soundbar?.stop()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun applyFilter() {
        val info = serviceInfo ?: return
        val on = homeVisible && (prefs.inputKey || prefs.settingsKey)
        val flags = if (on) {
            info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        } else {
            info.flags and AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS.inv()
        }
        if (flags != info.flags) {
            info.flags = flags
            serviceInfo = info
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (!::prefs.isInitialized || !homeVisible) return false
        val target = when {
            prefs.inputKey && (matches(event, inputScancode) || event.keyCode == KeyEvent.KEYCODE_TV_INPUT) ->
                Intent(this, MainActivity::class.java).setAction(MainActivity.ACTION_SHOW_INPUTS)
            prefs.settingsKey && (matches(event, settingsScancode) || event.keyCode == KeyEvent.KEYCODE_SETTINGS) ->
                Intent(Settings.ACTION_SETTINGS)
            else -> return false
        }
        // Swallow the release and repeats too, or the stock handler would also act on this press.
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            startActivity(target.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return true
    }

    private fun matches(event: KeyEvent, scancode: Int) = scancode != 0 && event.scanCode == scancode

    /** Tells Laundry which app is in front; windows from apps with no TV launcher (volume, dialogs) don't count. */
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event?.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == foreground) return
        val isApp = launchable.getOrPut(pkg) { packageManager.getLeanbackLaunchIntentForPackage(pkg) != null }
        if (!isApp) return
        foreground = pkg
        movieChanged()
    }

    private val screen = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_DREAMING_STARTED -> dreamingChanged(true)
                Intent.ACTION_DREAMING_STOPPED, Intent.ACTION_SCREEN_OFF -> dreamingChanged(false)
            }
            movieChanged()
        }
    }

    private fun dreamingChanged(dreaming: Boolean) {
        nowPlaying?.dreamingChanged(dreaming)
        soundbar?.dreamingChanged(dreaming)
    }

    /** A movie is on when one of tv.properties' movie_apps is in front and the screen is on. */
    private fun movieChanged() {
        val movie = foreground in movieApps && getSystemService(PowerManager::class.java).isInteractive
        laundry?.movieChanged(movie)
        printer?.movieChanged(movie)
        Lights.get(this).movie(movie)
    }

    override fun onInterrupt() = Unit

    companion object {
        private var instance: KeyService? = null
        private var homeVisible = false

        /** Called by Home as it comes and goes, so the filter only runs while Home is on screen. */
        fun setHomeVisible(visible: Boolean) {
            homeVisible = visible
            instance?.applyFilter()
        }

        /** A force stop or reinstall turns accessibility services off; Home turns this one back on. */
        fun ensureEnabled(context: Context) {
            val prefs = Prefs(context)
            // The Home Assistant integrations run in this service too, whatever the remote's buttons are set to.
            if (!prefs.inputKey && !prefs.settingsKey && !HomeAssistant.get(context).enabled) return
            val cr = context.contentResolver
            val me = ComponentName(context, KeyService::class.java)
            val enabled = Settings.Secure.getString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES).orEmpty()
            // Android may list this service by its short name or its full one, so compare what the names mean. Listed
            // twice, as earlier versions could leave it, it's written back once.
            val listed = enabled.split(':').filter { it.isNotEmpty() }
            val others = listed.filter { ComponentName.unflattenFromString(it) != me }
            if (listed.size - others.size == 1) return
            try {
                val list = (others + me.flattenToString()).joinToString(":")
                Settings.Secure.putString(cr, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES, list)
                Settings.Secure.putInt(cr, Settings.Secure.ACCESSIBILITY_ENABLED, 1)
            } catch (e: SecurityException) {
                // No WRITE_SECURE_SETTINGS: install.sh enables the service instead.
            }
        }
    }
}
