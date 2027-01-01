package dev.mrrosoff.tv.dot.homeassistant

import android.content.Context
import dev.mrrosoff.tv.dot.R
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.timeout
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.client.request.bearerAuth
import io.ktor.client.request.get
import io.ktor.client.request.post
import io.ktor.client.request.setBody
import io.ktor.client.statement.bodyAsText
import io.ktor.client.statement.readBytes
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.isSuccess
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import java.net.URL
import kotlin.time.Duration.Companion.seconds

/**
 * The household's Home Assistant, from ha_url and ha_token in the TV's personal.properties. One client for the
 * whole app, shared by the integrations: [Lights], [Laundry], [Printer],
 * [NowPlaying] and [SoundbarVolume].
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

    /**
     * A media player's entity_picture: usually a path on Home Assistant, sometimes a full URL on a music service's
     * server, which must never be sent the token.
     */
    suspend fun bytes(path: String): ByteArray? = runCatching {
        val address = if (path.startsWith("http")) path else "$url$path"
        val home = url // inside the request, url is the request's own
        val response = client.get(address) {
            if (sameServer(address, home)) bearerAuth(token)
            timeout { requestTimeoutMillis = IMAGE_TIMEOUT_MS }
        }
        if (response.status.isSuccess()) response.readBytes() else null
    }.getOrNull()

    suspend fun service(domain: String, name: String, body: JsonObject, timeoutMs: Long = TIMEOUT_MS): Boolean = runCatching {
        client.post("$url/api/services/$domain/$name") {
            bearerAuth(token)
            contentType(ContentType.Application.Json)
            setBody(body.toString())
            timeout { requestTimeoutMillis = timeoutMs }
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

    private val subscriptions by lazy { Subscriptions({ client }, url, token) }

    /** See [Subscriptions.watch]. */
    suspend fun watch(trigger: JsonObject, connected: suspend () -> Unit, onFire: suspend (JsonObject) -> Unit) =
        subscriptions.watch(trigger, connected, onFire)

    companion object {
        private const val TIMEOUT_MS = 1500L
        private const val IMAGE_TIMEOUT_MS = 5000L
        @Volatile private var shared: HomeAssistant? = null

        fun get(context: Context): HomeAssistant =
            shared ?: synchronized(this) { shared ?: HomeAssistant(context.applicationContext).also { shared = it } }

        /** Whether [a] and [b] are on the same scheme, host and port. */
        internal fun sameServer(a: String, b: String): Boolean = runCatching {
            val (x, y) = URL(a) to URL(b)
            fun port(u: URL) = if (u.port == -1) u.defaultPort else u.port
            x.protocol.equals(y.protocol, ignoreCase = true) && x.host.equals(y.host, ignoreCase = true) && port(x) == port(y)
        }.getOrDefault(false)
    }
}
