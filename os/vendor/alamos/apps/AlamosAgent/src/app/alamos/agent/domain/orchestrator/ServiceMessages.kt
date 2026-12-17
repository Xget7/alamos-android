package app.alamos.agent.domain.orchestrator

internal enum class ServiceMessage {
    FINAL_SCREEN_MISSING,
    FINAL_SCREEN_TOO_LARGE,
    RESULT_UNCHECKED,
    BAD_CHECK_RESPONSE,
    BUSY,
    TIMEOUT,
    UNREACHABLE,
    REQUEST_TOO_LARGE,
    NOT_PAIRED,
    MISSING_KEY,
    USAGE_LIMIT,
    REFUSED,
    TRUNCATED,
    BAD_PLAN,
    SERVICE_ERROR,
    BAD_RESPONSE,
    STREAM_CUT,
    ROUND_LIMIT,
    CONTEXT_FAILED,
}

internal fun interface ServiceMessages {
    fun text(message: ServiceMessage): String
}
