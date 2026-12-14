package app.alamos.agent.domain.turn

import kotlin.math.log10
import kotlin.math.sqrt

internal object VoiceLevel {
    const val FLOOR_DB = -50f
    const val FULL_DB = -14f

    fun of(samples: FloatArray): Float {
        if (samples.isEmpty()) return 0f
        var squares = 0.0
        for (sample in samples) squares += sample * sample
        val rms = sqrt(squares / samples.size)
        if (rms <= 0.0) return 0f
        val decibels = 20 * log10(rms).toFloat()
        return ((decibels - FLOOR_DB) / (FULL_DB - FLOOR_DB)).coerceIn(0f, 1f)
    }
}
