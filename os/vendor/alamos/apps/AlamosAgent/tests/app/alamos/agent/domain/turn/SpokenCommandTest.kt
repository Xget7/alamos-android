package app.alamos.agent.domain.turn

import app.alamos.agent.domain.wake.WakePhrase
import kotlin.test.Test
import kotlin.test.assertEquals

class SpokenCommandTest {
    @Test
    fun `a spoken turn keeps the words after its wake phrase`() {
        assertEquals("set a timer", spokenCommand("Hey Alamos, set a timer", WakePhrase.HEY_ALAMOS).text)
        assertEquals("", spokenCommand("Hey Alamos.", WakePhrase.HEY_ALAMOS).text)
    }

    @Test
    fun `a spoken turn keeps all its words when the recognizer wrote no spelling of its wake phrase`() {
        assertEquals(
            "Hey Amos, call Peter on WhatsApp.",
            spokenCommand(" Hey Amos, call Peter on WhatsApp. ", WakePhrase.HEY_ALAMOS).text,
        )
        assertEquals("set a timer", spokenCommand("set a timer", WakePhrase.HEY_ALAMOS).text)
        assertEquals("Hey Lou, set a timer", spokenCommand("Hey Lou, set a timer", WakePhrase.HEY_ALAMOS).text)
        assertEquals("", spokenCommand("  ", WakePhrase.HEY_ALAMOS).text)
    }

    @Test
    fun `a touched turn keeps all its words`() {
        assertEquals("set a timer", spokenCommand(" set a timer ", wakePhrase = null).text)
        assertEquals("", spokenCommand("  ", wakePhrase = null).text)
    }

    @Test
    fun `a turn with words is final, and a turn with no words is a turn with no speech`() {
        assertEquals(TurnStep.FINAL, spokenCommand("Hey Amos, call Peter.", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.FINAL, spokenCommand("Hey Alamos, call Peter.", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.NO_SPEECH, spokenCommand("Hey Alamos.", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.NO_SPEECH, spokenCommand(" ", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.NO_SPEECH, spokenCommand(".", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.NO_SPEECH, spokenCommand("Hey Alamos...", WakePhrase.HEY_ALAMOS).step)
        assertEquals(TurnStep.NO_SPEECH, spokenCommand("", wakePhrase = null).step)
    }

    @Test
    fun `a command says if it is the text after the wake phrase`() {
        assertEquals(SpokenCommand("call Peter.", afterWakePhrase = true), spokenCommand("Hey Alamos, call Peter.", WakePhrase.HEY_ALAMOS))
        assertEquals(SpokenCommand("Hey Amos, call Peter.", afterWakePhrase = false), spokenCommand("Hey Amos, call Peter.", WakePhrase.HEY_ALAMOS))
        assertEquals(SpokenCommand("call Peter.", afterWakePhrase = false), spokenCommand("call Peter.", wakePhrase = null))
    }
}
