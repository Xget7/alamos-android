package app.alamos.ui

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableString
import android.text.Spanned
import android.text.style.LineHeightSpan
import android.util.SparseArray
import android.util.TypedValue
import android.widget.TextView
import app.alamos.ui.tokens.TextRole
import kotlin.math.roundToInt

fun Context.dp(value: Int): Int = (value * resources.displayMetrics.density).roundToInt()

fun Context.dp(value: Float): Float = value * resources.displayMetrics.density

fun Context.sp(value: Float): Int = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, value, resources.displayMetrics).roundToInt()

object AlamosType {
    private const val FONT = "fonts/Manrope-Variable.ttf"
    private const val WEIGHT_AXIS = "'wght' "
    const val TABULAR_FIGURES = "'tnum'"
    private val faces = SparseArray<Typeface>()

    fun face(context: Context, weight: Int): Typeface {
        faces[weight]?.let { return it }
        val face = Typeface.Builder(context.assets, FONT)
            .setFontVariationSettings(WEIGHT_AXIS + weight)
            .setWeight(weight)
            .build()
            ?: Typeface.create(Typeface.DEFAULT, weight, false)
        faces.put(weight, face)
        return face
    }
}

open class AlamosText(context: Context, role: TextRole, color: Int, tabular: Boolean = false) : TextView(context) {
    private var line: LineHeightSpan? = null
    private val oneLine = context.sp(role.line)

    init {
        setFace(role, tabular)
        setTextColor(color)
        line = LineHeightSpan.Standard(context.sp(role.line))
        text = text
    }

    override fun setText(text: CharSequence?, type: BufferType?) {
        val line = line
        if (line == null || text.isNullOrEmpty()) return super.setText(text, type)
        val lines = SpannableString(text)
        lines.setSpan(line, 0, lines.length, Spanned.SPAN_INCLUSIVE_INCLUSIVE)
        super.setText(lines, type)
    }

    override fun onMeasure(widthSpec: Int, heightSpec: Int) {
        super.onMeasure(widthSpec, heightSpec)
        if (text.isEmpty()) setMeasuredDimension(measuredWidth, resolveSize(oneLine + paddingTop + paddingBottom, heightSpec))
    }
}

fun TextView.setRole(role: TextRole, color: Int) {
    setFace(role, tabular = false)
    setLineHeight(TypedValue.COMPLEX_UNIT_SP, role.line)
    setTextColor(color)
}

private fun TextView.setFace(role: TextRole, tabular: Boolean) {
    typeface = AlamosType.face(context, role.weight)
    setTextSize(TypedValue.COMPLEX_UNIT_SP, role.size)
    letterSpacing = role.tracking
    fontFeatureSettings = if (tabular) AlamosType.TABULAR_FIGURES else null
    includeFontPadding = false
    isAllCaps = false
}
