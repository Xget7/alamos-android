package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import app.alamos.ui.tokens.Glow
import app.alamos.ui.tokens.Motion

class AlamosGlow(context: Context) : View(context) {
    private val paint = Paint()
    private val stretch = Matrix()
    private val fade = SpringValue(Motion.large, Glow.IDLE) { alpha = it }

    init {
        alpha = Glow.IDLE
    }

    fun show(strength: Float) {
        if (isLaidOut) fade.to(strength) else fade.snap(strength)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        if (w == 0 || h == 0) return
        val clear = Glow.COLOR and 0x00FFFFFF
        val core = clear or ((Glow.CORE_ALPHA * 255).toInt() shl 24)
        val gradient = RadialGradient(w / 2f, h.toFloat(), h.toFloat(), core, clear, Shader.TileMode.CLAMP)
        stretch.setScale(w * Glow.WIDTH_SHARE / h, 1f, w / 2f, h.toFloat())
        gradient.setLocalMatrix(stretch)
        paint.shader = gradient
    }

    override fun onDraw(canvas: Canvas) {
        if (paint.shader != null) canvas.drawPaint(paint)
    }

    override fun hasOverlappingRendering() = false
}
