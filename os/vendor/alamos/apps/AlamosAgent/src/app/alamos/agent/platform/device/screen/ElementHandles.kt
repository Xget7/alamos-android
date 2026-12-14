package app.alamos.agent.platform.device.screen

internal class ElementHandles<N : Any> {
    private var next = 0
    private var handles: Map<N, Int> = emptyMap()

    @Volatile
    var shown: Map<Int, N> = emptyMap()
        private set

    fun clear() {
        handles = emptyMap()
        shown = emptyMap()
    }

    fun take(found: Sequence<N>): List<Pair<Int, N>> {
        val previous = handles
        val taken = found.map { node -> (previous[node] ?: next++) to node }.toList()
        handles = taken.associate { (handle, node) -> node to handle }
        shown = taken.toMap()
        return taken
    }
}
