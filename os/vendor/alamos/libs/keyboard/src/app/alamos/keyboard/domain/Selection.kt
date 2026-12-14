package app.alamos.keyboard.domain

data class Selection(val start: Int, val end: Int) {
    val collapsed get() = start == end
    val first get() = minOf(start, end)
}

internal sealed interface Echo {
    fun of(from: Selection, to: Selection): Boolean

    data class Inserted(val length: Int) : Echo {
        override fun of(from: Selection, to: Selection) = to.collapsed && to.start == from.first + length
    }

    data object DeletedBack : Echo {
        override fun of(from: Selection, to: Selection) =
            to.collapsed && if (from.collapsed) to.start < from.start else to.start == from.first
    }
}
