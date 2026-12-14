package app.alamos.agent.domain.link

import java.net.URI
import java.net.URISyntaxException

internal class RouterUrl private constructor(val value: String) {
    companion object {
        private const val DEFAULT_URL = "https://api.typesafe.ai/v1/systemone"
        private const val HTTPS = "https"
        private const val MAX_CHARS = 2_000
        private val PORTS = 1..65535

        val DEFAULT = RouterUrl(DEFAULT_URL)

        fun load(value: String?): RouterUrl? {
            if (value == null) return DEFAULT
            if (value.length > MAX_CHARS) return null
            val uri = try { URI(value) } catch (_: URISyntaxException) { return null }
            if (uri.scheme != HTTPS || uri.host.isNullOrBlank() || uri.rawUserInfo != null || uri.rawQuery != null ||
                uri.rawFragment != null || (uri.port != -1 && uri.port !in PORTS)
            ) return null
            return RouterUrl(uri.toASCIIString())
        }
    }
}
