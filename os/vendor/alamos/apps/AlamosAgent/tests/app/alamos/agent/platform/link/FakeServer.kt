package app.alamos.agent.platform.link

import com.sun.net.httpserver.HttpServer
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentLinkedQueue

internal class Received(val method: String, val path: String, val headers: Map<String, String>, val body: String)

internal class FakeServer(private val status: Int, private val answer: String) : AutoCloseable {
    val received = ConcurrentLinkedQueue<Received>()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/") { exchange ->
            val body = exchange.requestBody.use { String(it.readBytes(), Charsets.UTF_8) }
            val headers = exchange.requestHeaders.entries.associate { (name, values) -> name.lowercase() to values.joinToString(",") }
            received += Received(exchange.requestMethod, exchange.requestURI.path, headers, body)
            val bytes = answer.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        start()
    }

    fun url(path: String) = "http://" + server.address.hostString + ':' + server.address.port + path

    override fun close() = server.stop(0)
}
