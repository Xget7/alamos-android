package app.alamos.agent.ui.session

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.task.AlamosVoice
import app.alamos.task.Message
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.task.VoiceNotice
import kotlin.test.Test
import kotlin.test.assertEquals

class SessionSceneTest {
    private val task = TaskState("Data Saver", TaskStatus.RUNNING, listOf(Message(fromUser = true, text = "Data Saver")), "Open Settings")
    private fun turn(phase: TurnDisplay.Phase, words: String = "") = TurnDisplay.State(1, phase, words)

    @Test
    fun `compact listening never brings forward the previous task or takes focus`() {
        for (phase in listOf(TurnDisplay.Phase.LISTENING, TurnDisplay.Phase.TRANSCRIBING)) {
            val state = turn(phase).copy(compact = true)
            assertEquals(SessionScene.Turn(TurnScene("", false, false)), sessionSceneOf(state, task, true, false))
        }
        val ended = turn(TurnDisplay.Phase.IDLE).copy(compact = true)
        assertEquals(SessionScene.Closed, sessionSceneOf(ended, task, true, false))
    }

    @Test
    fun `a task shows in the window over any turn`() {
        for (phase in TurnDisplay.Phase.values()) {
            assertEquals(SessionScene.Task(task), sessionSceneOf(turn(phase), task, taskKnown = true, asking = false))
        }
    }

    @Test
    fun `with no task the window shows the turn`() {
        assertEquals(
            SessionScene.Turn(TurnScene("set a timer", closesOnTouch = true, takesFocus = false)),
            sessionSceneOf(turn(TurnDisplay.Phase.DONE, "set a timer"), null, taskKnown = true, asking = false),
        )
    }

    @Test
    fun `with no task and no turn the window waits until it knows the task, then closes`() {
        assertEquals(SessionScene.Waiting, sessionSceneOf(turn(TurnDisplay.Phase.IDLE), null, taskKnown = false, asking = false))
        assertEquals(SessionScene.Closed, sessionSceneOf(turn(TurnDisplay.Phase.IDLE), null, taskKnown = true, asking = false))
    }

    @Test
    fun `the window takes the input focus for a task and a listening turn, and never while it waits`() {
        assertEquals(true, sessionSceneOf(turn(TurnDisplay.Phase.DONE), task, taskKnown = true, asking = false).takesFocus)
        assertEquals(true, sessionSceneOf(turn(TurnDisplay.Phase.LISTENING), null, taskKnown = true, asking = false).takesFocus)
        assertEquals(false, sessionSceneOf(turn(TurnDisplay.Phase.NOT_HEARD), null, taskKnown = true, asking = false).takesFocus)
        assertEquals(false, sessionSceneOf(turn(TurnDisplay.Phase.IDLE), null, taskKnown = false, asking = false).takesFocus)
    }

    @Test
    fun `while the run waits for the consent answer the window steps aside over a task or an ended turn, with no focus`() {
        for (phase in listOf(TurnDisplay.Phase.IDLE, TurnDisplay.Phase.DONE, TurnDisplay.Phase.NOT_HEARD)) {
            val scene = sessionSceneOf(turn(phase), task, taskKnown = true, asking = true)
            assertEquals(SessionScene.Aside, scene)
            assertEquals(false, scene.takesFocus)
        }
        assertEquals(SessionScene.Task(task), sessionSceneOf(turn(TurnDisplay.Phase.IDLE), task, taskKnown = true, asking = false))
    }

    @Test
    fun `a voice turn that listens while the run waits for the consent answer shows, with the focus`() {
        for (phase in listOf(TurnDisplay.Phase.LISTENING, TurnDisplay.Phase.TRANSCRIBING)) {
            val scene = sessionSceneOf(turn(phase), task, taskKnown = true, asking = true)
            assertEquals(SessionScene.Turn(TurnScene("", closesOnTouch = false, takesFocus = true)), scene)
            assertEquals(true, scene.takesFocus)
        }
    }

    @Test
    fun `while the user types with no task, the window shows the empty Alamos screen with the focus`() {
        val scene = sessionSceneOf(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, ""), null, taskKnown = true, asking = false)
        assertEquals(SessionScene.Typing(""), scene)
        assertEquals(true, scene.takesFocus)
    }

    @Test
    fun `the keyboard pill waits until the window knows the task, so an open task shows first`() {
        assertEquals(SessionScene.Waiting, sessionSceneOf(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, ""), null, taskKnown = false, asking = false))
    }

    @Test
    fun `after the send the window shows the sent text and keeps the keyboard focused until the task comes`() {
        val sent = TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "set a timer")
        val scene = sessionSceneOf(sent, null, taskKnown = true, asking = false)
        assertEquals(SessionScene.Typing("set a timer"), scene)
        assertEquals(true, scene.takesFocus)
        assertEquals(SessionScene.Task(task), sessionSceneOf(sent, task, taskKnown = true, asking = false))
    }

    @Test
    fun `while the run waits for the consent answer the window steps aside after the send`() {
        assertEquals(SessionScene.Aside, sessionSceneOf(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "set a timer"), task, taskKnown = true, asking = true))
    }

    @Test
    fun `a voice turn that starts in an empty chat keeps the chat and shows its transcript as the sent text`() {
        for (phase in listOf(TurnDisplay.Phase.LISTENING, TurnDisplay.Phase.TRANSCRIBING)) {
            val state = TurnDisplay.State(1, phase, "", composing = true)
            assertEquals(SessionScene.Typing(""), sessionSceneOf(state, null, taskKnown = true, asking = false))
        }
        val done = TurnDisplay.State(1, TurnDisplay.Phase.DONE, "set a timer", composing = true)
        assertEquals(SessionScene.Typing("set a timer"), sessionSceneOf(done, null, taskKnown = true, asking = false))
        assertEquals(SessionScene.Task(task), sessionSceneOf(done, task, taskKnown = true, asking = false))
    }

    @Test
    fun `the composer hears while the turn listens and thinks while it transcribes`() {
        val expected = mapOf(
            TurnDisplay.Phase.LISTENING to AlamosVoice.HEARING,
            TurnDisplay.Phase.TRANSCRIBING to AlamosVoice.THINKING,
        )
        for (phase in TurnDisplay.Phase.values()) assertEquals(expected[phase] ?: AlamosVoice.NONE, voiceOf(phase), phase.name)
    }

    @Test
    fun `each turn notice has one screen notice`() {
        assertEquals(null, noticeOf(null))
        assertEquals(VoiceNotice.NOT_HEARD, noticeOf(TurnDisplay.Notice.NOT_HEARD))
        assertEquals(VoiceNotice.NO_MICROPHONE, noticeOf(TurnDisplay.Notice.NO_MICROPHONE))
    }
}
