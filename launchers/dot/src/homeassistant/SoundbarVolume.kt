package dev.mrrosoff.tv.dot.homeassistant

import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.data.Prefs
import dev.mrrosoff.tv.dot.home.registerSystemReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.math.roundToInt

/**
 * The remote's volume for a soundbar on HDMI ARC (ha_soundbar, a Sonos media_player), with Dot's own
 * [VolumeDisplay] in place of the TV's, which on a BRAVIA puts a black strip across the picture.
 *
 * The TV normally passes each press on over HDMI-CEC, and shows its display when the soundbar answers. With that
 * turned off ([CEC_VOLUME]) a press only moves the TV's own number, which ARC ignores and nothing displays; that
 * change is the press, and Home Assistant sets the soundbar. No buttons are filtered, so the remote is untouched.
 *
 * CEC volume is off only while this can do the job. If the soundbar isn't the output, Home Assistant doesn't
 * answer, or the service stops, it goes back on and the remote works as it did.
 */
class SoundbarVolume(private val service: AccessibilityService) {

    private val ha = HomeAssistant.get(service)
    private val entity = service.getString(R.string.ha_soundbar).trim()
    private val audio = service.getSystemService(AudioManager::class.java)
    private val power = service.getSystemService(PowerManager::class.java)
    private val prefs = Prefs(service)
    private val display = VolumeDisplay(service)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val steps = VolumeSteps()
    private val wake = Channel<Unit>(Channel.CONFLATED)

    private var started = false
    /** CEC volume is off and presses are ours. */
    private var ours = false
    /** The soundbar's volume, 0 to 100; null while Home Assistant can't say. */
    private var level: Int? = null
    /** Where the presses have got to, until they stop for [SETTLE_MS]. */
    private var target: Int? = null
    private var wantMute: Boolean? = null
    private var weMuted = false
    /** What [sync] just set the TV's own number to, so its change isn't taken for a press. */
    private var syncing: Int? = null
    private var settling: Job? = null
    private var retrying: Job? = null

    fun start() {
        // Later Androids keep the CEC setting elsewhere.
        if (!ha.enabled || entity.isEmpty() || Build.VERSION.SDK_INT !in Build.VERSION_CODES.S..Build.VERSION_CODES.S_V2) return
        started = true
        // Left off if the last run was killed: the TV has it until Home Assistant answers.
        if (Settings.Global.getInt(service.contentResolver, CEC_VOLUME, 1) == 0) cecVolume(true)
        service.registerSystemReceiver(changes, IntentFilter().apply {
            addAction(VOLUME_CHANGED)
            addAction(MUTE_CHANGED)
        })
        audio.registerAudioDeviceCallback(devices, Handler(Looper.getMainLooper()))
        prefs.register(toggled)
        scope.launch {
            ha.watch(trigger(), connected = { read(ha.state(entity)) }) { fired -> read(fired["to_state"] as? JsonObject) }
        }
        scope.launch { for (signal in wake) send() }
    }

    fun stop() {
        if (!started) return
        started = false
        scope.cancel()
        runCatching { service.unregisterReceiver(changes) }
        audio.unregisterAudioDeviceCallback(devices)
        prefs.unregister(toggled)
        display.hide()
        if (ours) cecVolume(true)
        ours = false
    }

    /** The screensaver came or went. */
    fun dreamingChanged(dreaming: Boolean) {
        display.overPhotos = dreaming
    }

    private fun trigger() = buildJsonObject {
        put("platform", "state")
        put("entity_id", entity)
    }

    private fun read(state: JsonObject?) {
        level = state?.get("attributes")?.jsonObject?.get("volume_level")?.jsonPrimitive?.doubleOrNull
            ?.let { (it * 100).roundToInt().coerceIn(0, 100) }
        decide()
        if (ours && target == null) settle()
    }

    /** Takes the presses, or gives them back to the TV. */
    private fun decide() {
        if (!started) return
        val should = prefs.soundbarVolume && level != null && onArc()
        if (should == ours) return
        ours = should && cecVolume(false)
        if (!ours) {
            if (!should) cecVolume(true)
            target = null
            settling?.cancel()
        }
        Log.i(TAG, if (ours) "Soundbar volume: through Home Assistant" else "Soundbar volume: left to the TV")
    }

