package app.alamos.ui.voice

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.alamos.ui.dp
import app.alamos.ui.tokens.Palette
import kotlin.math.max
import kotlin.math.min

class VoiceBars(context: Context) : View(context) {
    var ink = Palette.WHITE
        set(value) {
            if (field == value) return
            field = value
            paint.color = value
            invalidate()
        }

    private val levels = VoiceLevels()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val barWidth = context.dp(BAR_DP)
    private val widest = context.dp(PITCH_DP)
    private val tallest = context.dp(TALL_DP)
    private var pitch = widest

    val count get() = levels.count

    fun advance(level: Float, seconds: Float, moves: Boolean) {
        levels.step(level, seconds, moves)
        invalidate()
    }

    fun rest() {
        levels.rest()
        invalidate()
    }

    fun centerX(index: Int): Float = (width - span()) / 2f + barWidth / 2f + index * pitch

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        setMeasuredDimension(
            resolveSize((widest * (count - 1) + barWidth).toInt(), widthSpec),
            resolveSize(tallest.toInt(), heightSpec),
        )
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        pitch = if (count > 1) min(widest, (w - barWidth) / (count - 1)) else widest
    }

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        val room = min(tallest, height.toFloat()) - barWidth
        val radius = barWidth / 2f
        for (i in 0 until count) {
            val half = max(barWidth, barWidth + room * levels.height(i)) / 2f
            val x = centerX(i)
            canvas.drawRoundRect(x - radius, middle - half, x + radius, middle + half, radius, radius, paint)
        }
    }

    private fun span() = pitch * (count - 1) + barWidth

    private companion object {
        const val BAR_DP = 2.5f
        const val PITCH_DP = 6f
        const val TALL_DP = 22f
    }
}
