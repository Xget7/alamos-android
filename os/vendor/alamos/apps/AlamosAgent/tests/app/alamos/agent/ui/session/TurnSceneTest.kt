package app.alamos.agent.ui.session

import app.alamos.agent.domain.turn.TurnDisplay
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TurnSceneTest {
    private fun scene(phase: TurnDisplay.Phase, words: String = "") = sceneOf(TurnDisplay.State(1, phase, words))

    @Test
    fun `no turn has no scene`() {
        assertNull(scene(TurnDisplay.Phase.IDLE))
    }

    @Test
    fun `the window stays open and shows nothing while Alamos listens and transcribes`() {
        assertEquals(TurnScene("", closesOnTouch = false, takesFocus = true), scene(TurnDisplay.Phase.LISTENING))
        assertEquals(TurnScene("", closesOnTouch = false, takesFocus = true), scene(TurnDisplay.Phase.TRANSCRIBING))
    }

    @Test
    fun `the words of the user stay until a touch`() {
        assertEquals(TurnScene("set a timer", closesOnTouch = true, takesFocus = false), scene(TurnDisplay.Phase.DONE, "set a timer"))
    }

    @Test
    fun `nothing heard stays until a touch`() {
        assertEquals(TurnScene("", closesOnTouch = true, takesFocus = false), scene(TurnDisplay.Phase.NOT_HEARD))
    }

    @Test
    fun `the window takes the focus only while the turn listens or transcribes`() {
        assertTrue(scene(TurnDisplay.Phase.LISTENING)!!.takesFocus)
        assertTrue(scene(TurnDisplay.Phase.TRANSCRIBING)!!.takesFocus)
        assertFalse(scene(TurnDisplay.Phase.DONE, "set a timer")!!.takesFocus)
        assertFalse(scene(TurnDisplay.Phase.NOT_HEARD)!!.takesFocus)
    }
}
