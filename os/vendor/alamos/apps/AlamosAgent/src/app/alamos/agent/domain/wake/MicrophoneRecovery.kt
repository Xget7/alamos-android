package app.alamos.agent.domain.wake

class MicrophoneRecovery {
    private var waiting = false
    private var recordings: Set<Int> = emptySet()
    private var routeChanged = false

    fun reset() = started(emptySet())

    fun started(otherRecordings: Set<Int>) {
        waiting = false
        recordings = otherRecordings
        routeChanged = false
    }

    fun stopped(heardSound: Boolean, otherRecordings: Set<Int>): Boolean {
        val changed = routeChanged || otherRecordings != recordings
        waiting = !heardSound && !changed
        return !waiting
    }

    fun recordingsChanged(otherRecordings: Set<Int>): Boolean {
        if (!waiting || otherRecordings == recordings) return false
        waiting = false
        return true
    }

    fun audioRouteChanged(): Boolean {
        routeChanged = true
        if (!waiting) return false
        waiting = false
        return true
    }
}
