package app.alamos.ui.tokens

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.exp
import kotlin.math.max

class Spring(val durationMs: Int) {
    private val pace = 2.0 * PI / durationMs

    val restMs: Long = ceil(REST_PHASE / pace).toLong()

    fun progress(atMs: Float): Float = when {
        atMs <= 0f -> 0f
        atMs >= restMs -> 1f
        else -> 1f + offset(-1f, 0f, atMs)
    }

    fun offset(from: Float, speed: Float, atMs: Float): Float {
        val t = atMs.toDouble()
        return ((from + (speed + pace * from) * t) * exp(-pace * t)).toFloat()
    }

    fun speed(from: Float, speed: Float, atMs: Float): Float {
        val t = atMs.toDouble()
        return ((speed - pace * (speed + pace * from) * t) * exp(-pace * t)).toFloat()
    }

    fun span(offset: Float, speed: Float): Float = max(abs(offset), (abs(speed) / pace).toFloat())

    fun rests(offset: Float, speed: Float, span: Float): Boolean =
        abs(offset) <= REST_SHARE * span && abs(speed) / pace <= REST_SHARE * span

    companion object {
        const val REST_SHARE = 0.001f

        private val REST_PHASE = run {
            var low = 0.0
            var high = 64.0
            repeat(64) {
                val middle = (low + high) / 2
                if ((1 + middle) * exp(-middle) > REST_SHARE) low = middle else high = middle
            }
            high
        }
    }
}

class Cue(val atMs: Float, val spring: Spring) {
    val endMs: Float = atMs + spring.restMs

    fun at(elapsedMs: Float): Float = spring.progress(elapsedMs - atMs)

    fun after(delayMs: Float) = Cue(atMs + delayMs, spring)
}
