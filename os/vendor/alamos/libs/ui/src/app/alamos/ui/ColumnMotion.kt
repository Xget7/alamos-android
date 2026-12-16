package app.alamos.ui

import kotlin.math.max

/** The place of one row in a column. */
internal data class ColumnSpan(val top: Int, val height: Int)

/** The slides of one layout of a column, from the first row to the last row. */
internal class ColumnMotion(private val scrolled: Int) {
    private var grown = 0

    /**
     * How far from its new place the next row starts its slide.
     * A row moves down with the end of a row that grows above it, because a slide draws it over the text of that row.
     */
    fun slide(from: ColumnSpan, to: ColumnSpan): Int {
        val by = from.top - to.top + grown - scrolled
        grown += max(0, to.height - from.height)
        return by
    }
}
