package app.alamos.bar.link

import app.alamos.bar.BarMode
import app.alamos.bar.BarTask
import app.alamos.bar.BarTaskStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BarWireTest {
    @Test
    fun `each mode has a fixed code on the wire`() {
        assertEquals(listOf(0, 1, 2, 3), listOf(BarMode.IDLE, BarMode.CAPTURE, BarMode.PROCESSING, BarMode.NOTHING_HEARD).map(BarWire::code))
        assertEquals(BarMode.PROCESSING, BarWire.mode(2))
        assertEquals(BarMode.NOTHING_HEARD, BarWire.mode(3))
    }

    @Test
    fun `a code from a newer sender shows the idle group`() {
        assertEquals(BarMode.IDLE, BarWire.mode(9))
        assertEquals(BarMode.IDLE, BarWire.mode(-1))
    }

    @Test
    fun `a task goes over the wire with its status, steps and label`() {
        val task = BarTask(BarTaskStatus.DONE, 9, 9, "Sent")
        assertEquals(2, BarWire.status(task))
        assertEquals(task, BarWire.task(2, 9, 9, "Sent"))
        assertEquals(BarTask(BarTaskStatus.RUNNING, 5, 9), BarWire.task(0, 5, 9, null))
    }

    @Test
    fun `no task and an unknown status show the keyboard pill`() {
        assertEquals(BarWire.NO_TASK, BarWire.status(null))
        assertNull(BarWire.task(BarWire.NO_TASK, 0, 0, null))
        assertNull(BarWire.task(7, 1, 2, "x"))
        assertNull(BarWire.task(1, 1, 2, "x"))
    }
}
