package app.alamos.keyboard.ui

import android.content.Context

internal object BarSpace {
    private const val NAME = "input_method_navigation_bar_height"
    private const val TYPE = "dimen"
    private const val OWNER = "android"

    fun of(context: Context): Int {
        val id = context.resources.getIdentifier(NAME, TYPE, OWNER)
        return if (id == 0) 0 else context.resources.getDimensionPixelSize(id)
    }
}
