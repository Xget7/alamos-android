package app.alamos.agent.domain.link

class CallTable<K : Any>(private val limit: Int) {
    private class Entry {
        var stop: (() -> Unit)? = null
    }

    private val open = HashMap<K, Entry>()

    @Synchronized
    fun open(call: K): Boolean {
        if (call in open || open.size >= limit) return false
        open[call] = Entry()
        return true
    }

    @Synchronized
    fun attach(call: K, stop: () -> Unit): Boolean {
        val entry = open[call] ?: return false
        entry.stop = stop
        return true
    }

    @Synchronized
    fun isOpen(call: K): Boolean = call in open

    @Synchronized
    fun finish(call: K): Boolean = open.remove(call) != null

    fun cancel(call: K, ended: () -> Unit = {}) {
        val entry = synchronized(this) { open.remove(call) } ?: return
        try { ended() } finally { entry.stop?.invoke() }
    }

    fun cancelAll() {
        val stops = synchronized(this) { open.values.mapNotNull { it.stop }.also { open.clear() } }
        stops.forEach { it() }
    }
}
