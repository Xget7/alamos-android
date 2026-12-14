package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Shine
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

class ShineLabel(
    context: Context,
    role: TextRole,
    private val dim: Int,
    bright: Int,
    tabular: Boolean = false,
) : AlamosText(context, role, dim, tabular) {
    private val arrow = IconShape(context)
    private var angle = 0f
    private val turn = SpringValue(Motion.small, 0f) {
        angle = it
        invalidate()
    }
    private var arrowX = 0f
    private var arrowY = 0f
    var expanded: Boolean? = null
        set(value) {
            if (field == value) return
            val first = field == null
            field = value
            val next = if (value == true) HALF_TURN else 0f
            if (first || !isShown) turn.snap(next) else turn.to(next)
            layoutIcons()
        }
    private val shape = IconShape(context)
    private val place = Matrix()
    private val band = context.dp(Shine.BAND.toFloat())
    private val light = LinearGradient(0f, 0f, band, 0f, Shine.colors(dim, bright), Shine.stops, Shader.TileMode.CLAMP)
    private val iconSize = context.dp(Size.ICON_SMALL)
    private val gap = context.dp(Space.S8)
    private var icon: AlamosIcon? = null
    private val sweep = FrameLoop(this, needsMotion = true) { _, _ -> invalidate() }.apply {
        onRunning = { invalidate() }
    }

    var shines = false
        set(value) {
            field = value
            sweep.wanted = value
        }

    fun show(icon: AlamosIcon?) {
        if (icon == this.icon) return
        this.icon = icon
        layoutIcons()
    }

    private fun layoutIcons() {
        setPaddingRelative(if (icon == null) 0 else iconSize + gap, paddingTop,
            if (expanded == null) 0 else iconSize + gap, paddingBottom)
        trace()
        invalidate()
    }

    override fun onVisibilityAggregated(isVisible: Boolean) {
        super.onVisibilityAggregated(isVisible)
        sweep.visible(isVisible)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        trace()
    }

    override fun onRtlPropertiesChanged(layoutDirection: Int) {
        super.onRtlPropertiesChanged(layoutDirection)
        trace()
    }

    private fun trace() {
        val shown = icon ?: return
        val half = iconSize / 2f
        val centerX = if (layoutDirection == LAYOUT_DIRECTION_RTL) width - half else half
        val centerY = (paddingTop + height - paddingBottom) / 2f
        shape.traceAt(shown, centerX, centerY, iconSize.toFloat())
        if (expanded != null) {
            arrowX = width - centerX
            arrowY = centerY
            arrow.traceAt(AlamosIcon.CHEVRON_DOWN, arrowX, arrowY, iconSize * ARROW_SHARE)
        }
    }

    override fun onDraw(canvas: Canvas) {
        val left = if (sweep.running) Motion.work.left(sweep.elapsedMs(), width.toFloat(), band) else null
        if (icon != null) {
            if (left != null) {
                place.setTranslate(left + scrollX, 0f)
                light.setLocalMatrix(place)
            }
            shape.draw(canvas, dim, light.takeIf { left != null })
        }
        if (left != null) {
            place.setTranslate(left - compoundPaddingLeft, 0f)
            light.setLocalMatrix(place)
        }
        paint.shader = light.takeIf { left != null }
        super.onDraw(canvas)
        if (expanded == null) return
        canvas.save()
        canvas.rotate(angle, arrowX, arrowY)
        arrow.draw(canvas, dim)
        canvas.restore()
    }

    private companion object {
        const val HALF_TURN = 180f
        const val ARROW_SHARE = 0.85f
    }
}
