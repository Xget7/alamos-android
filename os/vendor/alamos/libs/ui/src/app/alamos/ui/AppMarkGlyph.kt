package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.drawable.Drawable

class AppMarkGlyphDrawable(context: Context, private val mark: AppMark, fallbackInk: Int) : Drawable() {
    private val glyph = IconShape(context)
    private val ink = if (Color.luminance(mark.tone.fill) >= MIN_LUMINANCE) mark.tone.fill else fallbackInk
    private var alpha = OPAQUE

    override fun onBoundsChange(bounds: Rect) {
        glyph.traceAt(mark.icon, bounds.exactCenterX(), bounds.exactCenterY(), bounds.width() * AppMarkShape.CIRCLE.glyphShare)
    }

    override fun draw(canvas: Canvas) {
        val shown = (ink ushr ALPHA_SHIFT) * alpha / OPAQUE
        glyph.draw(canvas, (ink and RGB) or (shown shl ALPHA_SHIFT))
    }

    override fun setAlpha(alpha: Int) {
        this.alpha = alpha
        invalidateSelf()
    }

    override fun setColorFilter(filter: ColorFilter?) = Unit

    @Deprecated("Deprecated in the platform")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

    private companion object {
        const val OPAQUE = 255
        const val ALPHA_SHIFT = 24
        const val RGB = 0x00FFFFFF
        const val MIN_LUMINANCE = 0.18f
    }
}
