package dev.mrrosoff.tv.dot.homeassistant

import android.util.Log
import io.ktor.client.HttpClient
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/** Home Assistant triggers, all over one websocket that reconnects with backoff and closes when nobody watches. */
internal class Subscriptions(
    private val client: () -> HttpClient,
    private val url: String,
    private val token: String,
    private val firstRetry: Duration = 5.seconds,
) {

    /** One [watch] caller: what it subscribes to, and what the shared connection has for it. */
    private class Watcher(val trigger: JsonObject) {
        /** A fired trigger's variables, or null when the subscription was just (re)made. */
        val events = Channel<JsonObject?>(Channel.UNLIMITED)
    }

    private val watchers = MutableStateFlow<List<Watcher>>(emptyList())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        // One websocket carries every subscription, and is only open while someone is watching.
        scope.launch {
            watchers.map { it.isNotEmpty() }.distinctUntilChanged().collectLatest { if (it) stayConnected() }
        }
    }

    /**
     * Keeps [trigger] subscribed for as long as the caller runs, and runs [onFire] with the trigger's variables each
     * time it fires. [connected] runs after each (re)connection, so the caller can catch up on what it missed.
     */
    suspend fun watch(trigger: JsonObject, connected: suspend () -> Unit, onFire: suspend (JsonObject) -> Unit) {
        val watcher = Watcher(trigger)
        watchers.update { it + watcher }
        try {
            for (fired in watcher.events) {
                try {
                    if (fired == null) connected() else onFire(fired)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "A Home Assistant update could not be read", e)
                }
            }
        } finally {
            watchers.update { it - watcher }
        }
    }

    private suspend fun stayConnected() {
        var wait = firstRetry
        while (currentCoroutineContext().isActive) {
            val since = TimeSource.Monotonic.markNow()
            runCatching { connect() }
            if (since.elapsedNow() > 1.minutes) wait = firstRetry
            delay(wait)
            wait = (wait * 2).coerceAtMost(2.minutes)
        }
    }

    /** Subscribes every watcher, including ones that join later; returns when the connection drops. */
    private suspend fun connect() = client().webSocket(url.replaceFirst("http", "ws") + "/api/websocket") {
        val subscribed = ConcurrentHashMap<Int, Watcher>()
        var subscribing: Job? = null
        try {
            for (frame in incoming) {
                if (frame !is Frame.Text) continue
                val message = Json.parseToJsonElement(frame.readText()).jsonObject
                when (message["type"]?.jsonPrimitive?.content) {
                    "auth_required" -> send(Frame.Text(buildJsonObject {
                        put("type", "auth")
                        put("access_token", token)
                    }.toString()))
                    "auth_ok" -> subscribing = launch {
                        var id = 0
                        watchers.collect { all ->
                            for (watcher in all - subscribed.values.toSet()) {
                                subscribed[++id] = watcher
                                send(Frame.Text(buildJsonObject {
                                    put("id", id)
                                    put("type", "subscribe_trigger")
                                    put("trigger", watcher.trigger)
                                }.toString()))
                                watcher.events.trySend(null)
                            }
                        }
                    }
                    "auth_invalid" -> break
                    "event" -> {
                        val fired = message["event"]?.jsonObject?.get("variables")?.jsonObject?.get("trigger")?.jsonObject
                        if (fired != null) subscribed[message["id"]?.jsonPrimitive?.intOrNull]?.events?.trySend(fired)
                    }
                }
            }
        } finally {
            // It never ends by itself, and the connection can't close while it runs.
            subscribing?.cancel()
        }
    }

    private companion object {
        const val TAG = "Dot"
    }
}
