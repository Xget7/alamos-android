package app.alamos.bar

import android.content.Context
import android.graphics.Color
import android.graphics.Outline
import android.graphics.RectF
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.LinearLayout
import app.alamos.ui.GlassSource
import app.alamos.ui.GlassSurface
import app.alamos.ui.dp
import app.alamos.ui.tokens.GlassStyle
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import kotlin.math.roundToInt

internal class HearCard(context: Context, private val source: GlassSource?) : FrameLayout(context) {
    val row = LinearLayout(context)
    private val glass = GlassSurface(context)
    private val shape = RectF()
    private var whole = true
    val reach = ((context.dp(Size.TOUCH_TARGET) - context.dp(Size.BAR_ITEM)) / 2).coerceAtLeast(0)
    val faceWidth: Int get() = glass.width
    val faceHeight: Int get() = glass.height
    private val morph = object : ViewOutlineProvider() {
        override fun getOutline(view: View, outline: Outline) {
            val box = bounds()
            outline.setRoundRect(
                (box.left - view.left).roundToInt(),
                (box.top - view.top).roundToInt(),
                (box.right - view.left).roundToInt(),
                (box.bottom - view.top).roundToInt(),
                box.height() / 2,
            )
        }
    }

    init {
        clipChildren = false
        clipToPadding = false
        glass.cornerDp = Radius.FULL
        glass.outlineProvider = morph
        row.orientation = LinearLayout.HORIZONTAL
        row.gravity = Gravity.CENTER_VERTICAL
        row.clipChildren = false
        row.outlineProvider = morph
        row.outlineAmbientShadowColor = Color.TRANSPARENT
        row.outlineSpotShadowColor = Color.TRANSPARENT
        row.setPadding(reach, 0, reach, 0)
        addView(glass, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT).apply { setMargins(reach, reach, reach, reach) })
        addView(row, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    fun tint(style: GlassStyle, blurs: Boolean) {
        glass.style = style
        glass.source = if (blurs) source else null
        row.translationZ = glass.elevation
    }

    fun shape(left: Float, top: Float, right: Float, bottom: Float, fillShown: Float) {
        whole = false
        shape.set(left + reach, top + reach, right + reach, bottom + reach)
        glass.alpha = fillShown.coerceIn(0f, 1f)
        if (glass.layerType != LAYER_TYPE_HARDWARE) glass.setLayerType(LAYER_TYPE_HARDWARE, null)
        row.clipToOutline = true
        changed()
    }

    fun whole() {
        whole = true
        glass.alpha = 1f
        if (glass.layerType != LAYER_TYPE_NONE) glass.setLayerType(LAYER_TYPE_NONE, null)
        row.clipToOutline = false
        changed()
    }

    private fun bounds(): RectF =
        if (whole) shape.apply { set(glass.left.toFloat(), glass.top.toFloat(), glass.right.toFloat(), glass.bottom.toFloat()) } else shape

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(
            MeasureSpec.makeMeasureSpec(((MeasureSpec.getSize(widthSpec) - 2 * reach) * SHARE).toInt() + 2 * reach, MeasureSpec.EXACTLY),
            MeasureSpec.makeMeasureSpec(context.dp(Size.BAR_ITEM) + 2 * reach, MeasureSpec.EXACTLY),
        )
    }

    private fun changed() {
        glass.invalidateOutline()
        row.invalidateOutline()
    }

    private companion object {
        const val SHARE = 0.75f
    }
}