    private fun onArc() = audio.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any {
        it.type == AudioDeviceInfo.TYPE_HDMI_ARC || it.type == AudioDeviceInfo.TYPE_HDMI_EARC
    }

    private fun cecVolume(on: Boolean): Boolean = try {
        Settings.Global.putInt(service.contentResolver, CEC_VOLUME, if (on) 1 else 0)
    } catch (e: SecurityException) {
        false // No WRITE_SECURE_SETTINGS: the TV keeps the volume.
    }

    private val changes = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (!ours || intent.getIntExtra(EXTRA_STREAM, -1) != AudioManager.STREAM_MUSIC) return
            if (intent.action == MUTE_CHANGED) return muted(intent.getBooleanExtra(EXTRA_MUTED, false))
            val from = intent.getIntExtra(EXTRA_FROM, -1)
            val to = intent.getIntExtra(EXTRA_TO, -1)
            if (from < 0 || to < 0) return
            if (to == syncing) {
                syncing = null
                return
            }
            val by = steps.changed(from, to, SystemClock.elapsedRealtime())
            if (by != 0) pressed(by)
        }
    }

    private fun pressed(by: Int) {
        val now = ((target ?: level ?: return) + by).coerceIn(0, 100)
        target = now
        display.show(now, muted = false)
        wake.trySend(Unit)
        settle()
    }

    /** The assistant and standby mute the TV too; going to sleep mustn't mute music on the soundbar. */
    private fun muted(on: Boolean) {
        if (on && !power.isInteractive || !on && !weMuted) return
        weMuted = on
        wantMute = on
        display.show(target ?: level ?: return, on)
        wake.trySend(Unit)
    }

    private suspend fun send() {
        val mute = wantMute
        if (mute != null) {
            wantMute = null
            if (!call("volume_mute") { put("is_volume_muted", mute) }) return failed()
        }
        val to = target ?: return
        if (to == level) return
        if (!call("volume_set") { put("volume_level", to / 100.0) }) return failed()
        level = to
    }

    private suspend fun call(name: String, extra: kotlinx.serialization.json.JsonObjectBuilder.() -> Unit) =
        ha.service("media_player", name, buildJsonObject {
            put("entity_id", entity)
            extra()
        }, CALL_TIMEOUT_MS)

    /** Home Assistant didn't answer: the TV has the volume back until it does. */
    private fun failed() {
        level = null
        display.hide()
        decide()
        if (retrying?.isActive == true) return
        retrying = scope.launch {
            while (level == null) {
                delay(RETRY_MS)
                read(ha.state(entity))
            }
        }
    }

    /** Once the presses stop, the TV's own number follows the soundbar, so it has room to move both ways. */
    private fun settle() {
        settling?.cancel()
        settling = scope.launch {
            delay(SETTLE_MS)
            target = null
            sync()
        }
    }

    private fun sync() {
        val to = level ?: return
        if (!ours || audio.isStreamMute(AudioManager.STREAM_MUSIC) || audio.getStreamVolume(AudioManager.STREAM_MUSIC) == to) return
        syncing = to
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, to, 0)
    }

    private val devices = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(added: Array<out AudioDeviceInfo>) = decide()
        override fun onAudioDevicesRemoved(removed: Array<out AudioDeviceInfo>) = decide()
    }

    /** Held here: preferences only keep a weak reference. */
    private val toggled = SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> decide() }

    private companion object {
        const val TAG = "Dot"
        /** Android 12's stored form of the CEC setting volume_control_enabled; the TV watches it. */
        const val CEC_VOLUME = "hdmi_control_volume_control_enabled"
        const val VOLUME_CHANGED = "android.media.VOLUME_CHANGED_ACTION"
        const val MUTE_CHANGED = "android.media.STREAM_MUTE_CHANGED_ACTION"
        const val EXTRA_STREAM = "android.media.EXTRA_VOLUME_STREAM_TYPE"
        const val EXTRA_FROM = "android.media.EXTRA_PREV_VOLUME_STREAM_VALUE"
        const val EXTRA_TO = "android.media.EXTRA_VOLUME_STREAM_VALUE"
        const val EXTRA_MUTED = "android.media.EXTRA_STREAM_VOLUME_MUTED"
        const val SETTLE_MS = 2000L
        const val CALL_TIMEOUT_MS = 3000L
        const val RETRY_MS = 30_000L
    }
}
