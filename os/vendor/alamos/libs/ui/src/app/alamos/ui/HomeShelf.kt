package app.alamos.ui

/** Top of the expanded taskbar in screen pixels, shared by the two launcher windows. */
object HomeShelf {
    private var top: Int? = null
    private val listeners = mutableSetOf<(Int?) -> Unit>()

    fun show(next: Int?) {
        if (top == next) return
        top = next
        listeners.forEach { it(top) }
    }

    fun attach(listener: (Int?) -> Unit) {
        listeners.add(listener)
        listener(top)
    }

    fun detach(listener: (Int?) -> Unit) {
        listeners.remove(listener)
    }
}
