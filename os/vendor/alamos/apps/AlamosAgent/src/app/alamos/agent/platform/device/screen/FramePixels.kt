package app.alamos.agent.platform.device.screen

import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.graphics.Rect
import android.media.Image

internal inline fun <T> Image.withFrameBitmap(area: Rect, active: () -> Boolean, maxEdge: Int = FrameJpeg.MAX_EDGE, use: (Bitmap) -> T?): T? {
    if (!active() || format != PixelFormat.RGBA_8888 || area.isEmpty || !cropRect.contains(area)) return null
    val plane = planes.singleOrNull() ?: return null
    if (plane.pixelStride != 4 || plane.rowStride < width.toLong() * 4) return null
    val rows = RgbaRows.crop(plane.buffer, plane.rowStride, area.left, area.top, area.right, area.bottom, maxEdge)
        ?: return null
    val row = IntArray(rows.width)
    val bitmap = Bitmap.createBitmap(rows.width, rows.height, Bitmap.Config.ARGB_8888)
    try {
        for (y in 0 until rows.height) {
            if (!active()) return null
            rows.read(y, row)
            bitmap.setPixels(row, 0, rows.width, 0, y, rows.width, 1)
        }
        return if (active()) use(bitmap) else null
    } finally {
        row.fill(0)
        bitmap.eraseColor(0)
        bitmap.recycle()
    }
}
