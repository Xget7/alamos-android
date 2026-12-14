package app.alamos.agent.domain.wake

import java.nio.ByteBuffer

class SilenceWatch(private val limitSamples: Int) {
    private var silentSamples = 0

    var heardSound = false
        private set

    val limitReached: Boolean get() = heardSound && silentSamples >= limitSamples

    fun heard(pcm: ByteBuffer, byteCount: Int) {
        if (isDigitalSilence(pcm, byteCount)) {
            if (heardSound) silentSamples += byteCount / 2
        } else {
            heardSound = true
            silentSamples = 0
        }
    }

    private fun isDigitalSilence(pcm: ByteBuffer, byteCount: Int): Boolean {
        var i = 0
        while (i + 8 <= byteCount) {
            if (pcm.getLong(i) != 0L) return false
            i += 8
        }
        while (i < byteCount) {
            if (pcm.get(i) != 0.toByte()) return false
            i++
        }
        return true
    }
}
