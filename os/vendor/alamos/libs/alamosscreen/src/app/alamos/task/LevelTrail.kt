package app.alamos.task

import kotlin.math.max

class LevelTrail(val capacity: Int = CAPACITY, private val sampleSeconds: Float = SAMPLE_SECONDS) {
    private val ring = FloatArray(capacity)
    private var newest = capacity - 1
    private var open = 0f
    private var peak = 0f

    val phase: Float get() = open / sampleSeconds

    fun step(level: Float, seconds: Float) {
        peak = max(peak, level.coerceIn(0f, 1f))
        open += seconds
        var added = 0
        while (open >= sampleSeconds && added < capacity) {
            newest = (newest + 1) % capacity
            ring[newest] = peak
            peak = level.coerceIn(0f, 1f)
            open -= sampleSeconds
            added++
        }
        if (open >= sampleSeconds) open = 0f
    }

    fun rest() {
        ring.fill(0f)
        open = 0f
        peak = 0f
    }

    fun level(age: Int): Float = if (age in 0 until capacity) ring[(newest - age).mod(capacity)] else 0f

    companion object {
        const val CAPACITY = 160
        const val SAMPLE_SECONDS = 0.06f
    }
}
