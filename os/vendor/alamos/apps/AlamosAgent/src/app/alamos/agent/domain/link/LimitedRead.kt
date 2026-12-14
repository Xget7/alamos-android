package app.alamos.agent.domain.link

import java.io.ByteArrayOutputStream
import java.io.InputStream

object LimitedRead {
    private const val CHUNK = 8 * 1024

    fun read(stream: InputStream, limit: Int): ByteArray? {
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(CHUNK)
        while (true) {
            val count = stream.read(chunk)
            if (count < 0) return out.toByteArray()
            if (out.size() + count > limit) return null
            out.write(chunk, 0, count)
        }
    }
}
