package app.alamos.agent.domain.turn

import app.alamos.agent.domain.wake.WakePhrase

internal data class SpokenCommand(val text: String, val afterWakePhrase: Boolean) {
    val step: TurnStep get() = if (text.isEmpty()) TurnStep.NO_SPEECH else TurnStep.FINAL
}

internal fun spokenCommand(transcript: String, wakePhrase: WakePhrase?): SpokenCommand {
    val afterWakePhrase = wakePhrase?.commandAfter(transcript)
    val text = afterWakePhrase ?: transcript.trim()
    return SpokenCommand(text.takeIf { it.any(Char::isLetterOrDigit) }.orEmpty(), afterWakePhrase != null)
}
