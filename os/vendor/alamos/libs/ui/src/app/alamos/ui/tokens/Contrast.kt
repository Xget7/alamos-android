package app.alamos.ui.tokens

import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

fun contrast(a: Int, b: Int): Double {
    val la = luminance(a)
    val lb = luminance(b)
    return (max(la, lb) + 0.05) / (min(la, lb) + 0.05)
}

fun over(top: Int, bottom: Int): Int {
    val alpha = (top ushr 24) / 255.0
    fun mix(shift: Int): Int {
        val t = (top ushr shift) and 0xFF
        val b = (bottom ushr shift) and 0xFF
        return (t * alpha + b * (1 - alpha)).toInt().coerceIn(0, 255)
    }
    return (0xFF shl 24) or (mix(16) shl 16) or (mix(8) shl 8) or mix(0)
}

private fun luminance(color: Int): Double {
    fun channel(shift: Int): Double {
        val c = ((color ushr shift) and 0xFF) / 255.0
        return if (c <= 0.04045) c / 12.92 else ((c + 0.055) / 1.055).pow(2.4)
    }
    return 0.2126 * channel(16) + 0.7152 * channel(8) + 0.0722 * channel(0)
}
