package app.alamos.agent.domain.turn

internal object TurnScript {
    enum class Result { SHOW, DONE, UNKNOWN }

    const val TURN_ID = -1L
    const val COMMAND = "turn"
    const val TURN_OPEN = "A turn is open"

    private const val LISTENING = "listening"
    private const val TRANSCRIBING = "transcribing"
    private const val FINAL = "final"
    private const val NO_SPEECH = "no-speech"
    private const val FAILED = "failed"

    fun run(words: List<String>, openChat: Boolean, compact: Boolean = false, level: (Float) -> Unit): Result {
        val rest = words.drop(1)
        when (words.firstOrNull()) {
            LISTENING -> {
                val asked = if (rest.isEmpty()) 0f else rest[0].toFloatOrNull()?.takeIf { it.isFinite() }
                asked ?: return Result.UNKNOWN
                TurnDisplay.listening(TURN_ID, openChat, compact)
                level(asked.coerceIn(0f, 1f))
                return Result.SHOW
            }
            TRANSCRIBING -> TurnDisplay.step(TURN_ID, TurnStep.TRANSCRIBING, "")
            FINAL -> TurnDisplay.step(TURN_ID, TurnStep.FINAL, rest.joinToString(" "))
            NO_SPEECH -> TurnDisplay.step(TURN_ID, TurnStep.NO_SPEECH, "")
            FAILED -> TurnDisplay.step(TURN_ID, TurnStep.FAILED, "")
            else -> return Result.UNKNOWN
        }
        return Result.DONE
    }
}
