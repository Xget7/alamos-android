package app.alamos.bar

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconView
import app.alamos.ui.GlassSource
import app.alamos.ui.GlassSurface
import app.alamos.ui.PressScale
import app.alamos.ui.dp
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import kotlin.math.max

internal class BarButton(
    context: Context,
    private val widthDp: Int,
    private val glass: GlassSource?,
    private val heightDp: Int = widthDp,
    iconDp: Int = Size.ICON,
) : FrameLayout(context) {
    val surface = GlassSurface(context)
    private val icon = AlamosIconView(context, iconDp)
    private val press = PressScale.liquid(this)
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.STROKE.toFloat())
    }
    private var pressedShown = false
    private var touchX = 0f
    private var touchY = 0f

    init {
        isClickable = true
        isFocusable = true
        clipChildren = false
        setWillNotDraw(false)
        surface.cornerDp = Radius.FULL
        surface.addView(icon, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        addView(surface, LayoutParams(context.dp(widthDp), context.dp(heightDp), Gravity.CENTER))
    }

    fun show(icon: AlamosIcon, label: CharSequence, style: GlassStyle, blurs: Boolean = true) {
        contentDescription = label
        this.icon.show(icon, style.on)
        tint(style, blurs)
    }

    fun tint(style: GlassStyle, blurs: Boolean) {
        surface.style = style
        surface.source = if (blurs) glass else null
        icon.tint(style.on)
        ring.color = style.on
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val target = context.dp(Size.TOUCH_TARGET)
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(max(target, context.dp(widthDp)), MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(max(target, context.dp(heightDp)), MeasureSpec.EXACTLY),
        )
    }

    override fun onDrawForeground(canvas: Canvas) {
        super.onDrawForeground(canvas)
        if (!isFocused) return
        val inset = ring.strokeWidth / 2
        val radius = surface.height / 2f
        canvas.drawRoundRect(
            surface.left + inset, surface.top + inset, surface.right - inset, surface.bottom - inset, radius, radius, ring,
        )
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        invalidate()
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) {
            touchX = event.x - surface.left
            touchY = event.y - surface.top
        }
        return super.onTouchEvent(event)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (isPressed == pressedShown) return
        pressedShown = isPressed
        press.show(isPressed)
        surface.glow(touchX, touchY, isPressed)
    }
}
