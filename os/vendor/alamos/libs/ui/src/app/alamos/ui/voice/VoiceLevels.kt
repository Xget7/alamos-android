package app.alamos.ui.voice

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sin

class VoiceLevels(val count: Int = COUNT) {
    private val shown = FloatArray(count)
    private var time = 0f

    fun step(level: Float, seconds: Float, moves: Boolean) {
        if (moves) time += seconds
        val target = level.coerceIn(0f, 1f)
        for (i in 0 until count) {
            val goal = target * envelope(i) * wobble(i)
            val rate = if (goal > shown[i]) RISE else FALL
            shown[i] += (goal - shown[i]) * (1f - exp(-rate * seconds))
        }
    }

    fun rest() {
        shown.fill(0f)
        time = 0f
    }

    fun height(index: Int): Float = shown[index]

    fun envelope(index: Int): Float {
        val middle = (count - 1) / 2f
        if (middle <= 0f) return 1f
        val away = abs(index - middle) / middle / SPREAD
        return exp(-away * away)
    }

    private fun wobble(index: Int): Float {
        val speed = BEAT * (1f + STEP * ((index * PRIME) % VARIETY))
        val wave = 0.5f + 0.5f * sin(time * speed + index * PHASE)
        return FLOOR + (1f - FLOOR) * wave
    }

    companion object {
        const val COUNT = 15
        const val RISE = 28f
        const val FALL = 9f
        const val SPREAD = 0.55f
        const val BEAT = 7f
        const val STEP = 0.23f
        const val PRIME = 7
        const val VARIETY = 5
        const val PHASE = 1.7f
        const val FLOOR = 0.35f
    }
}
