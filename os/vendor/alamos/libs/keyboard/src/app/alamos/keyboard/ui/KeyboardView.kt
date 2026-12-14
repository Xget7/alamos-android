package app.alamos.keyboard.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RenderNode
import android.graphics.Typeface
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import app.alamos.keyboard.domain.EditorAction
import app.alamos.keyboard.domain.Key
import app.alamos.keyboard.domain.KeyGrid
import app.alamos.keyboard.domain.KeyKind
import app.alamos.keyboard.domain.KeyTouch
import app.alamos.keyboard.domain.Shift
import app.alamos.keyboard.domain.Typist
import app.alamos.ui.AlamosIcon
import app.alamos.ui.AlamosIconPainter
import app.alamos.ui.AlamosType
import app.alamos.ui.dp
import app.alamos.ui.sp
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.KeyTones
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.tokens.Tone
import kotlin.math.ceil

class KeyboardView(context: Context, private val typist: Typist) : View(context) {
    private var dark = false
    private val functionTone: Tone get() = if (dark) AssistantColors.quiet else KeyTones.function
    private val pressed: Tone get() = if (dark) AssistantColors.keyboardPressed else KeyTones.pressed

    fun useChatTheme(value: Boolean) {
        if (dark == value) return
        dark = value
        panelPaint.color = if (dark) AssistantColors.SURFACE else KeyTones.PANEL
        edgePaint.color = if (dark) AssistantColors.HAIRLINE else KeyTones.EDGE
        previewFill.color = pressed.fill
        previewInk.color = pressed.on
        previewShape.discardDisplayList()
        redraw()
    }

