package app.alamos.ui

import android.content.Context
import android.graphics.Rect
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.text.TextUtils
import android.view.Gravity
import android.widget.Button
import app.alamos.ui.tokens.Feedback
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.tokens.Tone
import app.alamos.ui.tokens.Tones

class AlamosButton(
    context: Context,
    private val tone: Tone = Tones.inverse,
    cornerDp: Int = Radius.FULL,
) : AlamosText(context, TextRole.LABEL, tone.on) {
    private val shape = GradientDrawable()
    private val press = PressScale.shrink(this)
    private var pressedShown = false

    init {
        gravity = Gravity.CENTER
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
        minHeight = context.dp(Size.CONTROL)
        minWidth = context.dp(Size.CONTROL)
        shape.cornerRadius = context.dp(cornerDp.toFloat())
        shape.setColor(tone.fill)
        background = InsetDrawable(shape, 0, context.dp(INSET), 0, context.dp(INSET))
        setPadding(context.dp(Space.S16), 0, context.dp(Space.S16), 0)
        isClickable = true
        isFocusable = true
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun setEnabled(enabled: Boolean) {
        super.setEnabled(enabled)
        alpha = if (enabled) 1f else Feedback.DISABLED_ALPHA
    }

    override fun onFocusChanged(focused: Boolean, direction: Int, previouslyFocusedRect: Rect?) {
        super.onFocusChanged(focused, direction, previouslyFocusedRect)
        shape.setStroke(if (focused) context.dp(Size.STROKE) else 0, tone.on)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (isPressed == pressedShown) return
        pressedShown = isPressed
        press.show(isPressed)
    }

    companion object {
        const val INSET = (Size.CONTROL - Size.BUTTON) / 2
    }
}
