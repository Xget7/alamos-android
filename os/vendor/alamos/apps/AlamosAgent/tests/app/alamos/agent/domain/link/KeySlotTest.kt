package app.alamos.agent.domain.link

import kotlin.test.Test
import kotlin.test.assertEquals

class KeySlotTest {
    @Test
    fun `no two slots share a file or a Keystore key`() {
        val slots = KeySlot.entries
        assertEquals(slots.size, slots.map { it.file }.toSet().size)
        assertEquals(slots.size, slots.map { it.alias }.toSet().size)
    }

    @Test
    fun `there is a slot for the planner and a slot for Jev`() {
        assertEquals(listOf(KeySlot.PLANNER, KeySlot.JEV), KeySlot.entries)
    }
}
