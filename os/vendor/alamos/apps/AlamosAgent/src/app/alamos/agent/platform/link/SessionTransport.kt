package app.alamos.agent.platform.link

import app.alamos.agent.domain.json.JsonText
import app.alamos.agent.domain.link.LimitedRead
import app.alamos.agent.domain.link.ServiceOrigin
import java.io.IOException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URL
import java.security.GeneralSecurityException
import java.security.KeyPair

internal class PreparedPost(
    val body: ByteArray,
    val headers: Map<String, String>,
    val response: (HttpURLConnection) -> BodyReader,
)

internal interface BodyReader {
    fun single(bytes: ByteArray): ByteArray
    fun event(text: String, index: Long): String
}

internal fun interface RequestTransport {
    fun prepare(origin: ServiceOrigin, path: String, bytes: ByteArray): PreparedPost
}

internal class SessionTransport(
    private val identity: () -> KeyPair,
    private val nextSequence: () -> Long,
) : RequestTransport {
    private var session: ByteArray? = null
    private var uses = 0

    override fun prepare(origin: ServiceOrigin, path: String, bytes: ByteArray): PreparedPost = checked {
        val recipient = synchronized(this) {
            if (session == null || uses >= REQUESTS_PER_SESSION) {
                session = handshake(origin)
                uses = 0
            }
            uses++
            checkNotNull(session)
        }
        val sealed = SessionEnvelope.seal(origin, recipient, identity(), nextSequence(), path, bytes)
        PreparedPost(sealed.body, sealed.headers + (CONTENT_TYPE to SessionEnvelope.MEDIA)) { connection ->
            val nonce = connection.getHeaderField(SessionEnvelope.ENC)
            if (nonce == null) {
                if (connection.responseCode == HttpURLConnection.HTTP_UNAUTHORIZED) synchronized(this) {
                    if (session === recipient) session = null
                }
                throw IOException("Missing authenticated response")
            }
            val cipher = checked { sealed.answer(connection.responseCode, nonce) }
            object : BodyReader {
                override fun single(bytes: ByteArray) = checked { cipher.open(bytes) }
                override fun event(text: String, index: Long) = checked {
                    cipher.open(SessionEnvelope.decode(text), index).toString(Charsets.UTF_8)
                }
            }
        }
    }

    private fun handshake(origin: ServiceOrigin): ByteArray {
        val request = SessionEnvelope.seal(origin, SessionEnvelope.decode(origin.serviceKey), identity(),
            nextSequence(), SessionEnvelope.SESSION, ByteArray(0))
        val url = URL(origin.value + SessionEnvelope.SESSION)
        val connection = url.openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.connectTimeout = HANDSHAKE_TIMEOUT
            connection.readTimeout = HANDSHAKE_TIMEOUT
            connection.requestMethod = "POST"
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.doOutput = true
            connection.setRequestProperty(CONTENT_TYPE, SessionEnvelope.MEDIA)
            request.headers.forEach(connection::setRequestProperty)
            connection.setFixedLengthStreamingMode(request.body.size)
            connection.outputStream.use { it.write(request.body) }
            if (connection.responseCode != HttpURLConnection.HTTP_OK) throw IOException("Session refused")
            val nonce = connection.getHeaderField(SessionEnvelope.ENC) ?: throw IOException("Missing session response nonce")
            val bytes = connection.inputStream.use { LimitedRead.read(it, MAX_HANDSHAKE) } ?: throw IOException("Session response too large")
            val plain = request.answer(connection.responseCode, nonce).open(bytes)
            val fields = JsonText.read(plain.toString(Charsets.UTF_8)) as? Map<*, *>
            val value = fields?.get(SessionEnvelope.SESSION_KEY) as? String ?: throw IOException("Missing session key")
            return SessionEnvelope.decode(value).also { require(it.size == 32) }
        } finally {
            connection.disconnect()
        }
    }

    private inline fun <T> checked(block: () -> T): T = try {
        block()
    } catch (error: GeneralSecurityException) {
        throw IOException("Session authentication failed", error)
    } catch (error: IllegalArgumentException) {
        throw IOException("Invalid session encoding", error)
    } catch (error: java.security.ProviderException) {
        throw IOException("Session key unavailable", error)
    }

    private companion object {
        const val HANDSHAKE_TIMEOUT = 5000
        const val MAX_HANDSHAKE = 1024
        const val REQUESTS_PER_SESSION = 256
        const val CONTENT_TYPE = "Content-Type"
    }
}
