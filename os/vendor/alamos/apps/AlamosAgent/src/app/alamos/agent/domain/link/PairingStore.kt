package app.alamos.agent.domain.link

import java.io.File
import java.io.IOException

internal interface SecretBox {
    fun seal(plain: ByteArray): ByteArray?

    fun open(sealed: ByteArray): ByteArray?
}

internal class PairingStore(
    private val pushed: File,
    private val sealed: File,
    private val box: SecretBox,
    private val events: (Event) -> Unit = {},
) {
    enum class Event { IMPORTED, REFUSED, NOT_SEALED, NOT_OPENED, NOT_READ }

    fun load(): ServiceOrigin? = try {
        if (pushed.exists()) import() else stored()
    } catch (_: IOException) {
        events(Event.NOT_READ)
        null
    }

    private fun import(): ServiceOrigin? {
        val bytes = try {
            pushed.inputStream().use { LimitedRead.read(it, ServiceOrigin.MAX_PAIRING_BYTES) }
        } finally {
            pushed.delete()
        }
        val origin = bytes?.let { ServiceOrigin.parse(it.toString(Charsets.UTF_8)) }
        if (bytes == null || origin == null) {
            bytes?.fill(0)
            sealed.delete()
            events(Event.REFUSED)
            return null
        }
        val closed = box.seal(bytes)
        bytes.fill(0)
        if (closed == null) {
            sealed.delete()
            events(Event.NOT_SEALED)
            return null
        }
        val partial = File(sealed.path + PARTIAL)
        partial.writeBytes(closed)
        if (!partial.renameTo(sealed)) {
            partial.delete()
            events(Event.NOT_SEALED)
            return null
        }
        events(Event.IMPORTED)
        return origin
    }

    private fun stored(): ServiceOrigin? {
        if (!sealed.exists()) return null
        val bytes = box.open(sealed.readBytes())
        if (bytes == null) {
            events(Event.NOT_OPENED)
            return null
        }
        val origin = ServiceOrigin.parse(bytes.toString(Charsets.UTF_8))
        bytes.fill(0)
        if (origin == null) events(Event.NOT_OPENED)
        return origin
    }

    private companion object {
        const val PARTIAL = ".partial"
    }
}
