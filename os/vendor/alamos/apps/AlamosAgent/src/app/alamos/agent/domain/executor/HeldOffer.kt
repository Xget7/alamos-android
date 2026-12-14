package app.alamos.agent.domain.executor

internal fun interface Taker<T> {
    fun take(value: T)
}

internal fun interface HeldWatcher {
    fun onHeld(held: Boolean)
}

internal class HeldOffer<T> {
    private val takers = mutableListOf<Taker<T>>()
    private val watchers = mutableListOf<HeldWatcher>()
    private var untaken: T? = null
    private var held = false

    fun attach(taker: Taker<T>): AutoCloseable {
        takers += taker
        untaken?.let { give(taker, it) }
        return AutoCloseable { takers -= taker }
    }

    fun watch(watcher: HeldWatcher): AutoCloseable {
        watchers += watcher
        watcher.onHeld(held)
        return AutoCloseable { watchers -= watcher }
    }

    fun offer(value: T) {
        untaken = value
        if (!held) {
            held = true
            tell(true)
        }
        takers.lastOrNull()?.let { give(it, value) }
    }

    fun withdraw() {
        untaken = null
        if (!held) return
        held = false
        tell(false)
    }

    private fun give(taker: Taker<T>, value: T) {
        untaken = null
        taker.take(value)
    }

    private fun tell(now: Boolean) {
        watchers.toList().forEach { it.onHeld(now) }
    }
}
