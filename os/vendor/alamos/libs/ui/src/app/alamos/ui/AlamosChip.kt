package app.alamos.ui

import android.content.Context
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import app.alamos.ui.tokens.Palette
import app.alamos.ui.tokens.Radius
import app.alamos.ui.tokens.Size
import app.alamos.ui.tokens.Space
import app.alamos.ui.tokens.TextRole
import app.alamos.ui.tokens.Tone

class AlamosChip(context: Context) : AlamosText(context, TextRole.CAPTION, Palette.WHITE) {
    private val shape = GradientDrawable().apply { cornerRadius = context.dp(Radius.FULL.toFloat()) }
    private val dot = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setSize(context.dp(Size.DOT), context.dp(Size.DOT))
    }

    init {
        gravity = Gravity.CENTER
        maxLines = 1
        minHeight = context.dp(Size.CHIP)
        setPadding(context.dp(Space.S8), 0, context.dp(Space.S8), 0)
        background = shape
        compoundDrawablePadding = context.dp(Space.S4)
    }

    fun show(label: CharSequence, tone: Tone, dotColor: Int? = tone.on) {
        setTextColor(tone.on)
        shape.setColor(tone.fill)
        if (dotColor != null) dot.setColor(dotColor)
        setCompoundDrawablesRelativeWithIntrinsicBounds(if (dotColor != null) dot else null, null, null, null)
        text = label
    }
}
