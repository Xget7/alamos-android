package app.alamos.bar

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordClockTest {
    @Test
    fun `the time runs from the start of the recording, also while nothing reads it`() {
        val clock = RecordClock()
        clock.start(SECOND)
        assertEquals(4 * SECOND, clock.nanos(5 * SECOND))
    }

    @Test
    fun `the time holds while paused and goes on from the held value after resume`() {
        val clock = RecordClock()
        clock.start(0)
        clock.pause(3 * SECOND)
        assertEquals(3 * SECOND, clock.nanos(9 * SECOND))
        clock.resume(10 * SECOND)
        assertEquals(5 * SECOND, clock.nanos(12 * SECOND))
    }

    @Test
    fun `a repeated pause or resume changes nothing`() {
        val clock = RecordClock()
        clock.start(0)
        clock.resume(2 * SECOND)
        clock.pause(3 * SECOND)
        clock.pause(6 * SECOND)
        clock.resume(7 * SECOND)
        clock.resume(8 * SECOND)
        assertEquals(4 * SECOND, clock.nanos(8 * SECOND))
    }

    @Test
    fun `a new start begins at zero and a frame before the start reads zero`() {
        val clock = RecordClock()
        clock.start(0)
        clock.pause(4 * SECOND)
        clock.start(10 * SECOND)
        assertEquals(0L, clock.nanos(10 * SECOND - 1))
        assertEquals(SECOND, clock.nanos(11 * SECOND))
    }

    private companion object {
        const val SECOND = 1_000_000_000L
    }
}
