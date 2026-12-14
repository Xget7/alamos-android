package app.alamos.catalog

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.io.ByteArrayOutputStream

internal object StepPhotos {
    private const val WIDTH = 360
    private const val HEIGHT = 800
    private const val QUALITY = 80
    private const val NUMBER_SIZE = 240f
    private const val INK = 0xFFFFFFFF.toInt()
    private val fills = intArrayOf(0xFF1F2A44.toInt(), 0xFF2F5D50.toInt(), 0xFF5B3A29.toInt())

    fun of(step: Int): ByteArray {
        val bitmap = Bitmap.createBitmap(WIDTH, HEIGHT, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(fills[step.mod(fills.size)])
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = INK
            textSize = NUMBER_SIZE
            textAlign = Paint.Align.CENTER
        }
        canvas.drawText(step.toString(), WIDTH / 2f, HEIGHT / 2f - (paint.ascent() + paint.descent()) / 2f, paint)
        val bytes = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, QUALITY, bytes)
        bitmap.recycle()
        return bytes.toByteArray()
    }
}
