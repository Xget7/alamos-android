package app.alamos.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.view.View
import app.alamos.ui.tokens.Size

enum class AlamosIcon {
    CLOSE, SEND, STOP, VOICE, KEYBOARD, DISCARD, MIC_OFF, LOCK, CHECK,
    MAIL, CALENDAR, NOTES, CAMERA, PHOTOS, BROWSER, FILES, PERSON, PAUSE, PAPER_PLANE, CLOCK, MIC,
    BRAIN, APPS, PHONE, WAKE_AGENT, COMPOSE, MENU, HOME, CHAT, GRID, PLUS, SEARCH, SETTINGS, HOME_FILLED, GRID_FILLED, CHEVRON_DOWN, CHEVRON_UP,
}

internal class IconShape(private val context: Context) {
    private val path = Path()
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private var icon = AlamosIcon.CLOSE

    fun trace(icon: AlamosIcon, width: Int, height: Int, sizeDp: Int = Size.ICON) =
        traceAt(icon, width / 2f, height / 2f, context.dp(sizeDp.toFloat()))

    fun traceAt(icon: AlamosIcon, centerX: Float, centerY: Float, sizePx: Float) {
        this.icon = icon
        val unit = sizePx / GRID
        line.strokeWidth = STROKE * unit
        val left = centerX - GRID / 2 * unit
        val top = centerY - GRID / 2 * unit
        fun x(v: Float) = left + v * unit
        fun y(v: Float) = top + v * unit
        fun move(px: Float, py: Float) = path.moveTo(x(px), y(py))
        fun draw(px: Float, py: Float) = path.lineTo(x(px), y(py))
        fun line(x0: Float, y0: Float, x1: Float, y1: Float) {
            move(x0, y0)
            draw(x1, y1)
        }
        fun trail(vararg points: Float) {
            move(points[0], points[1])
            for (i in 2 until points.size step 2) draw(points[i], points[i + 1])
        }
        fun curve(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) =
            path.cubicTo(x(x1), y(y1), x(x2), y(y2), x(x3), y(y3))
        fun box(l: Float, t: Float, r: Float, b: Float, corner: Float) =
            path.addRoundRect(x(l), y(t), x(r), y(b), corner * unit, corner * unit, Path.Direction.CW)
        fun circle(cx: Float, cy: Float, r: Float) = path.addCircle(x(cx), y(cy), r * unit, Path.Direction.CW)
        fun arc(cx: Float, cy: Float, r: Float, from: Float, sweep: Float) =
            path.addArc(x(cx - r), y(cy - r), x(cx + r), y(cy + r), from, sweep)
        path.rewind()
        when (icon) {
            AlamosIcon.CHEVRON_DOWN -> trail(5f, 9f, 12f, 16f, 19f, 9f)
            AlamosIcon.CHEVRON_UP -> trail(5f, 15f, 12f, 8f, 19f, 15f)
            AlamosIcon.MENU -> {
                line(3f, 8f, 21f, 8f)
                line(3f, 15f, 15f, 15f)
            }
            AlamosIcon.HOME, AlamosIcon.HOME_FILLED -> {
                trail(3.5f, 10.5f, 12f, 3.5f, 20.5f, 10.5f, 20.5f, 20f, 14.5f, 20f, 14.5f, 14f, 9.5f, 14f, 9.5f, 20f, 3.5f, 20f)
                path.close()
            }
            AlamosIcon.CHAT -> {
                move(5f, 16.5f)
                curve(0.5f, 13f, 2f, 6f, 7.5f, 5.5f)
                curve(10f, 1f, 16f, 2f, 17.5f, 5.5f)
                curve(23.5f, 6f, 24f, 14f, 19.5f, 16f)
                curve(18f, 20.5f, 13f, 21f, 9.5f, 18.5f)
                trail(9.5f, 18.5f, 5f, 21f, 5f, 16.5f)
                move(8f, 12f)
                curve(9f, 9.5f, 11f, 10f, 12f, 12f)
                curve(13.5f, 9.5f, 15.5f, 9.5f, 16.5f, 11.5f)
            }
            AlamosIcon.GRID, AlamosIcon.GRID_FILLED -> {
                for (left in listOf(3f, 14f)) for (top in listOf(4f, 14f))
                    box(left, top, left + 7f, top + 6f, 2f)
            }
            AlamosIcon.PLUS -> {
                line(3f, 12f, 21f, 12f)
                line(12f, 3f, 12f, 21f)
            }
            AlamosIcon.SEARCH -> {
                circle(10f, 10f, 6.8f)
                line(15f, 15f, 21f, 21f)
            }
            AlamosIcon.SETTINGS -> {
                trail(10f, 2f, 14f, 2f, 15f, 4.5f, 18f, 5f, 20.5f, 8f, 19.5f, 11f,
                    21f, 14f, 19f, 18f, 16f, 18.5f, 14f, 21f, 10f, 21f, 8f, 18.5f,
                    5f, 18f, 3f, 14f, 4.5f, 11f, 3.5f, 8f, 6f, 5f, 9f, 4.5f)
                path.close()
                circle(12f, 11.7f, 3.5f)
            }
            AlamosIcon.CLOSE -> {
                line(7f, 7f, 17f, 17f)
                line(17f, 7f, 7f, 17f)
            }
            AlamosIcon.SEND -> {
                line(12f, 18f, 12f, 6f)
                trail(7f, 11f, 12f, 6f, 17f, 11f)
            }
            AlamosIcon.STOP -> box(4.8f, 4.8f, 19.2f, 19.2f, 4.8f)
            AlamosIcon.VOICE -> {
                line(4f, 10.2f, 4f, 13.8f)
                line(8f, 7f, 8f, 17f)
                line(12f, 4f, 12f, 20f)
                line(16f, 8f, 16f, 16f)
                line(20f, 10f, 20f, 14f)
            }
            AlamosIcon.WAKE_AGENT -> {
                move(10f, 3f)
                curve(11.4f, 9.3f, 12.7f, 10.6f, 18f, 12f)
                curve(12.7f, 13.4f, 11.4f, 14.7f, 10f, 21f)
                curve(8.6f, 14.7f, 7.3f, 13.4f, 2f, 12f)
                curve(7.3f, 10.6f, 8.6f, 9.3f, 10f, 3f)
                path.close()
                trail(19f, 2f, 20f, 5f, 23f, 6f, 20f, 7f, 19f, 10f, 18f, 7f, 15f, 6f, 18f, 5f)
                path.close()
            }
            AlamosIcon.COMPOSE -> {
                move(12f, 5f)
                draw(6f, 5f)
                curve(4.3f, 5f, 3.5f, 5.8f, 3.5f, 7.5f)
                draw(3.5f, 18f)
                curve(3.5f, 19.6f, 4.4f, 20.5f, 6f, 20.5f)
                draw(16.5f, 20.5f)
                curve(18.2f, 20.5f, 19f, 19.7f, 19f, 18f)
                draw(19f, 13f)
                trail(9f, 15.5f, 10f, 11.8f, 18.7f, 3.1f, 21.3f, 5.7f, 12.6f, 14.4f)
                path.close()
            }
            AlamosIcon.KEYBOARD -> {
                box(2.6f, 6.2f, 21.4f, 17.8f, 2.5f)
                for (key in floatArrayOf(6.4f, 9.8f, 13.2f)) line(key, 10.3f, key, 10.3f)
                line(16.6f, 10.3f, 17.8f, 10.3f)
                line(9f, 14.2f, 15f, 14.2f)
            }
            AlamosIcon.DISCARD -> {
                line(4.6f, 6.4f, 19.4f, 6.4f)
                trail(9f, 6.4f, 9f, 4.4f, 15f, 4.4f, 15f, 6.4f)
                move(7f, 6.4f)
                draw(7f, 17f)
                path.arcTo(x(7f), y(15f), x(11f), y(19f), 180f, -90f, false)
                draw(15f, 19f)
                path.arcTo(x(13f), y(15f), x(17f), y(19f), 90f, -90f, false)
                draw(17f, 6.4f)
                line(10.3f, 10.2f, 10.3f, 15.2f)
                line(13.7f, 10.2f, 13.7f, 15.2f)
            }
            AlamosIcon.MIC_OFF -> {
                box(10f, 2.2f, 14f, 11f, 2f)
                arc(12f, 8.6f, 5.8f, 10f, 160f)
                line(12f, 14.4f, 12f, 20.4f)
                line(3.8f, 2.8f, 20.2f, 19.8f)
            }
            AlamosIcon.LOCK -> {
                box(5.5f, 10.5f, 18.5f, 20f, 2.5f)
                trail(8.5f, 10.5f, 8.5f, 8f)
                path.arcTo(x(8.5f), y(4.5f), x(15.5f), y(11.5f), 180f, 180f, false)
                draw(15.5f, 10.5f)
            }
            AlamosIcon.CHECK -> trail(5f, 12.5f, 9.5f, 17f, 19f, 7.5f)
            AlamosIcon.MAIL -> {
                box(3.17f, 5.93f, 20.83f, 18.62f, 2.3f)
                trail(3.54f, 7.77f, 12f, 13.47f, 20.46f, 7.77f)
            }
            AlamosIcon.CALENDAR -> {
                box(3.72f, 5.56f, 20.28f, 20.46f, 2.3f)
                line(8.5f, 3.54f, 8.5f, 7.58f)
                line(15.5f, 3.54f, 15.5f, 7.58f)
                line(3.72f, 10.34f, 20.28f, 10.34f)
            }
            AlamosIcon.NOTES -> {
                box(5.01f, 3.72f, 18.99f, 20.65f, 2.58f)
                line(8.69f, 9.06f, 15.31f, 9.06f)
                line(8.69f, 12.74f, 15.31f, 12.74f)
                line(8.69f, 16.42f, 12.37f, 16.42f)
            }
            AlamosIcon.CAMERA -> {
                move(7.58f, 7.95f)
                draw(8.87f, 5.56f)
                draw(15.13f, 5.56f)
                draw(16.42f, 7.95f)
                draw(19.18f, 7.95f)
                path.arcTo(x(18.26f), y(7.95f), x(20.1f), y(9.79f), 270f, 90f, false)
                draw(20.1f, 18.07f)
                path.arcTo(x(18.26f), y(17.15f), x(20.1f), y(18.99f), 0f, 90f, false)
                draw(4.82f, 18.99f)
                path.arcTo(x(3.9f), y(17.15f), x(5.74f), y(18.99f), 90f, 90f, false)
                draw(3.9f, 8.87f)
                path.arcTo(x(3.9f), y(7.95f), x(5.74f), y(9.79f), 180f, 90f, false)
                path.close()
                circle(12f, 13.1f, 3.5f)
            }
            AlamosIcon.PHOTOS -> {
                box(3.72f, 4.82f, 20.28f, 19.18f, 2.3f)
                trail(4.27f, 16.23f, 9.61f, 11.26f, 13.1f, 14.39f, 15.5f, 12.37f, 19.73f, 15.68f)
            }
            AlamosIcon.BROWSER -> {
                circle(12f, 12f, 8.28f)
                arc(21.38f, 12f, 12.51f, 138.6f, 82.8f)
                arc(2.62f, 12f, 12.51f, -41.4f, 82.8f)
                line(3.72f, 12f, 20.28f, 12f)
            }
            AlamosIcon.FILES -> {
                move(3.72f, 7.77f)
                path.arcTo(x(3.72f), y(6.39f), x(6.48f), y(9.15f), 180f, 90f, false)
                draw(10.53f, 6.39f)
                draw(12.37f, 9.24f)
                draw(19.08f, 9.24f)
                path.arcTo(x(17.7f), y(9.24f), x(20.46f), y(12f), 270f, 90f, false)
                draw(20.46f, 17.06f)
                path.arcTo(x(17.7f), y(15.68f), x(20.46f), y(18.44f), 0f, 90f, false)
                draw(5.1f, 18.44f)
                path.arcTo(x(3.72f), y(15.68f), x(6.48f), y(18.44f), 90f, 90f, false)
                path.close()
            }
            AlamosIcon.PERSON -> {
                circle(12f, 8f, 3.1f)
                arc(12f, 22.4f, 7.9f, 205f, 130f)
            }
            AlamosIcon.PAUSE -> {
                box(6.6f, 5f, 10.4f, 19f, 1.6f)
                box(13.6f, 5f, 17.4f, 19f, 1.6f)
            }
            AlamosIcon.PAPER_PLANE -> {
                move(3.6f, 4.4f)
                draw(21f, 12f)
                draw(3.6f, 19.6f)
                draw(3.6f, 13.7f)
                draw(14.2f, 12f)
                draw(3.6f, 10.3f)
                path.close()
            }
            AlamosIcon.CLOCK -> {
                circle(12f, 12f, 8.28f)
                trail(12f, 7.4f, 12f, 12f, 15.2f, 14f)
            }
            AlamosIcon.MIC -> {
                box(9f, 3f, 15f, 14f, 3f)
                arc(12f, 11f, 6.6f, 0f, 180f)
                line(12f, 17.6f, 12f, 21f)
            }
            AlamosIcon.BRAIN -> {
                move(12f, 18f)
                draw(12f, 5f)
                move(15f, 13f)
                curve(13.22f, 12.48f, 12f, 10.85f, 12f, 9f)
                curve(12f, 10.85f, 10.78f, 12.48f, 9f, 13f)
                move(17.71f, 6.29f)
                curve(18.24f, 5.18f, 18.04f, 3.86f, 17.2f, 2.96f)
                curve(16.35f, 2.05f, 15.05f, 1.76f, 13.9f, 2.21f)
                curve(12.75f, 2.66f, 12f, 3.77f, 12f, 5f)
                curve(12f, 3.77f, 11.25f, 2.66f, 10.1f, 2.21f)
                curve(8.95f, 1.76f, 7.65f, 2.05f, 6.8f, 2.96f)
                curve(5.96f, 3.86f, 5.76f, 5.18f, 6.29f, 6.29f)
                move(18f, 5.12f)
                curve(19.19f, 5.43f, 20.17f, 6.27f, 20.66f, 7.39f)
                curve(21.16f, 8.52f, 21.1f, 9.81f, 20.52f, 10.9f)
                move(18f, 18f)
                curve(19.81f, 18f, 21.4f, 16.78f, 21.87f, 15.04f)
                curve(22.33f, 13.29f, 21.57f, 11.44f, 20f, 10.54f)
                move(19.97f, 17.48f)
                curve(20.16f, 18.96f, 19.51f, 20.42f, 18.29f, 21.27f)
                curve(17.07f, 22.13f, 15.47f, 22.23f, 14.15f, 21.54f)
                curve(12.83f, 20.85f, 12f, 19.49f, 12f, 18f)
                curve(12f, 19.49f, 11.17f, 20.85f, 9.85f, 21.54f)
                curve(8.53f, 22.23f, 6.93f, 22.13f, 5.71f, 21.27f)
                curve(4.49f, 20.42f, 3.84f, 18.96f, 4.03f, 17.48f)
                move(6f, 18f)
                curve(4.19f, 18f, 2.6f, 16.78f, 2.13f, 15.04f)
                curve(1.67f, 13.29f, 2.43f, 11.44f, 4f, 10.54f)
                move(6f, 5.12f)
                curve(4.81f, 5.43f, 3.83f, 6.27f, 3.34f, 7.39f)
                curve(2.84f, 8.52f, 2.9f, 9.81f, 3.48f, 10.89f)
            }
            AlamosIcon.APPS -> {
                box(4.5f, 4.5f, 10.5f, 10.5f, 1.6f)
                box(13.5f, 4.5f, 19.5f, 10.5f, 1.6f)
                box(4.5f, 13.5f, 10.5f, 19.5f, 1.6f)
                box(13.5f, 13.5f, 19.5f, 19.5f, 1.6f)
            }
            AlamosIcon.PHONE -> {
                box(6.5f, 3f, 17.5f, 21f, 2.6f)
                line(10.6f, 17.6f, 13.4f, 17.6f)
            }
        }
    }

