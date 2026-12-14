package app.alamos.agent.platform.device.screen

import kotlin.test.Test
import kotlin.test.assertEquals

class ElementHandlesTest {
    @Test
    fun `a map that a reader holds does not change when the worker reads the next screen`() {
        val handles = ElementHandles<String>()
        handles.take(sequenceOf("a", "b"))
        val seen = handles.shown

        handles.take(sequenceOf("c"))

        assertEquals(mapOf(0 to "a", 1 to "b"), seen)
        assertEquals(mapOf(2 to "c"), handles.shown)
    }

    @Test
    fun `a node that stays on the screen keeps its handle`() {
        val handles = ElementHandles<String>()
        handles.take(sequenceOf("a", "b"))

        assertEquals(listOf(2 to "c", 1 to "b"), handles.take(sequenceOf("c", "b")))
        assertEquals(mapOf(2 to "c", 1 to "b"), handles.shown)
    }

    @Test
    fun `a screen with no window clears the handles and a later node gets a new handle`() {
        val handles = ElementHandles<String>()
        handles.take(sequenceOf("a"))
        val seen = handles.shown

        handles.clear()

        assertEquals(mapOf(0 to "a"), seen)
        assertEquals(emptyMap(), handles.shown)
        assertEquals(listOf(1 to "a"), handles.take(sequenceOf("a")))
    }
}
