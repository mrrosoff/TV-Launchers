package dev.mrrosoff.tv.dot.photos

import android.content.ComponentName
import android.content.Context
import android.content.Intent

/**
 * The TV's own screensaver, started now: on Google TV, Ambient mode's Google Photos slideshow. Albums are chosen
 * in the TV's Ambient mode settings (see the TV's README). Started by Back on Home, by Home going
 * idle, and by [dev.mrrosoff.tv.dot.homeassistant.NowPlaying] when music starts on the living room speaker.
 */
object Photos {

    /** SystemUI's "start the screensaver now" activity, as on a dock. */
    private val SOMNAMBULATOR = ComponentName("com.android.systemui", "com.android.systemui.Somnambulator")

    /** False when the TV has no screensaver to start; the caller can fall back to something else. */
    fun start(context: Context): Boolean = runCatching {
        context.startActivity(Intent(Intent.ACTION_MAIN).setComponent(SOMNAMBULATOR).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess
}