    fun draw(canvas: Canvas, color: Int, shader: Shader? = null) {
        val paint = if (icon in FILLED) fill else line
        paint.color = color
        paint.shader = shader
        canvas.drawPath(path, paint)
    }

    private companion object {
        const val GRID = 24f
        const val STROKE = 2f
        val FILLED = setOf(AlamosIcon.HOME_FILLED, AlamosIcon.GRID_FILLED, AlamosIcon.WAKE_AGENT, AlamosIcon.STOP, AlamosIcon.PAUSE, AlamosIcon.PAPER_PLANE)
    }
}

class AlamosIconView(context: Context, private val sizeDp: Int = Size.ICON) : View(context) {
    private val shape = IconShape(context)
    private var icon = AlamosIcon.CLOSE
    private var color = 0

    fun show(icon: AlamosIcon, color: Int) {
        this.icon = icon
        this.color = color
        shape.trace(icon, width, height, sizeDp)
        invalidate()
    }

    fun tint(color: Int) {
        if (color == this.color) return
        this.color = color
        invalidate()
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val size = context.dp(sizeDp)
        setMeasuredDimension(resolveSize(size, widthSpec), resolveSize(size, heightSpec))
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) = shape.trace(icon, w, h, sizeDp)

    override fun onDraw(canvas: Canvas) = shape.draw(canvas, color)
}

class AlamosIconPainter(context: Context) {
    private val shape = IconShape(context)

    fun place(icon: AlamosIcon, centerX: Float, centerY: Float, sizePx: Float) = shape.traceAt(icon, centerX, centerY, sizePx)

    fun draw(canvas: Canvas, color: Int) = shape.draw(canvas, color)
}
