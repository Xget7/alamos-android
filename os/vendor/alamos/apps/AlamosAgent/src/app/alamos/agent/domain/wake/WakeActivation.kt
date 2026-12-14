package app.alamos.agent.domain.wake

class VoiceTouch(val mode: Mode) {
    enum class Mode { CHAT, DICTATE, COMMAND }
}

class WakeActivation(
    val sampleIndex: Long,
    val detectedAtNanos: Long,
    val captureToDetectionNanos: Long,
    val request: VoiceTouch? = null,
) {
    val touched: Boolean get() = sampleIndex == TOUCH

    companion object {
        const val TOUCH = -1L

        fun touch(atNanos: Long, request: VoiceTouch = VoiceTouch(VoiceTouch.Mode.CHAT)) =
            WakeActivation(TOUCH, atNanos, TOUCH, request)
    }
}
