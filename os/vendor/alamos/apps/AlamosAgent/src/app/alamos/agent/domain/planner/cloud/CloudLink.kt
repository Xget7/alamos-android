package app.alamos.agent.domain.planner.cloud

import app.alamos.agent.domain.link.KeySlot

internal enum class LinkFailure { NO_KEY, NETWORK, TOO_LARGE, BUSY }

internal sealed interface LinkReply {
    data class Answered(val status: Int, val body: String) : LinkReply

    data class Failed(val failure: LinkFailure) : LinkReply
}

internal fun interface LinkCall {
    fun cancel()
}

internal fun interface CloudLink {
    fun send(key: KeySlot, body: String, done: (LinkReply) -> Unit): LinkCall
}
