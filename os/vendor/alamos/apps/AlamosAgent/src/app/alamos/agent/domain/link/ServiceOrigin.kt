package app.alamos.agent.domain.link

import app.alamos.agent.domain.json.JsonError
import app.alamos.agent.domain.json.JsonText
import java.net.URI
import java.net.URISyntaxException

internal class ServiceOrigin private constructor(val value: String, val token: String, val device: String, val serviceKey: String) {
    companion object {
        const val MAX_PAIRING_BYTES = 4_096
        private const val ORIGIN = "origin"
        private const val TOKEN = "token"
        private const val HTTP = "http"
        private const val HTTPS = "https"
        private const val LOOPBACK_HOST = "127.0.0.1"
        private val bearer = Regex("[a-fA-F0-9]{64}")

        fun parse(text: String): ServiceOrigin? {
            val json = try { JsonText.read(text) as? Map<*, *> } catch (_: JsonError) { null }
            if (json?.keys != setOf(ORIGIN, TOKEN, "device", "serviceKey")) return null
            val uri = origin(json[ORIGIN] as? String ?: return null) ?: return null
            val token = json[TOKEN] as? String ?: return null
            if (!(uri.scheme == HTTPS || isLoopback(uri)) || !bearer.matches(token)) return null
            val device = json["device"] as? String ?: return null
            val key = json["serviceKey"] as? String ?: return null
            if (!Regex("dev_[a-f0-9]{12}").matches(device) || !Regex("[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]").matches(key)) return null
            return ServiceOrigin(uri.toASCIIString().trimEnd('/'), token, device, key)
        }

        private fun isLoopback(uri: URI) = uri.scheme == HTTP && uri.host == LOOPBACK_HOST

        private fun origin(value: String): URI? {
            val uri = try { URI(value) } catch (_: URISyntaxException) { return null }
            if (uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null ||
                uri.rawFragment != null || uri.rawPath !in setOf("", "/") ||
                (uri.port != -1 && uri.port !in 1..65535)
            ) return null
            return uri
        }
    }
}
