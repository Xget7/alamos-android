package app.alamos.agent.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class CallTableTest {
    private val table = CallTable<String>(limit = 2)
    private val stopped = mutableListOf<String>()

    @Test
    fun `an open call finishes once`() {
        assertTrue(table.open("a"))
        assertTrue(table.finish("a"))
        assertFalse(table.finish("a"))
    }

    @Test
    fun `a call that is open already, or one over the limit, does not open`() {
        assertTrue(table.open("a"))
        assertFalse(table.open("a"))
        assertTrue(table.open("b"))
        assertFalse(table.open("c"))
        table.finish("a")
        assertTrue(table.open("c"))
    }

    @Test
    fun `a call is open from open until finish or cancel`() {
        assertFalse(table.isOpen("a"))
        table.open("a")
        assertTrue(table.isOpen("a"))
        table.cancel("a")
        assertFalse(table.isOpen("a"))
        table.open("b")
        table.finish("b")
        assertFalse(table.isOpen("b"))
    }

    @Test
    fun `cancel runs the stop of the call and the call then does not finish`() {
        table.open("a")
        assertTrue(table.attach("a") { stopped += "a" })

        table.cancel("a")
        table.cancel("a")

        assertEquals(listOf("a"), stopped)
        assertFalse(table.finish("a"))
    }

    @Test
    fun `a call cancelled before its stop is attached refuses the stop`() {
        table.open("a")
        table.cancel("a")

        assertFalse(table.attach("a") { stopped += "a" })
        assertTrue(stopped.isEmpty())
    }

    @Test
    fun `cancel of every call stops each attached call`() {
        table.open("a")
        table.open("b")
        table.attach("a") { stopped += "a" }

        table.cancelAll()

        assertEquals(listOf("a"), stopped)
        assertFalse(table.finish("a") || table.finish("b"))
        assertTrue(table.open("c"))
    }
}
