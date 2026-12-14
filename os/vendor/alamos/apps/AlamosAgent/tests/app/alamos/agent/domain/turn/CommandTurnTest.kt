package app.alamos.agent.domain.turn

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CommandTurnTest {
    private fun block(value: Short, count: Int = 160): ByteBuffer {
        val pcm = ByteBuffer.allocate(2 * count).order(ByteOrder.nativeOrder())
        repeat(count) { pcm.putShort(2 * it, value) }
        return pcm
    }

    @Test
    fun `the turn sends the voice level of each live block and no level for the buffered audio`() {
        val levels = mutableListOf<Float>()
        val turn = CommandTurn(1) { levels += it }
        turn.buffered(block(20000), 160)
        turn.accept(block(20000), 160)
        turn.accept(block(0), 160)
        assertEquals(listOf(1f, 0f), levels)
    }

    @Test
    fun `finish closes the audio and keeps the turn open for its result`() {
        val turn = CommandTurn(1)
        assertTrue(turn.accept(block(100), 160))
        turn.finish()
        assertFalse(turn.accept(block(100), 160))
        assertEquals(160, turn.take()?.size)
        assertNull(turn.take())
        assertFalse(turn.ended)
        assertTrue(turn.end())
    }

    @Test
    fun `finish after the turn ended does not open it again`() {
        val turn = CommandTurn(1)
        turn.cancel()
        turn.finish()
        assertNull(turn.take())
        assertTrue(turn.cancelled)
        assertFalse(turn.end())
    }

    @Test
    fun `a paused turn queues no audio and sends a zero level, and a resumed turn queues again`() {
        val levels = mutableListOf<Float>()
        val turn = CommandTurn(1) { levels += it }
        turn.pause()
        assertTrue(turn.accept(block(20000), 160))
        turn.resume()
        assertTrue(turn.accept(block(20000), 80))
        turn.finish()
        assertEquals(listOf(0f, 1f), levels)
        assertEquals(80, turn.take()?.size)
        assertNull(turn.take())
    }

    @Test
    fun `paused audio does not count toward the length limit of the turn`() {
        val turn = CommandTurn(1)
        val second = block(100, 16000)
        turn.pause()
        repeat(40) { assertTrue(turn.accept(second, 16000)) }
        turn.resume()
        assertTrue(turn.accept(second, 16000))
    }
}
