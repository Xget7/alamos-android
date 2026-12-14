package app.alamos.ui

import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.style.CharacterStyle
import android.content.Context
import app.alamos.ui.tokens.Bubble
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.tokens.Tone

class AlamosMessage(
    context: Context,
    private val fromUser: Boolean,
    tone: Tone = toneOf(fromUser),
) : AlamosText(context, if (fromUser) TextRole.BODY else TextRole.PROSE, tone.on) {
    init {
        if (fromUser) textAlignment = TEXT_ALIGNMENT_VIEW_END
    }

    private var opacity = 1f
    private val reveal = SpringValue(Motion.medium, 1f) { value ->
        opacity = value.coerceIn(0f, 1f)
        invalidate()
    }

    fun grow(next: String) {
        val start = length()
        reveal.snap(1f)
        if (!isShown || !motionEnabled() || start >= next.length) {
            text = next
            return
        }
        reveal.snap(0.55f)
        val tail = object : CharacterStyle() {
            override fun updateDrawState(paint: TextPaint) {
                paint.alpha = (paint.alpha * opacity).toInt()
            }
        }
        text = SpannableString(next).apply {
            setSpan(tail, start, length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        reveal.to(1f)
    }

    override fun onDetachedFromWindow() {
        reveal.snap(1f)
        super.onDetachedFromWindow()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        if (!fromUser || MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED) return super.onMeasure(widthSpec, heightSpec)
        val limit = (MeasureSpec.getSize(widthSpec) * Bubble.WIDTH_SHARE).toInt()
        super.onMeasure(MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST), heightSpec)
    }

}

private fun toneOf(fromUser: Boolean) = if (fromUser) AssistantColors.prompt else AssistantColors.answer
