package app.alamos.catalog

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

internal class Wallpaper : Drawable() {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1f
        color = 0x47AAD2FF
    }
    private val shade = Paint()

    override fun draw(canvas: Canvas) {
        val scale = max(bounds.width() / FIELD_W, bounds.height() / FIELD_H)
        canvas.save()
        canvas.translate(bounds.exactCenterX() - FIELD_W * scale / 2, bounds.exactCenterY() - FIELD_H * scale / 2)
        canvas.scale(scale, scale)

        shade.shader = LinearGradient(0f, 0f, 0f, FIELD_H, 0xFF030819.toInt(), 0xFF020510.toInt(), Shader.TileMode.CLAMP)
        canvas.drawRect(0f, 0f, FIELD_W, FIELD_H, shade)
        for (i in 0 until OVALS) {
            val angle = Math.toRadians(-150.0 + i * 47).toFloat()
            val rx = 390f * 0.8f.pow(i)
            val ry = rx * 0.78f
            val cx = 250f + cos(angle) * rx * 0.5f
            val cy = 470f + sin(angle) * rx * 0.5f
            val light = angle + Math.toRadians(100.0).toFloat()
            fill.shader = LinearGradient(
                cx - rx * cos(light), cy - ry * sin(light), cx + rx * cos(light), cy + ry * sin(light),
                intArrayOf(HIGHLIGHTS[i % HIGHLIGHTS.size], 0xFF1F5FFF.toInt(), 0xFF0B2A8A.toInt(), 0xFF040B2A.toInt()),
                floatArrayOf(0f, 0.22f, 0.6f, 1f), Shader.TileMode.CLAMP,
            )
            canvas.save()
            canvas.rotate(Math.toDegrees(angle.toDouble()).toFloat() + 20f, cx, cy)
            canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, fill)
            canvas.drawOval(cx - rx, cy - ry, cx + rx, cy + ry, edge)
            canvas.restore()
        }
        shade.shader = LinearGradient(
            0f, 0f, 0f, FIELD_H,
            intArrayOf(0x8C020510.toInt(), 0x00020510, 0x00020510, 0xFF000000.toInt(), 0xFF000000.toInt()),
            floatArrayOf(0f, 0.22f, 0.7f, 0.94f, 1f), Shader.TileMode.CLAMP,
        )
        canvas.drawRect(0f, 0f, FIELD_W, FIELD_H, shade)
        canvas.restore()
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in the platform")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    private companion object {
        const val FIELD_W = 411f
        const val FIELD_H = 913f
        const val OVALS = 9
        val HIGHLIGHTS = intArrayOf(0xFF5FAAFF.toInt(), 0xFF468CFF.toInt(), 0xFF78C8FF.toInt())
    }
}
