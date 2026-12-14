package app.alamos.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path

/** Home and dock symbols share a 100-unit canvas inside the Android adaptive mask. */
internal class AppArtwork(private val icon: AlamosIcon) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private var opacity = 255

    fun draw(c: Canvas, cx: Float, cy: Float, size: Float, alpha: Int): Boolean {
        if (icon !in supported) return false
        opacity = alpha
        val saved = c.save()
        c.translate(cx - size / 2, cy - size / 2)
        c.scale(size / 100, size / 100)
        when (icon) {
            AlamosIcon.MAIL -> {
                box(c, 7, 21, 93, 80, 9, 0xffffff)
                line(c, 12, 28, 50, 56, 4, 0x2875cd)
                line(c, 50, 56, 88, 28, 4, 0x2875cd)
            }
            AlamosIcon.CALENDAR -> {
                box(c, 8, 12, 92, 32, 6, 0xda533d)
                for (x in listOf(23, 50, 77)) {
                    for (y in listOf(47, 69)) box(c, x - 5, y, x + 5, y + 9, 2, 0x322e2d)
                }
                box(c, 44, 67, 57, 80, 4, 0xda533d)
            }
            AlamosIcon.NOTES -> {
                box(c, 8, 12, 92, 30, 5, 0xf2bf37)
                for (y in listOf(44, 59, 74)) line(c, 15, y, if (y == 74) 61 else 85, y, 3, 0xa7a6a0)
            }
            AlamosIcon.CAMERA -> {
                box(c, 9, 30, 91, 78, 11, 0x303437)
                box(c, 28, 22, 57, 36, 6, 0x303437)
                disc(c, 50, 53, 18, 0xc9d3d8)
                disc(c, 50, 53, 13, 0x273a4c)
                disc(c, 46, 49, 4, 0x8aaec7)
                disc(c, 78, 40, 3, 0xf5dc99)
            }
            AlamosIcon.PHOTOS -> {
                for (color in petals) {
                    c.drawRoundRect(39f, 4f, 61f, 48f, 11f, 11f, ink(color))
                    c.rotate(45f, 50f, 50f)
                }
                disc(c, 50, 50, 6, 0xfff9dc)
            }
            AlamosIcon.BROWSER -> {
                disc(c, 50, 50, 44, 0x318bd6)
                disc(c, 50, 50, 38, 0x216ab7)
                for (tick in 0 until 12) {
                    line(c, 50, 15, 50, 20, 2, 0xe5f7ff)
                    c.rotate(30f, 50f, 50f)
                }
                triangle(c, 74, 21, 56, 56, 44, 44, 0xff6451)
                triangle(c, 26, 79, 44, 44, 56, 56, 0xffffff)
            }
            AlamosIcon.FILES -> {
                box(c, 6, 21, 46, 42, 7, 0x427bc4)
                box(c, 6, 30, 94, 78, 8, 0x427bc4)
                box(c, 6, 38, 94, 81, 8, 0x52adf0)
            }
            AlamosIcon.PERSON -> {
                disc(c, 50, 34, 15, 0xf2f0df)
                c.drawRoundRect(21f, 53f, 79f, 83f, 15f, 15f, ink(0xf2f0df))
            }
            else -> Unit
        }
        c.restoreToCount(saved)
        return true
    }

    private fun ink(rgb: Int): Paint {
        paint.color = (opacity shl 24) or rgb
        return paint
    }
    private fun box(c: Canvas, l: Int, t: Int, r: Int, b: Int, corner: Int, rgb: Int) =
        c.drawRoundRect(l.toFloat(), t.toFloat(), r.toFloat(), b.toFloat(), corner.toFloat(), corner.toFloat(), ink(rgb))
    private fun disc(c: Canvas, x: Int, y: Int, r: Int, rgb: Int) =
        c.drawCircle(x.toFloat(), y.toFloat(), r.toFloat(), ink(rgb))
    private fun line(c: Canvas, x: Int, y: Int, endX: Int, endY: Int, width: Int, rgb: Int) {
        paint.strokeWidth = width.toFloat()
        paint.strokeCap = Paint.Cap.ROUND
        c.drawLine(x.toFloat(), y.toFloat(), endX.toFloat(), endY.toFloat(), ink(rgb))
    }
    private fun triangle(c: Canvas, x: Int, y: Int, bx: Int, by: Int, dx: Int, dy: Int, rgb: Int) {
        path.rewind()
        path.moveTo(x.toFloat(), y.toFloat())
        path.lineTo(bx.toFloat(), by.toFloat())
        path.lineTo(dx.toFloat(), dy.toFloat())
        path.close()
        c.drawPath(path, ink(rgb))
    }
    private companion object {
        val supported = setOf(AlamosIcon.MAIL, AlamosIcon.CALENDAR, AlamosIcon.NOTES, AlamosIcon.CAMERA,
            AlamosIcon.PHOTOS, AlamosIcon.BROWSER, AlamosIcon.FILES, AlamosIcon.PERSON)
        val petals = intArrayOf(0xf5b83d, 0xef8642, 0xea5b49, 0xc25fa0, 0x8877b6, 0x5e9ccc, 0x65b4a0, 0x9ac350)
    }
}
