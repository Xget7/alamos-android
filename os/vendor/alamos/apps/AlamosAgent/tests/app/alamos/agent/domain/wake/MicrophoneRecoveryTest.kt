package app.alamos.agent.domain.wake

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MicrophoneRecoveryTest {
    private fun started(otherRecordings: Set<Int> = emptySet()) =
        MicrophoneRecovery().also { it.started(otherRecordings) }

    @Test
    fun `a stop after sound opens the microphone again at once`() {
        assertTrue(started().stopped(heardSound = true, otherRecordings = emptySet()))
    }

    @Test
    fun `a stop before any sound waits for a change in the other recordings`() {
        val recovery = started(setOf(7))
        assertFalse(recovery.stopped(heardSound = false, otherRecordings = setOf(7)))
        assertFalse(recovery.recordingsChanged(setOf(7)))
        assertTrue(recovery.recordingsChanged(emptySet()))
    }

    @Test
    fun `a stop before any sound waits for a change of the audio route`() {
        val recovery = started()
        assertFalse(recovery.stopped(heardSound = false, otherRecordings = emptySet()))
        assertTrue(recovery.audioRouteChanged())
    }

    @Test
    fun `one change opens the microphone one time`() {
        val recovery = started()
        recovery.stopped(heardSound = false, otherRecordings = emptySet())
        assertTrue(recovery.audioRouteChanged())
        assertFalse(recovery.audioRouteChanged())
        assertFalse(recovery.recordingsChanged(setOf(7)))
    }

    @Test
    fun `a change while the microphone is open is used at the stop`() {
        val route = started()
        assertFalse(route.audioRouteChanged())
        assertTrue(route.stopped(heardSound = false, otherRecordings = emptySet()))

        val recordings = started(setOf(7))
        assertFalse(recordings.recordingsChanged(emptySet()))
        assertTrue(recordings.stopped(heardSound = false, otherRecordings = emptySet()))
    }

    @Test
    fun `a change before the start is not used at the stop`() {
        val recovery = MicrophoneRecovery()
        recovery.audioRouteChanged()
        recovery.started(emptySet())
        assertFalse(recovery.stopped(heardSound = false, otherRecordings = emptySet()))
    }

    @Test
    fun `a reset ends the wait`() {
        val recovery = started()
        recovery.stopped(heardSound = false, otherRecordings = emptySet())
        recovery.reset()
        assertFalse(recovery.audioRouteChanged())
    }
}
