package dev.mrrosoff.tv.dot.homeassistant

import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.websocket.WebSockets
import io.ktor.server.application.install
import io.ktor.server.engine.embeddedServer
import io.ktor.server.routing.routing
import io.ktor.server.websocket.webSocket
import io.ktor.websocket.Frame
import io.ktor.websocket.readText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import io.ktor.server.cio.CIO as ServerCIO
import io.ktor.server.websocket.WebSockets as ServerWebSockets

class HomeAssistantTest {

    @Test fun onlyHomeAssistantGetsTheToken() {
        val home = "http://192.168.1.20:8123"
        assertTrue(HomeAssistant.sameServer("$home/api/media_player_proxy/x", home))
        assertTrue(HomeAssistant.sameServer("https://ha.example/x", "https://ha.example:443"))
        assertFalse(HomeAssistant.sameServer("https://i.scdn.co/image/x", home))
        assertFalse(HomeAssistant.sameServer("http://192.168.1.20:8123@evil.example/x", home))
        assertFalse(HomeAssistant.sameServer("http://192.168.1.20:81230/x", home))
        assertFalse(HomeAssistant.sameServer("http://192.168.1.20/x", home))
    }

    /** Fires each subscription once, with the entity it asked for; the first connection then drops. */
    @Test fun watchersShareAConnectionThatComesBack() = runBlocking {
        val connections = AtomicInteger()
        val server = embeddedServer(ServerCIO, port = 0, host = "127.0.0.1") {
            install(ServerWebSockets)
            routing {
                webSocket("/api/websocket") {
                    val nth = connections.incrementAndGet()
                    var subscribed = 0
                    send(Frame.Text("""{"type":"auth_required"}"""))
                    for (frame in incoming) {
                        val m = Json.parseToJsonElement((frame as Frame.Text).readText()).jsonObject
                        if (m["type"]!!.jsonPrimitive.content == "auth") {
                            assertEquals("secret", m["access_token"]!!.jsonPrimitive.content)
                            send(Frame.Text("""{"type":"auth_ok"}"""))
                            continue
                        }
                        send(Frame.Text("""{"id":${m["id"]},"type":"event","event":{"variables":{"trigger":${m["trigger"]}}}}"""))
                        if (++subscribed == 2 && nth == 1) break
                    }
                }
            }
        }.start()
        val port = server.resolvedConnectors().first().port
        val client = HttpClient(CIO) { install(WebSockets) }
        val seen = Channel<String>(Channel.UNLIMITED)
        val subscriptions = Subscriptions({ client }, "http://127.0.0.1:$port", "secret", 50.milliseconds)
        fun entity(name: String): JsonObject = buildJsonObject { put("entity_id", name) }
        val jobs = listOf("a", "b").map { name ->
            launch(Dispatchers.Default) {
                subscriptions.watch(entity(name), connected = { seen.send("$name connected") }) {
                    seen.send("$name fired ${it["entity_id"]!!.jsonPrimitive.content}")
                    error("a bad update must not end the subscription")
                }
            }
        }
        try {
            val got = withTimeout(10_000) { List(8) { seen.receive() } }
            val each = listOf("a connected", "a fired a", "b connected", "b fired b")
            assertEquals((each + each).sorted(), got.sorted())
            assertEquals(2, connections.get())

            // Joining an open connection subscribes on it.
            val late = launch(Dispatchers.Default) {
                subscriptions.watch(entity("c"), connected = {}) { seen.send("c fired") }
            }
            assertEquals("c fired", withTimeout(5_000) { seen.receive() })
            assertEquals(2, connections.get())
            late.cancelAndJoin()
        } finally {
            jobs.forEach { it.cancelAndJoin() }
            client.close()
            server.stop(0, 0)
        }
    }
}