    private val panelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = KeyTones.PANEL }
    private val edgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = KeyTones.EDGE
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.HAIRLINE.toFloat())
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
    private val previewFill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = KeyTones.pressed.fill }
    private val previewInk = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        color = KeyTones.pressed.on
        typeface = AlamosType.face(context, TextRole.KEY_PREVIEW.weight)
        textSize = context.sp(TextRole.KEY_PREVIEW.size).toFloat()
    }
    private val keyFace = AlamosType.face(context, TextRole.KEY.weight)
    private val keySize = context.sp(TextRole.KEY.size).toFloat()
    private val layerFace = AlamosType.face(context, TextRole.KEY_LAYER.weight)
    private val layerSize = context.sp(TextRole.KEY_LAYER.size).toFloat()
    private val glyph = KeyGlyph(context)
    private val send = AlamosIconPainter(context)
    private val panel = RectF()
    private val edge = RectF()
    private val panelRadius = context.dp(KeyDrawing.PANEL_RADIUS.toFloat())
    private val preview = Path()
    private val box = RectF()
    private val density = resources.displayMetrics.density
    private val headroom = context.dp(KeyDrawing.HEADROOM)
    private val actionLabels = mapOf(
        EditorAction.GO to context.getString(R.string.key_go),
        EditorAction.SEARCH to context.getString(R.string.key_search),
        EditorAction.DONE to context.getString(R.string.key_done),
        EditorAction.NEXT to context.getString(R.string.key_next),
        EditorAction.PREVIOUS to context.getString(R.string.key_previous),
    )
    private var across = density
    private val bottomSpace = BarSpace.of(context)
    private val touch = KeyTouch()
    private val keys = RenderNode(KEYS_NODE).apply { setUseCompositingLayer(true, null) }
    private val previewShape = RenderNode(PREVIEW_NODE).apply { setUseCompositingLayer(true, null) }
    private var previewKeyWidth = Float.NaN
    private var previewLeft = 0f
    private var previewTop = 0f

    val panelTop: Int get() = headroom

    val covered: Int get() = context.dp(KeyGrid.PANEL) + bottomSpace

    init {
        typist.onChange = ::redraw
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val width = MeasureSpec.getSize(widthSpec)
        setMeasuredDimension(width, headroom + covered)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        across = w.toFloat() / KeyGrid.WIDTH
        panel.set(0f, headroom.toFloat(), w.toFloat(), h + panelRadius)
        val line = edgePaint.strokeWidth
        edge.set(-line, headroom + line / 2f, w + line, h + panelRadius)
        val enter = typist.layer.keys.first { it.kind == KeyKind.ENTER }
        send.place(AlamosIcon.SEND, centreX(enter), centreY(enter), context.dp(Size.ICON.toFloat()))
        keys.setPosition(0, 0, w, h)
        keys.discardDisplayList()
    }

    fun redraw() {
        keys.discardDisplayList()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        cached(canvas, keys, ::drawKeys)
        val key = touch.pressed ?: return
        drawKey(canvas, key, pressed)
        if (key.kind != KeyKind.LETTER) return
        canvas.save()
        canvas.translate(previewLeft, previewTop)
        cached(canvas, previewShape) { it.drawPath(preview, previewFill) }
        canvas.restore()
        centredText(canvas, typist.label(key), centreX(key), top(key) - context.dp(KeyDrawing.PREVIEW_RISE.toFloat()) + context.dp(KeyDrawing.PREVIEW_HEAD.toFloat()) / 2f, previewInk)
    }

    private inline fun cached(canvas: Canvas, node: RenderNode, draw: (Canvas) -> Unit) {
        if (!canvas.isHardwareAccelerated) return draw(canvas)
        if (!node.hasDisplayList()) {
            draw(node.beginRecording())
            node.endRecording()
        }
        canvas.drawRenderNode(node)
    }

    private fun drawKeys(canvas: Canvas) {
        canvas.drawRoundRect(panel, panelRadius, panelRadius, panelPaint)
        canvas.drawRoundRect(edge, panelRadius, panelRadius, edgePaint)
        for (key in typist.layer.keys) drawKey(canvas, key, tone(key))
    }

    private fun drawKey(canvas: Canvas, key: Key, tone: Tone) {
        val radius = context.dp(KeyDrawing.KEY_RADIUS.toFloat())
        box.set(left(key), top(key), left(key) + key.width * across, top(key) + context.dp(key.height.toFloat()))
        fill.color = tone.fill
        canvas.drawRoundRect(box, radius, radius, fill)
        face(canvas, key, tone.on)
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        val index = event.actionIndex
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> down(event.getPointerId(index), event.getX(index), event.getY(index))
            MotionEvent.ACTION_POINTER_DOWN -> {
                release(event.eventTime)
                down(event.getPointerId(index), event.getX(index), event.getY(index))
            }
            MotionEvent.ACTION_MOVE -> slide(event)
            MotionEvent.ACTION_POINTER_UP -> if (event.getPointerId(index) == touch.finger) release(event.eventTime)
            MotionEvent.ACTION_UP -> release(event.eventTime)
            MotionEvent.ACTION_CANCEL -> follow { touch.cancel() }
        }
        return true
    }

    fun showPressed(key: Key?) = follow { touch.show(key) }

    private fun down(id: Int, x: Float, y: Float) {
        val key = keyAt(x, y)
        follow { touch.down(id, key) }
        if (key != null) performHapticFeedback(HapticFeedbackConstants.KEYBOARD_PRESS)
    }

    private fun slide(event: MotionEvent) {
        val at = event.findPointerIndex(touch.finger ?: return)
        if (at >= 0) follow { touch.slide(keyAt(event.getX(at), event.getY(at))) }
    }

    private fun release(atMs: Long) {
        follow { touch.lift() }?.let { typist.press(it, atMs) }
    }

    private inline fun <T> follow(step: () -> T): T {
        val before = touch.pressed
        val result = step()
        val key = touch.pressed
        if (key !== before) {
            if (key?.kind == KeyKind.LETTER) tracePreview(key)
            invalidate()
        }
        return result
    }

    private fun keyAt(x: Float, y: Float) = typist.layer.keyAt(x / across, (y - headroom) / density)

    private fun tone(key: Key): Tone = when {
        key.kind == KeyKind.ENTER -> if (dark) AssistantColors.primary else KeyTones.enter
        key.kind == KeyKind.SHIFT -> if (typist.shift == Shift.OFF) functionTone else if (dark) AssistantColors.primary else KeyTones.selected
        key.kind == KeyKind.DELETE || key.kind == KeyKind.LAYER -> functionTone
        else -> if (dark) AssistantColors.keyboardKey else KeyTones.letter
    }

    private fun face(canvas: Canvas, key: Key, color: Int) {
        val x = centreX(key)
        val y = centreY(key)
        when (key.kind) {
            KeyKind.LETTER -> text(canvas, typist.label(key), x, y, color, keyFace, keySize)
            KeyKind.LAYER -> text(canvas, key.label, x, y, color, layerFace, layerSize)
            KeyKind.SHIFT -> glyph.draw(canvas, KeyGlyph.Shape.SHIFT, typist.shift, x, y, color)
            KeyKind.DELETE -> glyph.draw(canvas, KeyGlyph.Shape.DELETE, Shift.OFF, x, y, color)
            KeyKind.SPACE -> Unit
            KeyKind.ENTER -> when (val action = typist.action) {
                EditorAction.SEND -> send.draw(canvas, color)
                EditorAction.NEWLINE -> glyph.draw(canvas, KeyGlyph.Shape.RETURN, Shift.OFF, x, y, color)
                else -> text(canvas, actionLabels.getValue(action), x, y, color, layerFace, layerSize)
            }
        }
    }

    private fun text(canvas: Canvas, text: String, x: Float, y: Float, color: Int, face: Typeface, size: Float) {
        ink.color = color
        ink.typeface = face
        ink.textSize = size
        centredText(canvas, text, x, y, ink)
    }

    private fun centredText(canvas: Canvas, text: String, x: Float, y: Float, paint: Paint) {
        val m = paint.fontMetrics
        canvas.drawText(text, x, y - (m.ascent + m.descent) / 2f, paint)
    }

    private fun left(key: Key) = key.x * across

    private fun top(key: Key) = headroom + context.dp(key.y.toFloat())

    private fun centreX(key: Key) = left(key) + key.width * across / 2f

    private fun centreY(key: Key) = top(key) + context.dp(key.height.toFloat()) / 2f

    private fun tracePreview(key: Key) {
        fun dp(v: Int) = context.dp(v.toFloat())
        val w = dp(KeyDrawing.PREVIEW_WIDTH)
        val keyWidth = key.width * across
        previewLeft = centreX(key) - w / 2f
        previewTop = top(key) - dp(KeyDrawing.PREVIEW_RISE)
        if (keyWidth == previewKeyWidth) return
        previewKeyWidth = keyWidth
        val head = dp(KeyDrawing.PREVIEW_HEAD)
        val keyTop = dp(KeyDrawing.PREVIEW_RISE)
        val side = (w - keyWidth) / 2f
        val h = keyTop + dp(key.height)
        val radius = dp(KeyDrawing.PREVIEW_RADIUS)
        val keyRadius = dp(KeyDrawing.KEY_RADIUS)
        val neck = dp(KeyDrawing.PREVIEW_NECK)
        val waist = head - radius
        preview.rewind()
        preview.addRoundRect(0f, 0f, w, head, radius, radius, Path.Direction.CW)
        preview.addRoundRect(side, keyTop, w - side, h, keyRadius, keyRadius, Path.Direction.CW)
        preview.moveTo(0f, waist)
        preview.lineTo(w, waist)
        preview.cubicTo(w, head + neck, w - side, keyTop - neck, w - side, keyTop + keyRadius)
        preview.lineTo(side, keyTop + keyRadius)
        preview.cubicTo(side, keyTop - neck, 0f, head + neck, 0f, waist)
        preview.close()
        previewShape.setPosition(0, 0, ceil(w).toInt(), ceil(h).toInt())
        previewShape.discardDisplayList()
    }

    private companion object {
        const val KEYS_NODE = "keys"
        const val PREVIEW_NODE = "preview"
    }
}
