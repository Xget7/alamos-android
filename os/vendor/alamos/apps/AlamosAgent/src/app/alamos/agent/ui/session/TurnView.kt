package app.alamos.agent.ui.session

import android.content.Context
import android.text.TextUtils
import android.view.Gravity
import android.view.WindowInsets
import android.widget.FrameLayout
import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.agent.ui.bar.BarFeed
import app.alamos.ui.AlamosMessage
import app.alamos.task.LiquidOrb
import app.alamos.ui.dp
import app.alamos.ui.enter
import app.alamos.ui.tokens.Space

internal class TurnView(context: Context) : FrameLayout(context) {
    private var shown = ""
    private var words: AlamosMessage? = null
    private var floor = 0
    private val indicator = LiquidOrb(context, 33f) { BarFeed.heard }.apply {
        visibility = GONE
    }

    init {
        addView(indicator, LayoutParams(context.dp(96), context.dp(96), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        setOnApplyWindowInsetsListener { _, insets ->
            val edges = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
            setPadding(edges.left, 0, edges.right, 0)
            floor = edges.bottom
            (indicator.layoutParams as LayoutParams).bottomMargin = floor + context.dp(Space.S32 + Space.S64)
            indicator.requestLayout()
            words?.let { it.layoutParams = wordsPlace() }
            insets
        }
    }

    fun listen(phase: TurnDisplay.Phase?) {
        val active = phase == TurnDisplay.Phase.LISTENING
        indicator.visibility = if (active || phase == TurnDisplay.Phase.TRANSCRIBING) VISIBLE else GONE
        if (indicator.visibility == VISIBLE) indicator.processing = !active
    }

    fun show(text: String) {
        if (text == shown) return
        shown = text
        words?.let(::removeView)
        words = null
        if (text.isEmpty()) return
        val message = AlamosMessage(context, fromUser = true)
        message.background = android.graphics.drawable.GradientDrawable().apply {
            cornerRadius = context.dp(20f)
            setColor(app.alamos.ui.tokens.AssistantColors.BRAND)
        }
        val side = context.dp(Space.S16)
        val inset = context.dp(Space.S8)
        message.setPadding(side, inset, side, inset)
        message.text = text
        message.maxLines = WORD_LINES
        message.ellipsize = TextUtils.TruncateAt.END
        message.accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        addView(message, wordsPlace())
        if (isShown) message.enter()
        words = message
    }

    private fun wordsPlace(): LayoutParams {
        val margin = context.dp(Space.SCREEN_MARGIN)
        return LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.END).apply {
            setMargins(margin, 0, margin, floor + context.dp(Space.S4))
        }
    }

    private companion object {
        const val WORD_LINES = 4
    }
}
