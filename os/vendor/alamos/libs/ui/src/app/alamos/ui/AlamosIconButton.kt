package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import android.widget.Button
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Tone
import app.alamos.ui.tokens.Tones

class AlamosIconButton(context: Context, private val circleDp: Int) : View(context) {
    private var pressedShown = false
    private var icon = AlamosIcon.CLOSE
    private var iconSize = Size.ICON
    private var tone = Tones.quiet
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.STROKE.toFloat())
    }
    private val shape = IconShape(context)
    private val press = PressScale.shrink(this)

    init {
        isClickable = true
        isFocusable = true
    }

    fun show(icon: AlamosIcon, tone: Tone, label: CharSequence, sizeDp: Int = Size.ICON) {
        this.icon = icon
        iconSize = sizeDp
        this.tone = tone
        contentDescription = label
        trace()
        invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val target = context.dp(Size.TOUCH_TARGET)
        setMeasuredDimension(resolveSize(target, widthSpec), resolveSize(target, heightSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = trace()

    override fun onDraw(canvas: Canvas) {
        val cx = width / 2f
        val cy = height / 2f
        val radius = context.dp(circleDp.toFloat()) / 2
        fill.color = tone.fill
        canvas.drawCircle(cx, cy, radius, fill)
        ring.color = tone.on
        if (isFocused) canvas.drawCircle(cx, cy, radius - ring.strokeWidth / 2, ring)
        shape.draw(canvas, tone.on)
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (isPressed == pressedShown) return
        pressedShown = isPressed
        press.show(isPressed)
    }

    private fun trace() = shape.trace(icon, width, height, iconSize)
}
