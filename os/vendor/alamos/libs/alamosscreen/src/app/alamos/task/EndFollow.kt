package app.alamos.task

internal class EndFollow {
    var pinned = true
        private set

    private var held: String? = null

    fun pin() { pinned = true }
    fun release() { pinned = false }
    fun seen(answer: String?) { held = answer ?: held }

    fun scrolled(from: Int, to: Int, end: Int) {
        val atEnd = to >= end
        if (to < from) pinned = atEnd else if (atEnd) pinned = true
    }

    fun target(end: Int, answer: String?, top: Int?): Int {
        if (answer == null || top == null || top >= end || answer == held) return end
        held = answer
        pinned = false
        return top
    }
}
