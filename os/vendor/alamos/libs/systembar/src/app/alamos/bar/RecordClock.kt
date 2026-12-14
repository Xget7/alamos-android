package app.alamos.bar

internal class RecordClock {
    private var heldNanos = 0L
    private var sinceNanos = HELD

    fun start(nanos: Long) {
        heldNanos = 0L
        sinceNanos = nanos
    }

    fun pause(nanos: Long) {
        if (sinceNanos == HELD) return
        heldNanos += (nanos - sinceNanos).coerceAtLeast(0L)
        sinceNanos = HELD
    }

    fun resume(nanos: Long) {
        if (sinceNanos == HELD) sinceNanos = nanos
    }

    fun nanos(now: Long): Long = heldNanos + if (sinceNanos == HELD) 0L else (now - sinceNanos).coerceAtLeast(0L)

    private companion object {
        const val HELD = Long.MIN_VALUE
    }
}
