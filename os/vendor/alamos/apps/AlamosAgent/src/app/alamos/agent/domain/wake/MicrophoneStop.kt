package app.alamos.agent.domain.wake

class MicrophoneStop(
    val reason: String,
    val retryable: Boolean,
    val heardSound: Boolean,
    val audioSession: Int,
)
