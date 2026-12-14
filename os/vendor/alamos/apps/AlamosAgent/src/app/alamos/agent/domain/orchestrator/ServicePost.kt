package app.alamos.agent.domain.orchestrator

import app.alamos.agent.domain.planner.read.Planning

internal sealed interface ServiceResponse {
    data class Answer(val body: Map<*, *>) : ServiceResponse

    data class Failed(val cause: String) : ServiceResponse
}

internal enum class ServiceEndpoint(val path: String) {
    VERIFY("/verify"),
    EXECUTE_STEP("/execute-step"),
    REPAIR_STEP("/repair-step"),
    CHECK("/check"),
    TURN("/turn"),
}

internal fun interface ServicePost {
    fun post(endpoint: ServiceEndpoint, body: Map<String, Any?>, done: (ServiceResponse) -> Unit): Planning
}
