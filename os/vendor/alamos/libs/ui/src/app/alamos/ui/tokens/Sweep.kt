package app.alamos.ui.tokens

class Sweep(val travelMs: Int, val restMs: Int = 0) {
    val periodMs = travelMs + restMs

    fun left(atMs: Float, width: Float, band: Float): Float {
        val at = atMs % periodMs
        if (at >= travelMs) return width
        return -band + at / travelMs * (width + band)
    }
}

object Shine {
    const val BAND = 72

    val stops = floatArrayOf(0f, 0.15f, 0.35f, 0.5f, 0.65f, 0.85f, 1f)
    val strength = floatArrayOf(0f, 0.12f, 0.55f, 1f, 0.55f, 0.12f, 0f)

    fun colors(dim: Int, bright: Int): IntArray = IntArray(strength.size) { mix(dim, bright, strength[it]) }

    fun mix(from: Int, to: Int, share: Float): Int {
        var mixed = 0
        for (shift in intArrayOf(24, 16, 8, 0)) {
            val a = from ushr shift and 0xFF
            val b = to ushr shift and 0xFF
            mixed = mixed or (Math.round(a + (b - a) * share) shl shift)
        }
        return mixed
    }
}
