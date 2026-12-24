package dev.mrrosoff.tv.dot.homeassistant

import android.accessibilityservice.AccessibilityService
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.PowerManager
import android.provider.Settings
import dev.mrrosoff.tv.dot.R
import dev.mrrosoff.tv.dot.photos.Photos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * Music on the living room speaker (ha_speaker, a Sonos media_player). While the screensaver's photos are up,
 * [NowPlayingCard] shows the song over them; and music starting while Home is on screen starts the photos.
 * The speaker playing the TV's own sound (a soundbar on its TV input) isn't music. Music over the photos also
 * keeps the TV from standby, for up to four hours; see [keepAwake].
 */
class NowPlaying(private val service: AccessibilityService, private val homeVisible: () -> Boolean) {

    class Track(val title: String, val artist: String?, val picture: String?)

    private val ha = HomeAssistant.get(service)
    private val entity = service.getString(R.string.ha_speaker).trim()
    private val power = service.getSystemService(PowerManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val card = NowPlayingCard(service)

    private var track: Track? = null
    private var art: Bitmap? = null
    private var artFor: String? = null
    private var artJob: Job? = null
    private var stopping: Job? = null
    private var dreaming = false
    /** Holding standby off while music plays over the photos; see [keepAwake]. */
    private var keeping: Job? = null

    fun start() {
        if (!ha.enabled || entity.isEmpty()) return
        scope.launch {
            ha.watch(trigger(), connected = { ha.state(entity)?.let { changed(it, fresh = false) } }) { fired ->
                (fired["to_state"] as? JsonObject)?.let { changed(it, fresh = true) }
            }
        }
    }

    fun stop() {
        card.hide(now = true)
        keepAwake(false)
        scope.cancel()
    }

    /** The screensaver came or went; the card only ever shows over it. */
    fun dreamingChanged(dreaming: Boolean) {
        if (this.dreaming == dreaming) return
        this.dreaming = dreaming
        showOrHide()
    }

    /** No `to`, so song changes (attributes) fire as well as play and pause. */
    private fun trigger() = buildJsonObject {
        put("platform", "state")
        put("entity_id", entity)
    }

    /** [fresh] is a change as it happened, not a catch-up after (re)connecting, so it may start the photos. */
    private fun changed(state: JsonObject, fresh: Boolean) {
        val now = music(state)
        if (now == null) {
            // Between songs Sonos can blink out of playing; only a lasting stop hides the card.
            if (track != null && stopping?.isActive != true) stopping = scope.launch {
                delay(STOP_GRACE_MS)
                track = null
                showOrHide()
            }
            return
        }
        stopping?.cancel()
        val started = track == null
        track = now
        if (started && fresh && !dreaming && homeVisible() && power.isInteractive) Photos.start(service)
        loadArt(now.picture)
        showOrHide()
    }

    private fun music(state: JsonObject): Track? {
        val a = state["attributes"] as? JsonObject ?: return null
        fun str(key: String) = a[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        if (state["state"]?.jsonPrimitive?.contentOrNull != "playing") return null
        if (str("source") == "TV" || str("media_content_id")?.startsWith("x-sonos-htastream") == true) return null
        val title = str("media_title") ?: return null
        return Track(title, str("media_artist"), str("entity_picture"))
    }

    private fun loadArt(picture: String?) {
        // entity_picture's query string changes with the song, so it identifies the art.
        if (picture == artFor) return
        artFor = picture
        art = null
        artJob?.cancel()
        if (picture == null) return
        artJob = scope.launch {
            val bytes = ha.bytes(picture) ?: return@launch
            art = withContext(Dispatchers.Default) { decode(bytes) }
            showOrHide()
        }
    }

    private fun showOrHide() {
        val t = track
        if (dreaming && t != null) card.show(t, art.takeIf { artFor == t.picture }) else card.hide()
        keepAwake(dreaming && t != null)
    }

    /**
     * Music over the photos holds off standby. A screen wake lock alone doesn't: the TV still sleeps from its
     * screensaver once the standby timer runs out. But letting go of one with ON_AFTER_RELEASE counts as user
     * activity, which restarts that timer without ending the screensaver. So: one such touch every few minutes
     * while music plays, and one last touch when it stops, so the TV sleeps [sleepTimeout] after the music. The
     * touches end [sleepTimeout] before [MUSIC_CAP_MS], so the TV sleeps at the cap at the latest.
     */
    private fun keepAwake(on: Boolean) {
        if (!on) {
            if (keeping?.isActive == true) touch()
            keeping?.cancel()
            keeping = null
            return
        }
        if (keeping != null) return
        keeping = scope.launch {
            val timeout = sleepTimeout()
            val until = System.currentTimeMillis() + MUSIC_CAP_MS - timeout
            val every = (timeout / 3).coerceIn(10_000L, TOUCH_MS)
            while (System.currentTimeMillis() < until) {
                touch()
                delay(every)
            }
        }
    }

    @Suppress("DEPRECATION") // Only a screen lock's release counts as activity.
    private fun touch() = power.newWakeLock(PowerManager.SCREEN_DIM_WAKE_LOCK or PowerManager.ON_AFTER_RELEASE, "dot:music")
        .run { acquire(1000); release() }

    /** The TV's standby timer (Settings → System → Power & Energy); never sleeping counts as none. */
    private fun sleepTimeout(): Long =
        Settings.Secure.getLong(service.contentResolver, "sleep_timeout", -1L).coerceIn(0L, MUSIC_CAP_MS - 60_000L)

    /** Down to about twice the card's size: album art can arrive at 640 px and more. */
    private fun decode(bytes: ByteArray): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        var sample = 1
        while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= ART_PX) sample *= 2
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private companion object {
        const val STOP_GRACE_MS = 6000L
        const val MUSIC_CAP_MS = 4 * 60 * 60 * 1000L
        const val TOUCH_MS = 5 * 60 * 1000L
        const val ART_PX = 240
    }
}
