package dev.mrrosoff.tv.dot.photos

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import dev.mrrosoff.tv.dot.R

/**
 * The TV's own screensaver, started now: on Google TV, Ambient mode's Google Photos slideshow. Albums are chosen
 * in the TV's Ambient mode settings (see the TV's README). Started from the wheel's Photos entry, from Home going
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

/** Photos on the wheel: starts the slideshow and gets out of the way, so waking it lands back on Home. */
class PhotosActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (!Photos.start(this)) Toast.makeText(this, R.string.no_screensaver, Toast.LENGTH_SHORT).show()
        finish()
    }
}
