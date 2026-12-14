package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import app.alamos.ui.tokens.Feedback
import app.alamos.ui.tokens.Glass
import app.alamos.ui.tokens.GlassRim
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Radius
import kotlin.math.max
import kotlin.math.min

interface GlassSource {
    fun attach(surface: GlassSurface)

    fun detach(surface: GlassSurface)

    fun draw(canvas: Canvas, surface: GlassSurface): Boolean

    fun drawRim(canvas: Canvas, surface: GlassSurface, rim: GlassRim) {}

    fun alphaChanged(surface: GlassSurface) {}
}

open class GlassSurface(context: Context) : FrameLayout(context) {
    var style: GlassStyle = Glass.onWindow
        set(value) {
            val shades = value.tintTop != field.tintTop || value.tintBottom != field.tintBottom
            field = value
            if (shades) updateShaders()
            castShadow(value)
            onStyleChanged()
            invalidate()
        }

    var cornerDp: Int = Radius.R24
        set(value) {
            field = value
            updateShape()
            invalidateOutline()
            invalidate()
        }

    var source: GlassSource? = null
        set(value) {
            if (field === value) return
            if (isAttachedToWindow) {
                field?.detach(this)
                value?.attach(this)
            }
            field = value
            invalidate()
        }

    var holdsBackdrop: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (!value) invalidate()
        }

    val cornerPx: Float
        get() = min(context.dp(cornerDp.toFloat()), min(width, height) / 2f)

    private val fill = Paint()
    private val tint = Paint()
    private val shape = Path()
    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private var glowX = 0f
    private var glowY = 0f
    private var glowShown = 0f
    private val glowFade = SpringValue(Motion.press, 0f) {
        glowShown = it
        invalidate()
    }

    init {
        setWillNotDraw(false)
        clipToOutline = true
        outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, cornerPx)
            }
        }
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        source?.attach(this)
    }

    override fun onDetachedFromWindow() {
        glowFade.snap(0f)
        source?.detach(this)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateShaders()
        updateShape()
    }

    override fun onSetAlpha(alpha: Int): Boolean {
        source?.alphaChanged(this)
        return false
    }

    override fun draw(canvas: Canvas) {
        if (canvas.isHardwareAccelerated) return super.draw(canvas)
        val count = canvas.save()
        canvas.clipPath(shape)
        super.draw(canvas)
        canvas.restoreToCount(count)
    }

    fun glow(x: Float, y: Float, on: Boolean) {
        if (on) {
            glowX = x
            glowY = y
            glowPaint.shader = RadialGradient(
                x, y, max(width, height) * Feedback.GLOW_REACH, style.glow, style.glow and 0x00FFFFFF, Shader.TileMode.CLAMP,
            )
        }
        val target = if (on) 1f else 0f
        if (!isShown) return glowFade.snap(target)
        glowFade.to(target, if (on) Motion.press else Motion.release)
    }

    override fun onDraw(canvas: Canvas) {
        val glass = source.takeIf { style.blurDp > 0 }
        val blurred = glass?.draw(canvas, this) ?: false
        fill.color = if (blurred) style.scrim else style.solid
        if (Color.alpha(fill.color) != 0) canvas.drawPaint(fill)
        canvas.drawPaint(tint)
        val rim = style.rim
        if (blurred && rim != null) glass.drawRim(canvas, this, rim)
        if (glowShown > 0f && glowPaint.shader != null) {
            glowPaint.alpha = (glowShown * OPAQUE).toInt()
            canvas.drawCircle(glowX, glowY, max(width, height) * Feedback.GLOW_REACH, glowPaint)
        }
    }

    protected open fun onStyleChanged() {}

    private fun castShadow(value: GlassStyle) {
        val shadow = value.shadow
        elevation = if (shadow == null) 0f else context.dp(shadow.elevationDp.toFloat())
        if (shadow != null) {
            outlineAmbientShadowColor = shadow.color
            outlineSpotShadowColor = shadow.color
        }
    }

    private fun updateShape() {
        shape.rewind()
        shape.addRoundRect(0f, 0f, width.toFloat(), height.toFloat(), cornerPx, cornerPx, Path.Direction.CW)
    }

    private fun updateShaders() {
        tint.shader = LinearGradient(0f, 0f, 0f, height.toFloat(), style.tintTop, style.tintBottom, Shader.TileMode.CLAMP)
    }

    private companion object {
        const val OPAQUE = 255
    }
}
