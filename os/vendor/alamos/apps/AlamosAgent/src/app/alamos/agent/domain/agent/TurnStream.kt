package app.alamos.agent.domain.agent

import app.alamos.agent.domain.planner.read.Planning

internal sealed interface StreamSignal {
    data class Data(val text: String) : StreamSignal

    data object Closed : StreamSignal

    data class Failed(val cause: String) : StreamSignal
}

internal fun interface TurnStreamPost {
    fun stream(body: Map<String, Any?>, signal: (StreamSignal) -> Unit): Planning
}
