package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Night
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.TextRole

class ThinkingText(context: Context, role: TextRole, private val dim: Int = DIM, private val bright: Int = BRIGHT) : AlamosText(context, role, dim) {
    private val place = Matrix()
    private var shine: LinearGradient? = null
    private var band = 0f
    private val sweep = FrameLoop(this, needsMotion = true) { _, _ -> invalidate() }.apply {
        onRunning = { setTextColor(if (it) bright else dim) }
    }

    fun start() {
        sweep.wanted = true
    }

    fun stop() {
        sweep.wanted = false
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        sweep.visible(isVisible)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        band = (w - totalPaddingLeft - totalPaddingRight) * BAND_SHARE
        shine = LinearGradient(0f, 0f, band, 0f, intArrayOf(dim, bright, dim), STOPS, Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val light = shine
        if (sweep.running && light != null) {
            val room = (width - totalPaddingLeft - totalPaddingRight).toFloat()
            place.setTranslate(Motion.shimmer.left(sweep.elapsedMs(), room, band), 0f)
            light.setLocalMatrix(place)
            paint.shader = light
        } else {
            paint.shader = null
        }
        super.onDraw(canvas)
    }

    private companion object {
        const val BAND_SHARE = 0.6f
        const val BRIGHT = Night.LIGHT
        val DIM = Palette.secondary(Night.LIGHT)
        val STOPS = floatArrayOf(0f, 0.5f, 1f)
    }
}
