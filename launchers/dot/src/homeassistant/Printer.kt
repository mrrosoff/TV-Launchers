package dev.mrrosoff.tv.dot.homeassistant

import android.accessibilityservice.AccessibilityService
import android.os.PowerManager
import dev.mrrosoff.tv.dot.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/**
 * A Bambu Lab printer, through the ha-bambulab integration; ha_printer is its entity prefix, as Muni-Display's
 * HA_PRINTER. A banner when a print finishes ("Print done", held back during a movie like the dryer's) or fails
 * ("Print failed", at once), and [Progress] for Home while it prepares, prints or is paused.
 */
class Printer(private val service: AccessibilityService) {

    private val ha = HomeAssistant.get(service)
    private val prefix = service.getString(R.string.ha_printer).trim()
    private val statusEntity = "sensor.${prefix}_print_status"
    private val banner = Banner(service)
    private val power = service.getSystemService(PowerManager::class.java)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var status: String? = null
    private var inMovie = false
    private var waiting: String? = null

    fun start() {
        if (!ha.enabled || prefix.isEmpty()) return
        scope.launch { ha.watch(trigger(), connected = { refresh() }) { changed(it) } }
    }

    fun stop() = scope.cancel()

    /** A movie app came to the front or went; "Print done" held back for a movie shows once it's gone. */
    fun movieChanged(movie: Boolean) {
        inMovie = movie
        val text = waiting ?: return
        if (movie) return
        waiting = null
        if (status == FINISHED) show(text)
    }

    private fun trigger() = buildJsonObject {
        put("platform", "state")
        put("entity_id", JsonArray(WATCHED.map { JsonPrimitive("sensor.${prefix}_$it") }))
        put("to", JsonNull)
    }

    private suspend fun changed(fired: JsonObject) {
        if (fired["entity_id"]?.jsonPrimitive?.content == statusEntity) {
            val from = fired.state("from_state")
            val to = fired.state("to_state")
            status = to
            if (to != FINISHED) waiting = null
            // Only a print that was going: not HA restarting, or the printer coming back online, already finished.
            if (from in ACTIVE) when (to) {
                FINISHED -> announce(service.getString(R.string.print_done), always = false)
                FAILED -> announce(service.getString(R.string.print_failed), always = true)
            }
        }
        refresh()
    }

    private fun announce(text: String, always: Boolean) {
        if (!power.isInteractive) return
        if (!always && inMovie) waiting = text else show(text)
    }

    private fun show(text: String) {
        if (power.isInteractive) scope.launch { banner.show(text) }
    }

    private suspend fun refresh() {
        val json = ha.template(template())?.let { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() } ?: return
        fun str(key: String) = json[key]?.jsonPrimitive?.contentOrNull
        fun num(key: String) = str(key)?.toDoubleOrNull()
        status = str("status")
        if (status !in ACTIVE) {
            Progress.publish(Progress.Source.PRINTER, emptyList())
            return
        }
        val end = json["end"]?.jsonPrimitive?.doubleOrNull?.let { (it * 1000).toLong() }
            ?: num("remaining")?.let { System.currentTimeMillis() + (minutes(it, str("remaining_unit")) * 60_000).toLong() }
        val stage = str("stage").orEmpty()
        Progress.publish(Progress.Source.PRINTER, listOf(Progress.Run.reported(
            service.getString(R.string.printer),
            fraction = ((num("progress") ?: 0.0) / 100).toFloat(),
            endsAt = end,
            paused = status == PAUSED,
            needsAttention = stage.startsWith("paused_") && stage != "paused_user",
        )))
    }

    /** ha-bambulab reports remaining_time in minutes but suggests hours, so take whichever unit the entity has. */
    private fun minutes(value: Double, unit: String?) = when (unit) {
        "h" -> value * 60
        "s" -> value / 60
        "d" -> value * 24 * 60
        else -> value
    }

    /** Muni-Display's printer template, so both read the same entities the same way. */
    private fun template() = """
        {% set e = 'sensor.${prefix}_' %}
        {{ {'status': states(e ~ 'print_status'),
            'stage': states(e ~ 'current_stage'),
            'progress': states(e ~ 'print_progress'),
            'remaining': states(e ~ 'remaining_time'),
            'remaining_unit': state_attr(e ~ 'remaining_time', 'unit_of_measurement'),
            'end': as_timestamp(states(e ~ 'end_time'), none)} | tojson }}
    """.trimIndent()

    private fun JsonObject.state(key: String) = (this[key] as? JsonObject)?.get("state")?.jsonPrimitive?.content

    private companion object {
        const val FINISHED = "finish"
        const val FAILED = "failed"
        const val PAUSED = "pause"
        val ACTIVE = setOf("prepare", "init", "slicing", "running", PAUSED)
        val WATCHED = listOf("print_status", "print_progress", "end_time", "current_stage")
    }
}
