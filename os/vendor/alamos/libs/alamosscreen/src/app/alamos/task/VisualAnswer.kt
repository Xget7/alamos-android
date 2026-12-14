package app.alamos.task

import android.content.Context
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import app.alamos.ui.AlamosText
import app.alamos.ui.dp
import app.alamos.ui.spring
import app.alamos.ui.tokens.Motion
import app.alamos.ui.motionEnabled
import app.alamos.ui.tokens.AssistantColors
import app.alamos.ui.tokens.TextRole

internal class VisualAnswer(context: Context, private val openLink: (String) -> Unit) : LinearLayout(context) {
    private var shown = emptyList<AnswerBlock>()
    init { orientation = VERTICAL }

    fun show(source: String) {
        val blocks = AnswerBlocks.parse(source)
        blocks.forEachIndexed { index, block ->
            val old = shown.getOrNull(index)
            if (old == block) return@forEachIndexed
            val previous = getChildAt(index)
            if (old is AnswerBlock.Prose && block is AnswerBlock.Prose && previous is AlamosText) {
                setInline(previous, block.text)
                return@forEachIndexed
            }
            val view = when (block) {
                is AnswerBlock.Prose -> label(block.text, TextRole.PROSE)
                is AnswerBlock.Item -> LinearLayout(context).apply {
                    addView(label(block.marker, TextRole.BODY, AssistantColors.ACTIVE), LayoutParams(-2, -2).apply {
                        marginEnd = context.dp(10)
                    })
                    addView(label(block.text, TextRole.PROSE), LayoutParams(0, -2, 1f))
                }
                is AnswerBlock.Quote -> label(block.text, TextRole.PROSE, AssistantColors.SECONDARY).apply {
                    setPaddingRelative(context.dp(16), 0, 0, 0)
                }
                is AnswerBlock.Code -> AlamosText(context, TextRole.STATUS, AssistantColors.INK).apply {
                    text = block.text
                    typeface = Typeface.MONOSPACE
                    setTextIsSelectable(true)
                    val pad = context.dp(12)
                    setPadding(pad, pad, pad, pad)
                    background = fill(AssistantColors.SURFACE, 10)
                }
                is AnswerBlock.Heading -> label(block.text, when (block.level) {
                    1 -> TextRole.TITLE
                    2 -> TextRole.SUBTITLE
                    else -> TextRole.BODY
                }).apply { isAccessibilityHeading = true }
                is AnswerBlock.Table -> table(block)
            }
            if (previous != null) removeViewAt(index)
            addView(view, index, LayoutParams(-1, -2).apply { topMargin = context.dp(when { index == 0 -> 0; block is AnswerBlock.Item -> 4; else -> 12 }) })
            if (isShown && motionEnabled() && old == null) {
                view.alpha = 0.45f
                view.translationY = context.dp(6f)
                view.animate().alpha(1f).translationY(0f).spring(Motion.medium).start()
            }
        }
        if (childCount > blocks.size) removeViews(blocks.size, childCount - blocks.size)
        shown = blocks
    }

    private fun label(value: String, role: TextRole, color: Int = AssistantColors.INK) =
        AlamosText(context, role, color).apply { setInline(this, value) }

    private fun fill(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = context.dp(radius.toFloat())
    }

