package app.alamos.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Tones

fun Context.cardBackground(cornerDp: Int = Radius.R24, fill: Int = Tones.quiet.fill) = GradientDrawable().apply {
    cornerRadius = dp(cornerDp.toFloat())
    setColor(fill)
    setStroke(dp(Size.HAIRLINE), Palette.LINE)
}
