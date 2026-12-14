package app.alamos.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EndFollowTest {
    private val follow = EndFollow()

    @Test
    fun `a new thread follows its end`() {
        assertTrue(follow.pinned)
    }

    @Test
    fun `the end stays followed after the content shrinks and grows again`() {
        follow.scrolled(from = 900, to = 646, end = 646)
        assertTrue(follow.pinned)
        follow.scrolled(from = 646, to = 780, end = 900)
        assertTrue(follow.pinned)
        follow.scrolled(from = 780, to = 900, end = 900)
        assertTrue(follow.pinned)
    }

    @Test
    fun `a scroll away from the end stops the follow`() {
        follow.scrolled(from = 900, to = 620, end = 900)
        assertFalse(follow.pinned)
    }

    @Test
    fun `the follow stays stopped while the user reads above the end`() {
        follow.scrolled(from = 900, to = 300, end = 900)
        follow.scrolled(from = 300, to = 420, end = 1154)
        assertFalse(follow.pinned)
    }

    @Test
    fun `a scroll back to the end starts the follow again`() {
        follow.scrolled(from = 900, to = 300, end = 900)
        follow.scrolled(from = 300, to = 900, end = 900)
        assertTrue(follow.pinned)
    }

    @Test
    fun `a thread shorter than the screen follows its end`() {
        follow.scrolled(from = 120, to = 0, end = 0)
        assertTrue(follow.pinned)
    }

    @Test
    fun `a released follow starts again on a pin`() {
        follow.release()
        assertFalse(follow.pinned)
        follow.scrolled(from = 200, to = 420, end = 900)
        assertFalse(follow.pinned)
        follow.pin()
        assertTrue(follow.pinned)
    }

    @Test
    fun `a short answer keeps the thread at its end`() {
        assertEquals(900, follow.target(end = 900, answer = "a", top = 1100))
        assertEquals(900, follow.target(end = 900, answer = null, top = null))
        assertTrue(follow.pinned)
    }

    @Test
    fun `a long answer keeps its start in view and the thread stops there`() {
        assertEquals(700, follow.target(end = 1900, answer = "a", top = 700))
        assertFalse(follow.pinned)
    }

    @Test
    fun `the thread follows a long answer again after the user goes to its end`() {
        follow.target(end = 1900, answer = "a", top = 700)
        follow.scrolled(from = 700, to = 1900, end = 1900)
        assertEquals(2400, follow.target(end = 2400, answer = "a", top = 700))
        assertTrue(follow.pinned)
    }

    @Test
    fun `an answer that the thread opens with does not move the thread from its end`() {
        follow.seen("a")
        assertEquals(1900, follow.target(end = 1900, answer = "a", top = 700))
        assertTrue(follow.pinned)
    }
}
