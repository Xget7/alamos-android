package app.alamos.task

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.text.TextUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosText
import app.alamos.ui.PressScale
import app.alamos.ui.dp
import app.alamos.ui.motionEnabled
import app.alamos.ui.spring
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import kotlin.math.abs

internal class SuggestionStack(context: Context) : FrameLayout(context) {
    var onPick: (Suggestion) -> Unit = {}

    private val mark = android.widget.ImageView(context).apply {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }
    private val title = line(TextRole.LABEL, AssistantColors.INK)
    private val body = line(TextRole.STATUS, AssistantColors.SECONDARY)
    private val row = LinearLayout(context)
    private val front = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AssistantColors.SURFACE }
    private val back = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AssistantColors.GRAPHITE }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.HAIRLINE.toFloat())
        color = AssistantColors.HAIRLINE
    }
    private val peek = context.dp(PEEK_DP)
    private val inset = context.dp(INSET_DP)
    private val corner = context.dp(Radius.R24.toFloat())
    private val press = PressScale.shrink(this)
    private var pressedShown = false
    private var cards = emptyList<Suggestion>()
    private var at = 0
    private val flings = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
        override fun onFling(from: MotionEvent?, to: MotionEvent, speedX: Float, speedY: Float): Boolean {
            if (cards.size < 2 || abs(speedX) <= abs(speedY)) return false
            turn()
            return true
        }
    })

    init {
        setWillNotDraw(false)
        isClickable = true
        isFocusable = true
        val words = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            addView(title)
            addView(body)
        }
        row.gravity = Gravity.CENTER_VERTICAL
        row.setPaddingRelative(context.dp(Space.S8), context.dp(Space.S12), context.dp(Space.S16), context.dp(Space.S12))
        row.addView(mark, LinearLayout.LayoutParams(context.dp(44), context.dp(44)))
        row.addView(words, LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f).apply { marginStart = context.dp(Space.S8) })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { bottomMargin = peek })
        setOnClickListener { cards.getOrNull(at)?.let(onPick) }
    }

    fun show(next: List<Suggestion>) {
        if (next == cards) return
        cards = next
        at = 0
        row.animate().cancel()
        row.alpha = 1f
        bind()
        invalidate()
    }

    override fun getAccessibilityClassName(): CharSequence = Button::class.java.name

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (flings.onTouchEvent(event)) {
            isPressed = false
            return true
        }
        return super.onTouchEvent(event)
    }

    override fun drawableStateChanged() {
        super.drawableStateChanged()
        if (isPressed == pressedShown) return
        pressedShown = isPressed
        press.show(isPressed)
    }

    override fun onDraw(canvas: Canvas) {
        val half = edge.strokeWidth / 2f
        val bottom = height - peek.toFloat()
        if (cards.size > 1) {
            canvas.drawRoundRect(inset + half, peek + half, width - inset - half, height - half, corner, corner, back)
            canvas.drawRoundRect(inset + half, peek + half, width - inset - half, height - half, corner, corner, edge)
        }
        canvas.drawRoundRect(half, half, width - half, bottom - half, corner, corner, front)
        canvas.drawRoundRect(half, half, width - half, bottom - half, corner, corner, edge)
    }

    private fun turn() {
        at = (at + 1) % cards.size
        if (!isLaidOut || !motionEnabled()) return bind()
        row.animate().alpha(0f).spring(Motion.fade).withEndAction {
            bind()
            row.animate().alpha(1f).spring(Motion.fade)
        }
    }

    private fun bind() {
        val card = cards.getOrNull(at)
        visibility = if (card == null) GONE else VISIBLE
        if (card == null) return
        mark.setImageResource(when (card.icon) {
            AlamosIcon.CLOCK -> R.drawable.suggest_timer
            AlamosIcon.CHECK -> R.drawable.suggest_power
            else -> R.drawable.suggest_skills
        })
        title.text = card.title
        body.text = card.body
        contentDescription = context.getString(R.string.task_suggestion, card.title, card.body)
    }

    private fun line(role: TextRole, color: Int) = AlamosText(context, role, color).apply {
        maxLines = 1
        ellipsize = TextUtils.TruncateAt.END
    }

    private companion object {
        const val PEEK_DP = Space.S8
        const val INSET_DP = Space.S12
    }
}
