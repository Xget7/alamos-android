package app.alamos.task

enum class AlamosVoice { NONE, HEARING, THINKING }

internal enum class SearchMode { READY, TEXT, LISTENING, PROCESSING }

internal fun searchMode(voice: AlamosVoice, text: CharSequence): SearchMode = when (voice) {
    AlamosVoice.HEARING -> SearchMode.LISTENING
    AlamosVoice.THINKING -> SearchMode.PROCESSING
    AlamosVoice.NONE -> if (text.isBlank()) SearchMode.READY else SearchMode.TEXT
}

enum class VoiceNotice { NOT_HEARD, NO_MICROPHONE }

fun answers(shown: List<Message>?, next: List<Message>): Boolean = shown != next && next.lastOrNull()?.fromUser == false
