package dev.mrrosoff.tv.dot.homeassistant

import android.content.Context
import dev.mrrosoff.tv.dot.R
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.plugins.websocket.webSocket
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeSource

/**
 * The household's Home Assistant, from ha_url and ha_token in the TV's personal.properties. One client for the
 * whole app, shared by the integrations: [Lights], [Laundry], [Printer] and [NowPlaying].
 */
class HomeAssistant private constructor(context: Context) {

    private val url = context.getString(R.string.ha_url).trim().trimEnd('/')
    private val token = context.getString(R.string.ha_token).trim()
    val enabled = url.isNotEmpty() && token.isNotEmpty()

    private val client by lazy {
        HttpClient(CIO) {
            install(HttpTimeout) { connectTimeoutMillis = TIMEOUT_MS }
            install(WebSockets) { pingInterval = 30.seconds.inWholeMilliseconds }
        }
    }

    suspend fun state(entity: String): JsonObject? = runCatching {
        val response = client.get("$url/api/states/$entity") {
            bearerAuth(token)
            timeout { requestTimeoutMillis = TIMEOUT_MS }
        }
        if (!response.status.isSuccess()) return null
        Json.parseToJsonElement(response.bodyAsText()).jsonObject
    }.getOrNull()

    /** A file Home Assistant serves, such as a media player's entity_picture (a path on Home Assistant). */
    suspend fun bytes(path: String): ByteArray? = runCatching {
        val response = client.get(if (path.startsWith("http")) path else "$url$path") {
            bearerAuth(token)
            timeout { requestTimeoutMillis = IMAGE_TIMEOUT_MS }
        }
        if (response.status.isSuccess()) response.readBytes() else null
    }.getOrNull()

    suspend fun service(domain: String, name: String, body: JsonObject): Boolean = runCatching {
        client.post("$url/api/services/$domain/$name") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            timeout { requestTimeoutMillis = TIMEOUT_MS }
        }.status.isSuccess()
    }.getOrDefault(false)

    /** Renders a Jinja template on Home Assistant. */
    suspend fun template(template: String): String? = runCatching {
        val response = client.post("$url/api/template") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(buildJsonObject { put("template", template) }.toString())
            timeout { requestTimeoutMillis = TIMEOUT_MS }
        }
        if (response.status.isSuccess()) response.bodyAsText() else null
    }.getOrNull()

    /**
     * Keeps [trigger] subscribed for as long as the caller runs, reconnecting with backoff. [connected] runs before
     * each subscription, so the caller can catch up on what it missed while disconnected.
     */
    suspend fun watch(trigger: JsonObject, connected: suspend () -> Unit, onFire: suspend (JsonObject) -> Unit) {
        var wait = 5.seconds
        while (currentCoroutineContext().isActive) {
            val since = TimeSource.Monotonic.markNow()
            connected()
            subscribe(trigger, onFire)
            if (since.elapsedNow() > 1.minutes) wait = 5.seconds
            delay(wait)
            wait = (wait * 2).coerceAtMost(2.minutes)
        }
    }

    /** Runs [onFire] with the trigger's variables each time [trigger] fires; returns when the connection drops. */
    suspend fun subscribe(trigger: JsonObject, onFire: suspend (JsonObject) -> Unit) {
        runCatching {
            client.webSocket(url.replaceFirst("http", "ws") + "/api/websocket") {
                for (frame in incoming) {
                    if (frame !is Frame.Text) continue
                    val message = Json.parseToJsonElement(frame.readText()).jsonObject
                    when (message["type"]?.jsonPrimitive?.content) {
                        "auth_required" -> send(Frame.Text(buildJsonObject {
                            put("type", "auth")
                            put("access_token", token)
                        }.toString()))
                        "auth_ok" -> send(Frame.Text(buildJsonObject {
                            put("id", 1)
                            put("type", "subscribe_trigger")
                            put("trigger", trigger)
                        }.toString()))
                        "auth_invalid" -> return@webSocket
                        "event" -> message["event"]?.jsonObject?.get("variables")?.jsonObject?.get("trigger")?.jsonObject
                            ?.let { onFire(it) }
                    }
                }
            }
        }
    }

    companion object {
        private const val TIMEOUT_MS = 1500L
        private const val IMAGE_TIMEOUT_MS = 5000L
        @Volatile private var shared: HomeAssistant? = null

        fun get(context: Context): HomeAssistant =
            shared ?: synchronized(this) { shared ?: HomeAssistant(context.applicationContext).also { shared = it } }
    }
}
