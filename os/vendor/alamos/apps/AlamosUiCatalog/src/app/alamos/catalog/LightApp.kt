package app.alamos.catalog

import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable

internal class LightApp(private val density: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun draw(canvas: Canvas) {
        canvas.drawColor(FILL)
        paint.color = MARK
        fun dp(value: Int) = value * density
        var top = bounds.top + dp(FIRST_ROW)
        while (top < bounds.bottom) {
            canvas.drawCircle(bounds.left + dp(MARGIN + PICTURE / 2), top + dp(ROW / 2), dp(PICTURE / 2), paint)
            val left = bounds.left + dp(MARGIN + PICTURE + GAP)
            canvas.drawRoundRect(left, top + dp(16), left + dp(144), top + dp(28), dp(6), dp(6), paint)
            canvas.drawRoundRect(left, top + dp(40), left + dp(232), top + dp(52), dp(6), dp(6), paint)
            top += dp(ROW)
        }
    }

    override fun setAlpha(alpha: Int) = Unit

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in the platform")
    override fun getOpacity(): Int = PixelFormat.OPAQUE

    companion object {
        const val FILL = 0xFFFFFFFF.toInt()
        private const val MARK = 0xFFE9E9EE.toInt()
        private const val FIRST_ROW = 96
        private const val ROW = 72
        private const val MARGIN = 16
        private const val PICTURE = 40
        private const val GAP = 12
    }
}
