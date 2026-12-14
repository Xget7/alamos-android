package app.alamos.task

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AlamosVoiceTest {
    private val ask = Message(fromUser = true, text = "Get me a ride")
    private val answer = Message(fromUser = false, text = "Which app?")

    @Test
    fun `a new message from Alamos answers`() {
        assertTrue(answers(listOf(ask), listOf(ask, answer)))
        assertTrue(answers(null, listOf(ask, answer)))
        assertTrue(answers(listOf(ask, answer), listOf(answer)))
    }

    @Test
    fun `a thread that does not change does not answer`() {
        assertFalse(answers(listOf(ask, answer), listOf(ask, answer)))
    }

    @Test
    fun `a new message from the user does not answer`() {
        assertFalse(answers(listOf(ask, answer), listOf(ask, answer, ask)))
        assertFalse(answers(null, listOf(ask)))
    }

    @Test
    fun `an empty thread does not answer`() {
        assertFalse(answers(null, emptyList()))
        assertFalse(answers(listOf(ask), emptyList()))
    }
}
