package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.PairingStore
import app.alamos.agent.domain.link.SecretBox
import app.alamos.agent.domain.orchestrator.ServiceEndpoint
import app.alamos.agent.domain.orchestrator.ServiceMessages
import app.alamos.agent.domain.orchestrator.ServiceResponse
import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executor
import kotlin.test.Test
import kotlin.test.assertEquals

class UnpairedLinkTest {
    private object NoBox : SecretBox {
        override fun seal(plain: ByteArray): ByteArray? = null

        override fun open(sealed: ByteArray): ByteArray? = null
    }

    @Test
    fun `a phone with no pairing sends no request to an app that listens on the loopback port`() {
        val heard = ConcurrentLinkedQueue<String>()
        val listener = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
            createContext("/") { exchange ->
                heard += exchange.requestURI.path + " " + exchange.requestHeaders.containsKey("Authorization")
                exchange.sendResponseHeaders(200, -1)
                exchange.close()
            }
            start()
        }
        val directory = Files.createTempDirectory("alamos-unpaired").toFile()
        try {
            val origin = PairingStore(directory.resolve("alamos-backend.json"), directory.resolve("alamos-backend.sealed"), NoBox).load()
            val answers = mutableListOf<ServiceResponse>()
            CloudServiceHttp(Executor { it.run() }, origin, ServiceMessages { it.name }, plainTransport)
                .post(ServiceEndpoint.CHECK, mapOf("requestId" to "TURN:1")) { answers += it }

            assertEquals(emptyList(), heard.toList())
            assertEquals(listOf<ServiceResponse>(ServiceResponse.Failed("NOT_PAIRED")), answers)
        } finally {
            listener.stop(0)
            directory.deleteRecursively()
        }
    }
}
