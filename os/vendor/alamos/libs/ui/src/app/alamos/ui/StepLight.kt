package app.alamos.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.Shader
import app.alamos.ui.tokens.Motion
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Role
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/** The two ribbons pass behind one fixed glint. The complete mark fits the original icon slot. */
internal class StepLight {
    private val field = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(10f, 8f, 13f, intArrayOf(Role.TINT_SOFT, Role.TINT_RAISED, Role.TINT),
            floatArrayOf(0f, 0.65f, 1f), Shader.TileMode.CLAMP)
    }
    private val ribbon = Paint(Paint.ANTI_ALIAS_FLAG)
    private val glint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Palette.WHITE }
    private val disc = Path().apply { addCircle(12f, 12f, 10f, Path.Direction.CW) }
    private val wave = Path()
    private val star = Path().apply {
        moveTo(0f, -3.5f)
        quadTo(0.6f, -0.65f, 3.1f, 0f)
        quadTo(0.6f, 0.65f, 0f, 3.5f)
        quadTo(-0.6f, 0.65f, -3.1f, 0f)
        quadTo(-0.6f, -0.65f, 0f, -3.5f)
        close()
    }

    fun draw(canvas: Canvas, width: Int, height: Int, elapsedMs: Float) {
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        val angle = 2 * PI * ((elapsedMs % Motion.STEP_LIGHT_MS) / Motion.STEP_LIGHT_MS)
        val rise = sin(angle).toFloat()
        val drift = cos(angle).toFloat()
        val outer = canvas.save()
        canvas.translate((width - side) / 2f, (height - side) / 2f)
        canvas.scale(side / 24f, side / 24f)
        canvas.drawCircle(12f, 12f, 10.5f, field)
        val inside = canvas.save()
        canvas.clipPath(disc)
        canvas.rotate(-27f + 12f * drift, 12f, 12f)
        wave.rewind()
        wave.moveTo(-2f, 14f + 3f * rise)
        wave.cubicTo(4f, 2f + 4f * drift, 16f, 21f - 5f * rise, 26f, 6f)
        wave.cubicTo(19f, 24f - 4f * rise, 7f, 7f + 3f * drift, -2f, 19f)
        wave.close()
        ribbon.color = Role.TINT_QUIET
        canvas.drawPath(wave, ribbon)
        wave.rewind()
        wave.moveTo(-1f, 9f - 2f * rise)
        wave.cubicTo(9f, 19f, 14f + 3f * drift, 0f, 26f, 8f + 2f * rise)
        wave.cubicTo(14f, 5f + 2f * rise, 10f, 22f, -1f, 12f)
        wave.close()
        ribbon.color = Palette.WHITE
        ribbon.alpha = 125
        canvas.drawPath(wave, ribbon)
        canvas.restoreToCount(inside)
        canvas.translate(15f + 1.2f * drift, 8f + rise)
        val scale = 0.93f + 0.14f * drift
        canvas.scale(scale, scale)
        canvas.drawPath(star, glint)
        canvas.restoreToCount(outer)
    }
}
