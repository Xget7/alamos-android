package app.alamos.agent.platform.link

import app.alamos.agent.domain.agent.StreamSignal
import app.alamos.agent.domain.link.LinkFault
import app.alamos.agent.domain.link.ServiceOrigin
import app.alamos.agent.domain.orchestrator.ServiceEndpoint
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.ServiceResponse
import app.alamos.agent.domain.planner.read.Planning
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals

class CloudTurnStreamTest {
    private val direct = Executor { it.run() }

    private class StreamServer(
        private val status: Int,
        private val type: String,
        private val parts: List<String>,
    ) : AutoCloseable {
        val received = ConcurrentLinkedQueue<Received>()
        private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { exchange ->
                val body = exchange.requestBody.use { String(it.readBytes(), Charsets.UTF_8) }
                val headers = exchange.requestHeaders.entries.associate { (name, values) -> name.lowercase() to values.joinToString(",") }
                received += Received(exchange.requestMethod, exchange.requestURI.path, headers, body)
                exchange.responseHeaders.add("Content-Type", type)
                exchange.sendResponseHeaders(status, 0)
                exchange.responseBody.use { out ->
                    for (part in parts) {
                        out.write(part.toByteArray(Charsets.UTF_8))
                        out.flush()
                    }
                }
            }
            start()
        }

        val origin get() = ServiceOrigin.parse("{\"origin\":\"http://127.0.0.1:${server.address.port}\",\"device\":\"dev_000000000001\",\"serviceKey\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\",\"token\":\"$TOKEN\"}")

