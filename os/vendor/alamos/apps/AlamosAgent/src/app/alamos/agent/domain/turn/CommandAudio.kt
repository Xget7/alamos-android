package app.alamos.agent.domain.turn

import java.nio.ByteBuffer

interface CommandAudio {
    fun buffered(pcm: ByteBuffer, sampleCount: Int)

    fun accept(pcm: ByteBuffer, sampleCount: Int): Boolean

    fun interrupted()
}
