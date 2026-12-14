package app.alamos.agent.platform.device.screen

import android.graphics.Bitmap
import android.util.Base64
import java.io.OutputStream

internal object FrameJpeg {
    const val MAX_EDGE = 1280
    private const val MAX_BYTES = 80 * 1024
    private const val SMALL_EDGE = 960

    private class JpegOutput : OutputStream() {
        private val bytes = ByteArray(MAX_BYTES)
        private var count = 0
        private var overflow = false

        override fun write(value: Int) {
            if (count == bytes.size) overflow = true else bytes[count++] = value.toByte()
        }

        override fun write(source: ByteArray, offset: Int, length: Int) {
            if (length > bytes.size - count) overflow = true
            if (overflow) return
            source.copyInto(bytes, count, offset, offset + length)
            count += length
        }

        fun encode(bitmap: Bitmap, quality: Int, active: () -> Boolean): String? {
            count = 0
            overflow = false
            if (!active() ||
                !bitmap.compress(Bitmap.CompressFormat.JPEG, quality, this) || overflow || count == 0 || !active()
            ) return null
            return Base64.encodeToString(bytes, 0, count, Base64.NO_WRAP)
        }

        fun clear() = bytes.fill(0)
    }

    fun encode(bitmap: Bitmap, active: () -> Boolean): String? {
        if (!active()) return null
        val output = JpegOutput()
        fun jpeg(longEdge: Int, vararg qualities: Int): String? {
            if (!active()) return null
            val scale = minOf(1f, longEdge.toFloat() / maxOf(bitmap.width, bitmap.height))
            val scaled = Bitmap.createScaledBitmap(
                bitmap, (bitmap.width * scale).toInt().coerceAtLeast(1),
                (bitmap.height * scale).toInt().coerceAtLeast(1), true,
            )
            try {
                for (quality in qualities) output.encode(scaled, quality, active)?.let { return it }
                return null
            } finally {
                if (scaled !== bitmap) {
                    if (scaled.isMutable) scaled.eraseColor(0)
                    scaled.recycle()
                }
            }
        }
        return try {
            jpeg(MAX_EDGE, 75, 55) ?: jpeg(SMALL_EDGE, 55)
        } finally { output.clear() }
    }
}
