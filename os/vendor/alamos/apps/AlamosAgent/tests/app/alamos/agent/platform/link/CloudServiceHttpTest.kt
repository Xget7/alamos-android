package app.alamos.agent.platform.link

import app.alamos.agent.domain.executor.ScreenDecisionRequest
import app.alamos.agent.domain.link.ServiceOrigin
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.ServiceScreenDecision
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.channels.ServerSocketChannel
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class CloudServiceHttpTest {
    private class HeldWorker : Executor {
        val held = ArrayDeque<Runnable>()
        override fun execute(command: Runnable) {
            held.addLast(command)
        }

        fun runAll() {
            while (true) (held.removeFirstOrNull() ?: return).run()
        }
    }

    private val request = ScreenDecisionRequest("id", "Match receipts", "Read rows", "mercury", "BACK", listOf("go_back"), "jpeg")

    @Test
    fun `a decision cancelled while its request is queued opens no connection and gives no answer`() {
        ServerSocketChannel.open().use { server ->
            server.bind(InetSocketAddress(InetAddress.getLoopbackAddress(), 0))
            server.configureBlocking(false)
            val origin = ServiceOrigin.parse("{\"origin\":\"http://127.0.0.1:${server.socket().localPort}\",\"device\":\"dev_000000000001\",\"serviceKey\":\"AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA\",\"token\":\"${"ab".repeat(32)}\"}")
            val worker = HeldWorker()
            val http = CloudServiceHttp(worker, origin, ServiceMessages { it.name }, plainTransport)
            val answers = mutableListOf<String?>()

            val call = ServiceScreenDecision(http) { true }.choose(request, answers::add)
            assertEquals(1, worker.held.size)
            call.cancel()
            worker.runAll()

            assertNull(server.accept())
            assertEquals(emptyList(), answers)
        }
    }
}

internal val plainTransport = RequestTransport { origin, _, bytes ->
    PreparedPost(bytes, mapOf("Content-Type" to "application/json", "Authorization" to "Bearer ${origin.token}")) {
        object : BodyReader {
            override fun single(bytes: ByteArray) = bytes
            override fun event(text: String, index: Long) = text
        }
    }
}
