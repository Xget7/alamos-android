package app.alamos.bar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BarStateTest {
    @Test
    fun `the bar shows one group for each mode`() {
        assertEquals(BarGroup.IDLE, BarMode.IDLE.group)
        assertEquals(BarGroup.CAPTURE, BarMode.CAPTURE.group)
        assertEquals(BarGroup.CAPTURE, BarMode.PROCESSING.group)
        assertEquals(BarGroup.NOTE, BarMode.NOTHING_HEARD.group)
    }

    @Test
    fun `over the Alamos screen the bar stays idle and the voice pill shows that Alamos listens`() {
        for (mode in BarMode.values()) assertEquals(BarGroup.IDLE, BarState(mode, alamosInFront = true).shownMode.group)
        for (mode in BarMode.values()) assertEquals(mode, BarState(mode).shownMode)
        assertTrue(BarState(BarMode.CAPTURE, alamosInFront = true).voiceSelected)
        assertFalse(BarState(BarMode.CAPTURE).voiceSelected)
        assertFalse(BarState(BarMode.PROCESSING, alamosInFront = true).voiceSelected)
        assertFalse(BarState(alamosInFront = true).voiceSelected)
    }

    @Test
    fun `a task takes the place of the keyboard pill`() {
        assertTrue(BarState().showsKeyboardPill)
        assertFalse(BarState(task = BarTask(BarTaskStatus.RUNNING, done = 5, total = 9)).showsKeyboardPill)
    }

    @Test
    fun `the progress of a task is the part of its steps that are done`() {
        assertEquals(0.5f, BarTask(BarTaskStatus.RUNNING, done = 4, total = 8).progress, 0f)
        assertEquals(1f, BarTask(BarTaskStatus.RUNNING, done = 12, total = 8).progress, 0f)
        assertEquals(0f, BarTask(BarTaskStatus.RUNNING, done = -1, total = 8).progress, 0f)
        assertEquals(0f, BarTask(BarTaskStatus.RUNNING, done = 0, total = 0).progress, 0f)
    }

    @Test
    fun `the step in work is the one after the steps that are done`() {
        assertEquals(6, BarTask(BarTaskStatus.RUNNING, done = 5, total = 9).step)
        assertEquals(9, BarTask(BarTaskStatus.RUNNING, done = 9, total = 9).step)
    }

    @Test
    fun `the step in work stays between one and the total for every count`() {
        assertEquals(9, BarTask(BarTaskStatus.RUNNING, done = Int.MAX_VALUE, total = 9).step)
        assertEquals(Int.MAX_VALUE, BarTask(BarTaskStatus.RUNNING, done = Int.MAX_VALUE, total = Int.MAX_VALUE).step)
        assertEquals(1, BarTask(BarTaskStatus.RUNNING, done = -5, total = 9).step)
        assertEquals(1, BarTask(BarTaskStatus.RUNNING, done = Int.MIN_VALUE, total = 9).step)
        assertEquals(0, BarTask(BarTaskStatus.RUNNING, done = 3, total = 0).step)
        assertEquals(0, BarTask(BarTaskStatus.RUNNING, done = 3, total = -4).step)
    }

    @Test
    fun `the capture row records only while it shows and is not paused`() {
        assertTrue(BarState(BarMode.CAPTURE).records)
        assertFalse(BarState(BarMode.CAPTURE, paused = true).records)
        assertFalse(BarState(BarMode.CAPTURE, alamosInFront = true).records)
        assertFalse(BarState(BarMode.PROCESSING).records)
    }
}
