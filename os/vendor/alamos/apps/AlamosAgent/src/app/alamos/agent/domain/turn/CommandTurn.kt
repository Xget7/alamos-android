package app.alamos.agent.domain.turn

import app.alamos.agent.domain.audio.Pcm
import app.alamos.agent.domain.wake.WakePhrase
import java.nio.ByteBuffer
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicBoolean

internal class CommandTurn(
    val detectedAtNanos: Long,
    val wakePhrase: WakePhrase? = null,
    private val levels: (Float) -> Unit = {},
) : CommandAudio {
    private val queue = LinkedBlockingQueue<FloatArray>()

    @Volatile
    private var open = true

    @Volatile
    private var paused = false

    @Volatile
    var cancelled = false
        private set

    private val over = AtomicBoolean()

    val ended: Boolean get() = over.get()

    private var acceptedSamples = 0

    override fun buffered(pcm: ByteBuffer, sampleCount: Int) {
        queue.add(floats(pcm, sampleCount))
    }

    override fun accept(pcm: ByteBuffer, sampleCount: Int): Boolean {
        if (!open) return false
        if (paused) {
            levels(0f)
            return true
        }
        val samples = floats(pcm, sampleCount)
        levels(VoiceLevel.of(samples))
        queue.add(samples)
        acceptedSamples += sampleCount
        if (acceptedSamples < MAX_SAMPLES) return true
        open = false
        queue.add(END)
        return false
    }

    override fun interrupted() = cancel()

    fun pause() {
        paused = true
    }

    fun resume() {
        paused = false
    }

    fun cancel() {
        if (over.compareAndSet(false, true)) cancelled = true
        open = false
        queue.add(END)
    }

    fun finish() {
        open = false
        queue.add(END)
    }

    fun end(): Boolean {
        if (!over.compareAndSet(false, true)) return false
        open = false
        queue.add(END)
        return true
    }

    fun take(): FloatArray? = queue.take().takeIf { it !== END && !ended }

    fun close() {
        open = false
        queue.clear()
    }

    private fun floats(pcm: ByteBuffer, sampleCount: Int) =
        FloatArray(sampleCount) { pcm.getShort(2 * it) / 32768f }

    private companion object {
        const val MAX_SAMPLES = 30 * Pcm.SAMPLE_RATE
        val END = FloatArray(0)
    }
}
