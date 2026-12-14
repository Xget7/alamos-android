package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Outline
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.LayerDrawable
import kotlin.math.roundToInt
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.ImageView
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.SpringValue
import app.alamos.ui.motionEnabled
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.dp
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

internal class StepPhoto(context: Context, heightDp: Int) : LinearLayout(context) {
    private var ratio = 0f
    private val picture = object : ImageView(context) {
        override fun onMeasure(widthSpec: Int, heightSpec: Int) {
            if (ratio <= 0f) {
                super.onMeasure(widthSpec, heightSpec)
                return
            }
            val height = resolveSize(context.dp(heightDp), heightSpec)
            val width = resolveSize((height * ratio).roundToInt(), widthSpec)
            setMeasuredDimension(width, (width / ratio).roundToInt().coerceAtMost(height))
        }
    }
    private val unavailable = AlamosText(context, TextRole.CAPTION, AssistantColors.SECONDARY)
    private var step: StepSnapshot? = null
    private var pending: Runnable? = null
    private var revision = 0
    private var placed: Bitmap? = null
    private var change: SpringValue? = null

    init {
        orientation = VERTICAL
        picture.scaleType = ImageView.ScaleType.FIT_CENTER
        picture.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                outline.setRoundRect(0, 0, view.width, view.height, minOf(context.dp(14).toFloat(), view.width * 0.12f))
            }
        }
        picture.clipToOutline = true
        addView(picture, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        })
        unavailable.visibility = GONE
        unavailable.gravity = Gravity.CENTER
        addView(unavailable, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(Space.S8)
        })
    }

    fun show(next: StepSnapshot?) {
        if (step == next) return
        step = next
        display(next)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        display(step)
    }

    override fun onDetachedFromWindow() {
        display(null)
        super.onDetachedFromWindow()
    }

    private fun display(step: StepSnapshot?) {
        val current = ++revision
        pending?.let(decoder::remove)
        pending = null
        val bytes = step?.image
        unavailable.text = step?.let { context.getString(R.string.task_step_no_image, it.title) }
        shape(bytes?.let(::ratioOf) ?: 0f, missing = step != null)
        if (bytes == null || ratio <= 0f || !isAttachedToWindow) return clear()
        picture.contentDescription = context.getString(R.string.task_step_screenshot, step.number, step.title)
        val job = Runnable {
            val bitmap = decode(bytes)
            main.post {
                if (revision == current) {
                    pending = null
                    place(bitmap)
                }
            }
        }
        pending = job
        decoder.execute(job)
    }

    private fun shape(next: Float, missing: Boolean) {
        val shows = next > 0f
        picture.visibility = if (shows) VISIBLE else GONE
        unavailable.visibility = if (missing && !shows) VISIBLE else GONE
        if (ratio == next) return
        ratio = next
        picture.requestLayout()
    }

    private fun clear() {
        placed = null
        change?.end()
        change = null
        picture.animate().cancel()
        picture.alpha = 1f
        picture.setImageDrawable(null)
    }

    private fun place(bitmap: Bitmap?) {
        if (bitmap == null) {
            clear()
            shape(0f, missing = true)
            return
        }
        val before = placed
        placed = bitmap
        change?.end()
        change = null
        if (!picture.isLaidOut || !motionEnabled()) return picture.setImageBitmap(bitmap)
        if (before == null) {
            picture.setImageBitmap(bitmap)
            picture.alpha = 0f
            picture.animate().alpha(1f).spring(Motion.fade).start()
            return
        }
        val arriving = BitmapDrawable(resources, bitmap).apply { alpha = 0 }
        picture.setImageDrawable(LayerDrawable(arrayOf(BitmapDrawable(resources, before), arriving)))
        change = SpringValue(Motion.fade, 0f) { shown ->
            arriving.alpha = (shown * OPAQUE).roundToInt().coerceIn(0, OPAQUE)
            if (shown == SHOWN && placed === bitmap) picture.setImageBitmap(bitmap)
        }.apply { to(SHOWN) }
    }

    private companion object {
        const val MAX_EDGE_PX = 768
        const val OPAQUE = 255
        const val SHOWN = 1f
        val main = Handler(Looper.getMainLooper())
        val decoder = ThreadPoolExecutor(0, 1, 5L, TimeUnit.SECONDS, LinkedBlockingQueue<Runnable>())

        fun sizeOf(bytes: ByteArray): BitmapFactory.Options {
            val size = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, size)
            return size
        }

        fun ratioOf(bytes: ByteArray): Float {
            val size = sizeOf(bytes)
            return if (size.outWidth > 0 && size.outHeight > 0) size.outWidth.toFloat() / size.outHeight else 0f
        }

        fun decode(bytes: ByteArray): Bitmap? {
            val size = sizeOf(bytes)
            if (size.outWidth <= 0 || size.outHeight <= 0) return null
            val edge = maxOf(size.outWidth, size.outHeight)
            var sample = 1
            while (edge / sample > MAX_EDGE_PX) sample *= 2
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                inSampleSize = sample
            })
        }
    }
}
