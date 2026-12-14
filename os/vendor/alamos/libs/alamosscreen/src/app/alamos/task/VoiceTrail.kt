package app.alamos.task

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.view.View
import app.alamos.ui.dp
import kotlin.math.min
import kotlin.math.roundToInt

internal class VoiceTrail(context: Context, ink: Int) : View(context) {
    private val trail = LevelTrail()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = ink }
    private val dot = context.dp(DOT_DP)
    private val pitch = context.dp(PITCH_DP)
    private val tallest = context.dp(TALL_DP)
    private var slides = false

    fun advance(level: Float, seconds: Float, moves: Boolean) {
        trail.step(level, seconds)
        slides = moves
        invalidate()
    }

    fun rest() {
        trail.rest()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val middle = height / 2f
        val room = min(tallest, height.toFloat()) - dot
        val radius = dot / 2f
        val shift = if (slides) trail.phase * pitch else 0f
        var age = 0
        var x = width - radius - shift
        while (x >= radius && age < trail.capacity) {
            val level = trail.level(age)
            val half = (dot + room * level) / 2f
            paint.alpha = ((REST_ALPHA + (1f - REST_ALPHA) * min(1f, level * LOUD)) * FULL_ALPHA).roundToInt()
            canvas.drawRoundRect(x - radius, middle - half, x + radius, middle + half, radius, radius, paint)
            x -= pitch
            age++
        }
    }

    private companion object {
        const val DOT_DP = 2.5f
        const val PITCH_DP = 5f
        const val TALL_DP = 24f
        const val REST_ALPHA = 0.32f
        const val LOUD = 4f
        const val FULL_ALPHA = 255
    }
}