        override fun close() = server.stop(0)
    }

    private val faults = mutableListOf<LinkFault>()

    private fun http(origin: ServiceOrigin?, worker: Executor = direct) =
        CloudServiceHttp(worker, origin, ServiceMessages { it.name }, plainTransport) { faults += it }

    private val events = listOf(
        "data: {\"id\":\"TURN:1\",\"object\":\"chat.completion.chunk\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Let \"}}]}\n\n",
        ": comment\n\ndata: {\"id\":\"TURN:1\",\"object\":\"chat.completion.chunk\",",
        "\"choices\":[{\"index\":0,\"delta\":{\"content\":\"me\"},\"finish_reason\":\"stop\"}]}\r\n\r\n",
        "data: [DONE]\n\n",
    )

    @Test
    fun `a stalled turn ends once even when its worker starts after the deadline`() {
        val work = ConcurrentLinkedQueue<Runnable>()
        val signals = java.util.concurrent.LinkedBlockingQueue<StreamSignal>()
        http(null, Executor { work.add(it) }).stream(emptyMap()) { signals.add(it) }
        assertEquals(StreamSignal.Failed("TIMEOUT"), signals.poll(35, java.util.concurrent.TimeUnit.SECONDS))
        work.remove().run()
        assertEquals(null, signals.poll())
    }

    @Test
    fun `the turn posts JSON to the turn path, asks for an event stream and delivers each event in order, then the close`() {
        StreamServer(200, "text/event-stream; charset=utf-8", events).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(mapOf("requestId" to "TURN:1", "stream" to true)) { signals += it }

            val call = server.received.single()
            assertEquals("POST", call.method)
            assertEquals("/turn", call.path)
            assertEquals("text/event-stream", call.headers["accept"])
            assertEquals("application/json", call.headers["content-type"])
            assertEquals("Bearer $TOKEN", call.headers["authorization"])
            assertEquals("{\"requestId\":\"TURN:1\",\"stream\":true}", call.body)
            assertEquals(
                listOf(
                    StreamSignal.Data("{\"id\":\"TURN:1\",\"object\":\"chat.completion.chunk\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"Let \"}}]}"),
                    StreamSignal.Data("{\"id\":\"TURN:1\",\"object\":\"chat.completion.chunk\",\"choices\":[{\"index\":0,\"delta\":{\"content\":\"me\"},\"finish_reason\":\"stop\"}]}"),
                    StreamSignal.Data("[DONE]"),
                    StreamSignal.Closed,
                ),
                signals,
            )
        }
    }

    @Test
    fun `an early close delivers the complete events and then the close`() {
        StreamServer(200, "text/event-stream", listOf(events[0], "data: {\"id\":")).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(2, signals.size)
            assertEquals(StreamSignal.Closed, signals.last())
        }
    }

    @Test
    fun `an HTTP error before the stream keeps the error mapping of the service`() {
        StreamServer(503, "application/json", listOf("{\"error\":{\"code\":\"timeout\",\"message\":\"m\"}}")).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(listOf<StreamSignal>(StreamSignal.Failed("TIMEOUT")), signals)
        }
        StreamServer(500, "text/plain", listOf("not json")).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(listOf<StreamSignal>(StreamSignal.Failed("BAD_RESPONSE")), signals)
        }
    }

    @Test
    fun `a usage limit of the model account names itself in a turn and in a final check`() {
        val limited = "{\"error\":{\"code\":\"usage_limit\",\"message\":\"m\"}}"
        StreamServer(503, "application/json", listOf(limited)).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(listOf<StreamSignal>(StreamSignal.Failed("USAGE_LIMIT")), signals)

            val answers = mutableListOf<ServiceResponse>()
            http(server.origin).post(ServiceEndpoint.CHECK, emptyMap()) { answers += it }
            assertEquals(listOf<ServiceResponse>(ServiceResponse.Failed("USAGE_LIMIT")), answers)
            assertEquals(listOf("/turn", "/check").map { LinkFault(it, LinkFault.Kind.SERVICE_ERROR, 503, "code=usage_limit") }, faults)
        }
    }

    @Test
    fun `an HTTP error with no body is a bad answer and the fault names the status`() {
        StreamServer(408, "", emptyList()).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(listOf<StreamSignal>(StreamSignal.Failed("BAD_RESPONSE")), signals)
            assertEquals(listOf(LinkFault("/turn", LinkFault.Kind.ANSWER_NOT_JSON, 408, "bytes=0")), faults)
            assertEquals("/turn ANSWER_NOT_JSON status=408 bytes=0", faults.single().line())
        }
    }

    @Test
    fun `each failed stream names its fault, and a good stream and a cancelled stream name none`() {
        StreamServer(503, "application/json", listOf("{\"error\":{\"code\":\"timeout\",\"message\":\"m\"}}")).use { server ->
            http(server.origin).stream(emptyMap()) {}
        }
        StreamServer(200, "application/json", listOf("{}")).use { server ->
            http(server.origin).stream(emptyMap()) {}
        }
        val closed = StreamServer(200, "text/event-stream", events).apply { close() }
        http(closed.origin).stream(emptyMap()) {}
        assertEquals(
            listOf(
                LinkFault("/turn", LinkFault.Kind.SERVICE_ERROR, 503, "code=timeout"),
                LinkFault("/turn", LinkFault.Kind.ANSWER_NOT_EVENT_STREAM, 200, "application/json"),
            ),
            faults.take(2),
        )
        assertEquals(LinkFault.Kind.UNREACHABLE, faults[2].kind)
        assertEquals(3, faults.size)
        faults.clear()
        StreamServer(200, "text/event-stream; charset=utf-8", events).use { server ->
            http(server.origin).stream(emptyMap()) {}
        }
        assertEquals(emptyList(), faults)
    }

    @Test
    fun `a success answer that is not an event stream is a bad answer`() {
        StreamServer(200, "application/json", listOf("{\"object\":\"chat.completion\"}")).use { server ->
            val signals = mutableListOf<StreamSignal>()
            http(server.origin).stream(emptyMap()) { signals += it }
            assertEquals(listOf<StreamSignal>(StreamSignal.Failed("BAD_RESPONSE")), signals)
        }
    }

    @Test
    fun `cancel during the stream closes the connection and delivers no event and no close after it`() {
        StreamServer(200, "text/event-stream", events).use { server ->
            val signals = mutableListOf<StreamSignal>()
            val held = ArrayDeque<Runnable>()
            lateinit var call: Planning
            call = http(server.origin) { held.addLast(it) }.stream(emptyMap()) { signal ->
                signals += signal
                call.cancel()
            }
            held.removeFirst().run()
            assertEquals(1, signals.size)
            assertEquals(true, (signals.single() as StreamSignal.Data).text.contains("Let "))
        }
    }

    @Test
    fun `cancel before the worker runs opens no connection and delivers nothing`() {
        StreamServer(200, "text/event-stream", events).use { server ->
            val signals = mutableListOf<StreamSignal>()
            val held = ArrayDeque<Runnable>()
            val call = http(server.origin) { held.addLast(it) }.stream(emptyMap()) { signals += it }
            call.cancel()
            held.removeFirst().run()
            assertEquals(emptyList(), signals)
            assertEquals(0, server.received.size)
        }
    }

    @Test
    fun `no address is a failure with no connection`() {
        val signals = mutableListOf<StreamSignal>()
        http(null).stream(emptyMap()) { signals += it }
        assertEquals(listOf<StreamSignal>(StreamSignal.Failed("NOT_PAIRED")), signals)
    }

    private companion object {
        val TOKEN = "ab".repeat(32)
    }
}
