package app.alamos.agent.domain.turn

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TurnScriptTest {
    @AfterTest
    fun reset() {
        TurnDisplay.hidden(byUser = true)
    }

    private var level = -1f

    private var opensChat = false

    private fun run(vararg words: String) = TurnScript.run(words.toList(), opensChat) { level = it }

    @Test
    fun `listening opens a turn and asks for the window`() {
        assertEquals(TurnScript.Result.SHOW, run("listening"))
        assertEquals(TurnDisplay.State(TurnScript.TURN_ID, TurnDisplay.Phase.LISTENING, ""), TurnDisplay.state)
    }

    @Test
    fun `listening opens the chat when the caller asks for it`() {
        opensChat = true
        run("listening")
        assertEquals(TurnDisplay.State(TurnScript.TURN_ID, TurnDisplay.Phase.LISTENING, "", composing = true), TurnDisplay.state)
    }

    @Test
    fun `listening takes a voice level`() {
        run("listening", "0.6")
        assertEquals(0.6f, level)
    }

    @Test
    fun `each step name moves the open turn`() {
        val phases = mapOf(
            listOf("transcribing") to TurnDisplay.Phase.TRANSCRIBING,
            listOf("final", "set", "a", "timer") to TurnDisplay.Phase.DONE,
            listOf("no-speech") to TurnDisplay.Phase.NOT_HEARD,
            listOf("failed") to TurnDisplay.Phase.NOT_HEARD,
        )
        for ((words, phase) in phases) {
            run("listening")
            assertEquals(TurnScript.Result.DONE, run(*words.toTypedArray()), words[0])
            assertEquals(phase, TurnDisplay.state.phase, words[0])
        }
    }

    @Test
    fun `final joins its words into the transcript`() {
        run("listening")
        run("final", "set", "a", "timer")
        assertEquals("set a timer", TurnDisplay.state.transcript)
    }

    @Test
    fun `a step with no open script turn changes nothing`() {
        TurnDisplay.listening(7)
        assertEquals(TurnScript.Result.DONE, run("final", "call", "Peter"))
        assertEquals(TurnDisplay.State(7, TurnDisplay.Phase.LISTENING, ""), TurnDisplay.state)
    }

    @Test
    fun `an unknown word and a wrong level change nothing`() {
        assertEquals(TurnScript.Result.UNKNOWN, run())
        assertEquals(TurnScript.Result.UNKNOWN, run("dance"))
        assertEquals(TurnScript.Result.UNKNOWN, run("listening", "loud"))
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
        assertEquals(-1f, level)
    }
}
