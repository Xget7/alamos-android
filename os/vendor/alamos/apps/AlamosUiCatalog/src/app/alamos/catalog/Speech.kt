package app.alamos.catalog

import android.os.SystemClock
import kotlin.math.max
import kotlin.math.sin

internal class Speech {
    private val start = SystemClock.uptimeMillis()

    fun level(loudness: Float): Float {
        if (loudness <= 0f) return 0f
        val seconds = (SystemClock.uptimeMillis() - start) / MILLIS
        val syllable = max(0f, sin(seconds * SYLLABLE_PACE)) * (CALM + (1f - CALM) * max(0f, sin(seconds * STRESS_PACE)))
        val phrase = ((sin(seconds * PHRASE_PACE) + PHRASE_OPEN) / PHRASE_EDGE).coerceIn(0f, 1f)
        return (loudness * (QUIET + LOUD * syllable) * phrase).coerceIn(0f, 1f)
    }

    private companion object {
        const val MILLIS = 1000f
        const val SYLLABLE_PACE = 27f
        const val STRESS_PACE = 5.3f
        const val CALM = 0.45f
        const val PHRASE_PACE = 1.9f
        const val PHRASE_OPEN = 0.75f
        const val PHRASE_EDGE = 0.35f
        const val QUIET = 0.3f
        const val LOUD = 1.1f
    }
}
