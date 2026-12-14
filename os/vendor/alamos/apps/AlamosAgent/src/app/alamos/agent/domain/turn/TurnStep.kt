package app.alamos.agent.domain.turn

internal enum class TurnStep {
    TRANSCRIBING,

    NO_SPEECH,

    FAILED,

    FINAL,
}
