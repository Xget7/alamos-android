package app.alamos.keyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import app.alamos.keyboard.domain.Shift
import app.alamos.ui.dp
import app.alamos.ui.tokens.Size

internal class KeyGlyph(private val context: Context) {
    enum class Shape { SHIFT, DELETE, RETURN }

    private val path = Path()
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val solid = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL_AND_STROKE
        strokeJoin = Paint.Join.ROUND
    }

    fun draw(canvas: Canvas, shape: Shape, shift: Shift, cx: Float, cy: Float, color: Int) {
        val unit = context.dp(Size.ICON_LARGE.toFloat()) / GRID
        val left = cx - unit * GRID / 2
        val top = cy - unit * GRID / 2
        fun x(v: Float) = left + v * unit
        fun y(v: Float) = top + v * unit
        line.color = color
        line.strokeWidth = STROKE * unit
        solid.color = color
        solid.strokeWidth = STROKE * unit
        path.rewind()
        when (shape) {
            Shape.SHIFT -> {
                val foot = if (shift == Shift.LOCKED) LOCKED_FOOT else FOOT
                path.moveTo(x(12f), y(3.5f))
                path.lineTo(x(20.5f), y(12f))
                path.lineTo(x(15.5f), y(12f))
                path.lineTo(x(15.5f), y(foot))
                path.lineTo(x(8.5f), y(foot))
                path.lineTo(x(8.5f), y(12f))
                path.lineTo(x(3.5f), y(12f))
                path.close()
                canvas.drawPath(path, if (shift == Shift.OFF) line else solid)
                if (shift == Shift.LOCKED) canvas.drawLine(x(8.5f), y(20f), x(15.5f), y(20f), line)
            }
            Shape.DELETE -> {
                path.moveTo(x(2.5f), y(12f))
                path.lineTo(x(8f), y(5.5f))
                path.lineTo(x(21.5f), y(5.5f))
                path.lineTo(x(21.5f), y(18.5f))
                path.lineTo(x(8f), y(18.5f))
                path.close()
                canvas.drawPath(path, line)
                canvas.drawLine(x(11.5f), y(9.5f), x(16.5f), y(14.5f), line)
                canvas.drawLine(x(16.5f), y(9.5f), x(11.5f), y(14.5f), line)
            }
            Shape.RETURN -> {
                path.moveTo(x(19f), y(5f))
                path.lineTo(x(19f), y(15f))
                path.lineTo(x(5f), y(15f))
                path.moveTo(x(9.5f), y(10.5f))
                path.lineTo(x(5f), y(15f))
                path.lineTo(x(9.5f), y(19.5f))
                canvas.drawPath(path, line)
            }
        }
    }

    private companion object {
        const val GRID = 24f
        const val STROKE = 1.75f
        const val FOOT = 19.5f
        const val LOCKED_FOOT = 16f
    }
}