    private fun table(data: AnswerBlock.Table): LinearLayout {
        val group = LinearLayout(context).apply { orientation = VERTICAL }
        if (data.visual) {
            val product = data.headers.size == 4
            val cols = if (product || resources.configuration.fontScale > 1.25f || resources.configuration.screenWidthDp < 340) 2 else 3
            for (items in data.rows.chunked(cols)) {
                val row = LinearLayout(context)
                for (item in items) {
                    val (symbol, title, detail) = item
                    val price = item.getOrNull(3)
                    val alignment = if (product) Gravity.START else Gravity.CENTER
                    val tile = LinearLayout(context).apply {
                        orientation = VERTICAL
                        gravity = Gravity.CENTER_HORIZONTAL
                        contentDescription = item.drop(1).joinToString(", ")
                        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
                        val art = illustrations[symbol.replace("\uFE0F", "")]
                        val picture = if (art == null) label(symbol, TextRole.NUMERAL).apply { gravity = Gravity.CENTER }
                        else ImageView(context).apply {
                            setImageResource(art)
                            scaleType = ImageView.ScaleType.FIT_CENTER
                            clipToOutline = true
                            if (!symbol.startsWith("sample:")) setPadding(context.dp(13), context.dp(13), context.dp(13), context.dp(13))
                        }
                        picture.background = fill(AssistantColors.SURFACE, 16)
                        addView(picture, LayoutParams(-1, context.dp(if (product) 134 else 85)))
                        addView(label(title, TextRole.LABEL).apply { gravity = alignment }, LayoutParams(-1, -2).apply { topMargin = context.dp(8) })
                        addView(label(detail, TextRole.CAPTION, AssistantColors.SECONDARY).apply { gravity = alignment }, LayoutParams(-1, -2))
                        if (price != null) addView(label(price, TextRole.LABEL), LayoutParams(-1, -2).apply { topMargin = context.dp(4) })
                        for (i in 0 until childCount) getChildAt(i).importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    row.addView(tile, weighted())
                }
                repeat(cols - items.size) { row.addView(View(context), weighted()) }
                group.addView(row, LayoutParams(-1, -2).apply { bottomMargin = context.dp(12) })
            }
            return group
        }
        val values = data.quantities()
        val max = values?.maxOrNull() ?: 0.0
        for ((index, cells) in (listOf(data.headers) + data.rows).withIndex()) {
            val row = LinearLayout(context)
            cells.forEach { cell -> row.addView(label(cell, if (index == 0) TextRole.CAPTION else TextRole.LABEL,
                if (index == 0) AssistantColors.SECONDARY else AssistantColors.INK), weighted()) }
            group.addView(row, LayoutParams(-1, -2).apply { topMargin = context.dp(if (index == 0) 0 else 12) })
            if (values != null && index > 0 && max > 0) {
                val track = LinearLayout(context).apply { weightSum = 1f; background = fill(AssistantColors.GRAPHITE, 4) }
                track.addView(View(context).apply { background = fill(AssistantColors.INK, 4) },
                    LayoutParams(0, -1, (values[index - 1] / max).toFloat()))
                group.addView(track, LayoutParams(-1, context.dp(5)).apply { topMargin = context.dp(5) })
            }
        }
        return group
    }

    private fun weighted() = LayoutParams(0, -2, 1f).apply { setMargins(context.dp(3), 0, context.dp(3), 0) }

    private fun setInline(view: AlamosText, value: String) {
        val result = SpannableStringBuilder()
        var end = 0
        var linked = false
        for (match in AnswerBlocks.inline.findAll(value)) {
            result.append(value, end, match.range.first)
            val start = result.length
            val group = (1..6).first { match.groups[it] != null }
            result.append(match.groupValues[group])
            val span = when (group) {
                1 -> android.text.style.TypefaceSpan("monospace")
                2, 3 -> StyleSpan(Typeface.BOLD)
                4, 5 -> StyleSpan(Typeface.ITALIC)
                else -> {
                    linked = true
                    val url = match.groupValues[7]
                    object : android.text.style.URLSpan(url) {
                        override fun onClick(widget: View) = openLink(url)
                    }
                }
            }
            result.setSpan(span, start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            if (group == 1) result.setSpan(android.text.style.ForegroundColorSpan(AssistantColors.ACTIVE),
                start, result.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            end = match.range.last + 1
        }
        view.movementMethod = if (linked) android.text.method.LinkMovementMethod.getInstance() else null
        view.setLinkTextColor(AssistantColors.ACTIVE)
        view.text = if (end == 0) value else result.append(value, end, value.length)
    }

    private companion object {
        val illustrations = mapOf(
            "sample:headphones" to R.drawable.sample_headphones, "sample:backpack" to R.drawable.sample_backpack,
            "sample:camera" to R.drawable.sample_camera, "sample:watch" to R.drawable.sample_watch,
            "🎧" to R.drawable.item_headphone, "🎒" to R.drawable.item_backpack,
            "📷" to R.drawable.item_camera, "💻" to R.drawable.item_laptop,
            "👟" to R.drawable.item_running_shoe, "⌚" to R.drawable.item_watch,
            "🕶" to R.drawable.item_sunglasses, "📓" to R.drawable.item_notebook,
            "🧈" to R.drawable.food_butter, "🍫" to R.drawable.food_chocolate_bar,
            "🥚" to R.drawable.food_egg, "🧂" to R.drawable.food_salt, "🥛" to R.drawable.food_glass_of_milk,
            "🌽" to R.drawable.food_ear_of_corn, "🍪" to R.drawable.food_cookie, "🍯" to R.drawable.food_honey_pot,
            "🥣" to R.drawable.food_bowl_with_spoon, "🌾" to R.drawable.food_sheaf_of_rice)
    }
}
