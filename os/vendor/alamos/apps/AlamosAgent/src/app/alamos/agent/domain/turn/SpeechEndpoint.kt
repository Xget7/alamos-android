package app.alamos.agent.domain.turn

internal class SpeechEndpoint(private val noSpeechSamples: Int) {
    private var liveSamples = 0
    private var completed = false
    private var speaking = false

    val spoke: Boolean get() = completed || speaking

    fun heard(sampleCount: Int, segmentCompleted: Boolean, speaking: Boolean): Boolean {
        liveSamples += sampleCount
        if (segmentCompleted) completed = true
        this.speaking = speaking
        if (speaking) return true
        return !completed && liveSamples < noSpeechSamples
    }
}
