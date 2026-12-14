package app.alamos.agent.domain.executor

internal class ImageSlots(private val capacity: Int = CAPACITY) {
    private enum class State { WAITING, HELD, RELEASED }

    private val waiting = ArrayDeque<Slot>()
    private var held = 0

    fun request(begin: (release: () -> Unit) -> Unit): Slot = Slot(begin).also { slot ->
        if (held < capacity) slot.take() else waiting.addLast(slot)
    }

    inner class Slot(private val begin: (release: () -> Unit) -> Unit) {
        private var state = State.WAITING

        fun take() {
            state = State.HELD
            held++
            begin(::release)
        }

        fun release() {
            val previous = state
            state = State.RELEASED
            when (previous) {
                State.WAITING -> waiting.remove(this)
                State.HELD -> {
                    held--
                    waiting.removeFirstOrNull()?.take()
                }
                State.RELEASED -> Unit
            }
        }
    }

    companion object {
        const val CAPACITY = 2
    }
}
