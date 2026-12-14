package app.alamos.home

import android.content.Context
import android.graphics.drawable.Drawable
import android.widget.TextView
import app.alamos.ui.AppMarks
import app.alamos.ui.AlamosType
import app.alamos.ui.adaptiveIcon
import app.alamos.ui.tokens.HomeInk
import app.alamos.ui.tokens.HomeInks
import app.alamos.ui.tokens.Palette

object HomeLook {
    private const val ICON_STATE_NAME = "alamos-icons-"
    const val ICON_STATE = ICON_STATE_NAME + ICON_SOURCES
    private const val LABEL_WEIGHT = 500

    @JvmStatic
    fun icon(context: Context, packageName: String): Drawable? = AppMarks.of(packageName)?.adaptiveIcon(context)

    @JvmStatic
    fun label(packageName: String): CharSequence? = AppMarks.of(packageName)?.name

    @JvmStatic
    fun styleLabel(label: TextView) {
        label.setTextColor(ink(label.context).label)
        label.typeface = AlamosType.face(label.context, LABEL_WEIGHT)
        label.setShadowLayer(0f, 0f, 0f, 0)
    }

    fun ink(context: Context): HomeInk {
        val theme = context.obtainStyledAttributes(intArrayOf(android.R.attr.textColorPrimary))
        val text = theme.getColor(0, Palette.INK)
        theme.recycle()
        return HomeInks.matching(text)
    }
}
