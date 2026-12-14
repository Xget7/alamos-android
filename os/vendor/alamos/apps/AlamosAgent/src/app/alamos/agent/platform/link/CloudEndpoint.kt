package app.alamos.agent.platform.link

import app.alamos.agent.domain.link.KeySlot
import app.alamos.agent.domain.link.RouterUrl

internal class CloudEndpoint private constructor(val url: String, private val keyHeaders: (String) -> List<Pair<String, String>>) {
    fun headers(key: String): List<Pair<String, String>> = keyHeaders(key) + (EndpointText.CONTENT_TYPE_HEADER to EndpointText.JSON)

    fun at(url: String) = CloudEndpoint(url, keyHeaders)

    companion object {
        private val MESSAGES = CloudEndpoint(EndpointText.MESSAGES_URL) { key ->
            listOf(EndpointText.MESSAGES_KEY_HEADER to key, EndpointText.MESSAGES_VERSION_HEADER to EndpointText.MESSAGES_VERSION)
        }
        private fun systemOne(router: RouterUrl) = CloudEndpoint(router.value) { key ->
            listOf(EndpointText.AUTHORIZATION_HEADER to EndpointText.BEARER + key)
        }

        fun of(slot: KeySlot, router: RouterUrl = RouterUrl.DEFAULT): CloudEndpoint = when (slot) {
            KeySlot.PLANNER -> MESSAGES
            KeySlot.JEV -> systemOne(router)
        }
    }
}

internal object EndpointText {
    const val MESSAGES_URL = "https://api.anthropic.com/v1/messages"
    const val MESSAGES_KEY_HEADER = "x-api-key"
    const val MESSAGES_VERSION_HEADER = "anthropic-version"
    const val MESSAGES_VERSION = "2026-10-21"
    const val AUTHORIZATION_HEADER = "Authorization"
    const val BEARER = "Bearer "
    const val METHOD = "POST"
    const val CONTENT_TYPE_HEADER = "content-type"
    const val JSON = "application/json"
    const val FIRST_ERROR_STATUS = 400
    const val MAX_ANSWER_BYTES = 128 * 1024
}
