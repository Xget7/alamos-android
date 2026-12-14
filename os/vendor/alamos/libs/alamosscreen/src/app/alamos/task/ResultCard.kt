package app.alamos.task

import app.alamos.ui.tokens.AssistantColors
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import app.alamos.ui.AlamosButton
import app.alamos.ui.AlamosChip
import app.alamos.ui.AlamosText
import app.alamos.ui.cardBackground
import app.alamos.ui.dp
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole

internal class ResultCard(context: Context) : LinearLayout(context) {
    val actions = ActionRow(context, fills = true)

    private val app = AlamosChip(context)
    private val note = AlamosChip(context)
    private val sign = AlamosText(context, TextRole.TITLE, AssistantColors.SECONDARY)
    private val value = AlamosText(context, TextRole.HERO, AssistantColors.INK, tabular = true)
    private val from = PlaceText(context, atEnd = false)
    private val to = PlaceText(context, atEnd = true)

    init {
        orientation = VERTICAL
        val pad = context.dp(Space.S16)
        setPadding(pad, pad, pad, pad)
        background = context.cardBackground(fill = AssistantColors.SURFACE)

        val tags = LinearLayout(context)
        tags.addView(app)
        tags.addView(View(context), LayoutParams(0, 0, 1f))
        tags.addView(note)
        addView(tags)

        val amount = LinearLayout(context)
        amount.isBaselineAligned = false
        amount.addView(sign, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(Space.S8) })
        amount.addView(value, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply { marginStart = context.dp(Space.S4) })
        addView(amount, params(Space.S16))

        val way = LinearLayout(context)
        way.gravity = Gravity.CENTER_VERTICAL
        way.addView(from)
        way.addView(
            RouteArrow(context),
            LayoutParams(0, context.dp(Size.ICON), 1f).apply { marginStart = context.dp(Space.S12); marginEnd = context.dp(Space.S12) },
        )
        way.addView(to)
        addView(way, params(Space.S8))

        addView(actions, params(Space.BETWEEN_GROUPS - AlamosButton.INSET).apply { bottomMargin = -context.dp(AlamosButton.INSET) })
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        val limit = ((MeasureSpec.getSize(widthSpec) - paddingLeft - paddingRight) * PLACE_SHARE).toInt()
        from.limit(limit)
        to.limit(limit)
        super.onMeasure(widthSpec, heightSpec)
    }

    fun show(result: RideResult, choices: List<Action>) {
        app.show(result.app, AssistantColors.quiet, dotColor = null)
        note.show(result.note, AssistantColors.quiet, dotColor = null)
        note.visibility = if (result.note.isEmpty()) GONE else VISIBLE
        sign.text = result.sign
        value.text = result.value
        from.show(result.from)
        to.show(result.to)
        actions.show(choices)
        actions.visibility = if (choices.isEmpty()) GONE else VISIBLE
    }

    private fun params(topDp: Int) =
        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply { topMargin = context.dp(topDp) }

    private companion object {
        const val PLACE_SHARE = 0.4f
    }
}

private class PlaceText(context: Context, atEnd: Boolean) : LinearLayout(context) {
    private val name = AlamosText(context, TextRole.BODY, AssistantColors.INK)
    private val detail = AlamosText(context, TextRole.LABEL, AssistantColors.SECONDARY)

    init {
        orientation = VERTICAL
        gravity = if (atEnd) Gravity.END else Gravity.START
        for (line in listOf(name, detail)) {
            line.maxLines = 1
            line.ellipsize = TextUtils.TruncateAt.END
        }
        addView(name, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
        addView(detail, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
    }

    fun limit(widthPx: Int) {
        if (name.maxWidth == widthPx) return
        name.maxWidth = widthPx
        detail.maxWidth = widthPx
    }

    fun show(place: Place) {
        name.text = place.name
        detail.text = place.detail
    }
}

private class RouteArrow(context: Context) : View(context) {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = context.dp(Size.HAIRLINE.toFloat())
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = AssistantColors.SECONDARY
    }
    private val path = Path()

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        val y = h / 2f
        val tip = context.dp(Space.S4.toFloat())
        val leftToRight = layoutDirection == LAYOUT_DIRECTION_LTR
        val end = if (leftToRight) w - paint.strokeWidth else paint.strokeWidth
        val back = if (leftToRight) -tip else tip
        path.rewind()
        path.moveTo(if (leftToRight) 0f else w.toFloat(), y)
        path.lineTo(end, y)
        path.moveTo(end + back, y - tip)
        path.lineTo(end, y)
        path.lineTo(end + back, y + tip)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.drawPath(path, paint)
    }
}
