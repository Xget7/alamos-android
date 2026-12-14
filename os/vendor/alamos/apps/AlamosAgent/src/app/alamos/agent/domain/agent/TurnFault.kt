package app.alamos.agent.domain.agent

internal enum class TurnFault {
    CLOSE_WITHOUT_DONE,
    UNREADABLE_EVENT,
    FOREIGN_EVENT,
    EVENT_AFTER_FINISH,
    REPEATED_CALL,
    ROUND_WITHOUT_FINISH,
    FINISH_AGAINST_CALLS,
}
