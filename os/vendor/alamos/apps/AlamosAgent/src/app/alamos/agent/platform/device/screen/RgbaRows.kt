package app.alamos.agent.platform.device.screen

import java.nio.ByteBuffer
import java.nio.ByteOrder

internal class RgbaRows private constructor(
    private val source: ByteBuffer,
    private val stride: Int,
    left: Int,
    private val top: Int,
    sourceWidth: Int,
    private val sourceHeight: Int,
    val width: Int,
    val height: Int,
) {
    private val columns = IntArray(width) { ((left + it.toLong() * sourceWidth / width) * 4).toInt() }

    fun read(y: Int, row: IntArray) {
        val offset = ((top + y.toLong() * sourceHeight / height) * stride).toInt()
        for (x in columns.indices) {
            val rgba = source.getInt(offset + columns[x])
            row[x] = (rgba and 0xff00ff00.toInt()) or ((rgba and 0xff) shl 16) or ((rgba ushr 16) and 0xff)
        }
    }

    companion object {
        fun crop(buffer: ByteBuffer, stride: Int, left: Int, top: Int, right: Int, bottom: Int, maxEdge: Int): RgbaRows? {
            if (left < 0 || top < 0 || right <= left || bottom <= top || maxEdge <= 0 || stride < right.toLong() * 4) return null
            if ((bottom - 1L) * stride + right.toLong() * 4 > buffer.remaining()) return null
            val w = right - left
            val h = bottom - top
            val edge = maxOf(w, h)
            val limit = minOf(edge, maxEdge)
            return RgbaRows(buffer.slice().order(ByteOrder.LITTLE_ENDIAN), stride, left, top, w, h,
                (w.toLong() * limit / edge).toInt().coerceAtLeast(1), (h.toLong() * limit / edge).toInt().coerceAtLeast(1))
        }
    }
}
