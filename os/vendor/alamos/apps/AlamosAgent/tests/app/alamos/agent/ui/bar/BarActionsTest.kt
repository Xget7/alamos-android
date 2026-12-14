package app.alamos.agent.ui.bar

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.bar.link.BarAction
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BarActionsTest {
    private val posted = ArrayDeque<() -> Unit>()
    private val actions = BarActions { posted.addLast(it) }

    @AfterTest
    fun reset() {
        TurnDisplay.hidden(byUser = true)
        TurnDisplay.onTalk = null
        TurnDisplay.onStopped = null
        TurnDisplay.onType = null
        TurnDisplay.onDismissed = null
        TurnDisplay.onPaused = null
    }

    private fun runNextPost() {
        posted.removeFirst().invoke()
    }

    @Test
    fun `the voice pill asks for one turn after the post and posts nothing more`() {
        var talks = 0
        TurnDisplay.onTalk = { talks++ }
        actions.act(BarAction.TALK, 0)
        assertEquals(0, talks)
        runNextPost()
        assertTrue(posted.isEmpty())
        assertEquals(1, talks)
    }

    @Test
    fun `the stop button stops the listening turn it names after the post and posts nothing more`() {
        var stops = 0
        TurnDisplay.onStopped = { stops++ }
        TurnDisplay.listening(7)
        actions.act(BarAction.STOP, 7)
        assertEquals(0, stops)
        runNextPost()
        assertTrue(posted.isEmpty())
        assertEquals(1, stops)
    }

    @Test
    fun `the keyboard pill opens typing after the post and posts nothing more`() {
        var opened = 0
        TurnDisplay.onType = { opened++ }
        actions.act(BarAction.TYPE, 0)
        assertEquals(0, opened)
        runNextPost()
        assertTrue(posted.isEmpty())
        assertEquals(1, opened)
        assertEquals(TurnDisplay.Phase.TYPING, TurnDisplay.state.phase)
    }

    @Test
    fun `the pause button pauses the listening turn it names after the post`() {
        val pauses = mutableListOf<Boolean>()
        TurnDisplay.onPaused = { pauses += it }
        TurnDisplay.listening(7)
        actions.act(BarAction.PAUSE, 7)
        assertEquals(emptyList(), pauses)
        runNextPost()
        assertTrue(posted.isEmpty())
        assertEquals(listOf(true), pauses)
        assertTrue(TurnDisplay.state.paused)
    }

    @Test
    fun `the resume button resumes the paused turn it names after the post`() {
        val pauses = mutableListOf<Boolean>()
        TurnDisplay.onPaused = { pauses += it }
        TurnDisplay.listening(7)
        TurnDisplay.pause(7)
        actions.act(BarAction.RESUME, 7)
        runNextPost()
        assertEquals(listOf(true, false), pauses)
        assertFalse(TurnDisplay.state.paused)
    }

    @Test
    fun `the trash button cancels the listening turn it names after the post`() {
        var cancels = 0
        TurnDisplay.onDismissed = { cancels++ }
        TurnDisplay.listening(7)
        actions.act(BarAction.DISCARD, 7)
        assertEquals(0, cancels)
        runNextPost()
        assertTrue(posted.isEmpty())
        assertEquals(1, cancels)
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
    }
}
