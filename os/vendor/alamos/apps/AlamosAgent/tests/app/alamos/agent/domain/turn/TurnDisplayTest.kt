package app.alamos.agent.domain.turn

import app.alamos.agent.domain.wake.VoiceTouch
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals

class TurnDisplayTest {
    @Test
    fun `floating dictation keeps playback words editable across transcription`() {
        val request = VoiceTouch(VoiceTouch.Mode.DICTATE)
        TurnDisplay.onTalk = { assertEquals(request, it) }
        TurnDisplay.onCommand = { error("Dictation executed a command") }
        TurnDisplay.onPlayback = { error("Dictation controlled playback") }
        assertEquals(true, TurnDisplay.startFloating(request))
        assertEquals(true, TurnDisplay.attachFloating(request, 70))
        TurnDisplay.transcribing(70)
        assertEquals(request, TurnDisplay.state.touch)
        TurnDisplay.finished(70, "next song")
        assertEquals("next song", TurnDisplay.takeDraft())
        assertEquals("", TurnDisplay.takeDraft())
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
    }

    @Test
    fun `floating command handles playback locally and other commands once`() {
        val playback = mutableListOf<PlaybackCommand>()
        val commands = mutableListOf<String>()
        TurnDisplay.onTalk = {}
        TurnDisplay.onPlayback = { playback += it }
        TurnDisplay.onCommand = { commands += it }
        for ((index, words) in listOf("next song", "open settings").withIndex()) {
            val request = VoiceTouch(VoiceTouch.Mode.COMMAND)
            val id = 71L + index
            assertEquals(true, TurnDisplay.startFloating(request))
            assertEquals(true, TurnDisplay.attachFloating(request, id))
            TurnDisplay.transcribing(id)
            TurnDisplay.finished(id, words)
            TurnDisplay.finished(id, words)
        }
        assertEquals(listOf(PlaybackCommand.NEXT), playback)
        assertEquals(listOf("open settings"), commands)
    }

    @Test
    fun `a dismissed touch cannot claim a newer recording or submit late words`() {
        val first = VoiceTouch(VoiceTouch.Mode.COMMAND)
        val second = VoiceTouch(VoiceTouch.Mode.DICTATE)
        val display = display()
        display.onTalk = {}
        display.onCommand = { error("Cancelled recording sent") }
        display.startFloating(first)
        assertEquals(false, display.startFloating(second))
        display.cancelFloating(first)
        assertEquals(true, display.startFloating(second))
        assertEquals(false, display.attachFloating(first, 12L))
        assertEquals(true, display.attachFloating(second, 13L))
        display.cancelFloating(first)
        display.transcribing(13L)
        display.cancelFloating(second)
        display.finished(13L, "open settings")
        assertEquals(1, cancelled)
        assertEquals("", display.takeDraft())
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
    }

    @Test
    fun `silence or a blocked microphone restores the floating input`() {
        TurnDisplay.onTalk = {}
        val request = VoiceTouch(VoiceTouch.Mode.COMMAND)
        TurnDisplay.startFloating(request)
        TurnDisplay.blocked()
        assertEquals(TurnDisplay.Notice.NO_MICROPHONE, TurnDisplay.state.notice)
        assertEquals(true, TurnDisplay.startFloating(request))
        TurnDisplay.attachFloating(request, 4L)
        TurnDisplay.notHeard(4L)
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
        assertEquals(null, TurnDisplay.state.notice)
    }

    private var cancelled = 0

    private fun display(): TurnDisplay {
        TurnDisplay.onDismissed = { cancelled++ }
        return TurnDisplay
    }

    @AfterTest
    fun reset() {
        TurnDisplay.hidden(byUser = true)
        TurnDisplay.onDismissed = null
        TurnDisplay.onStopped = null
        TurnDisplay.onTalk = null
        TurnDisplay.onCommand = null
        TurnDisplay.onPlayback = null
        TurnDisplay.onType = null
        TurnDisplay.onTyped = null
        TurnDisplay.onReply = null
        TurnDisplay.onPaused = null
    }

    @Test
    fun `only complete playback requests bypass the chat and dispatch once`() {
        val commands = mutableListOf<String>()
        val playback = mutableListOf<PlaybackCommand>()
        TurnDisplay.onCommand = { commands += it }
        TurnDisplay.onPlayback = { playback += it }
        val phrases = listOf("Can you next music?", "Play the next song.", "Previous track", "Pause my music", "Resume playback, please!")
        for ((index, phrase) in phrases.withIndex()) {
            val id = index.toLong() + 1
            TurnDisplay.compose()
            TurnDisplay.listening(id, compact = true)
            assertEquals(false, TurnDisplay.state.composing)
            TurnDisplay.transcribing(id)
            TurnDisplay.finished(id, phrase)
            assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
            TurnDisplay.finished(id, phrase)
            TurnDisplay.transcribing(id)
            assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
        }
        assertEquals(listOf(PlaybackCommand.NEXT, PlaybackCommand.NEXT, PlaybackCommand.PREVIOUS,
            PlaybackCommand.PAUSE, PlaybackCommand.RESUME), playback)
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `negation extra instructions and ordinary follow ups stay in chat`() {
        val commands = mutableListOf<String>()
        TurnDisplay.onCommand = { commands += it }
        TurnDisplay.onPlayback = { error("Unexpected playback") }
        val phrases = listOf("Don't skip this song", "Next song and call Peter", "Next", "Call him", "What is the next song?")
        for (phrase in phrases) {
            TurnDisplay.listening(1, compact = true)
            TurnDisplay.finished(1, phrase)
            assertEquals(false, TurnDisplay.state.compact)
        }
        TurnDisplay.listening(2, openChat = true)
        TurnDisplay.finished(2, "Next song")
        assertEquals(phrases + "Next song", commands)
    }

    @Test
    fun `compact silence and discarded audio cannot send commands`() {
        TurnDisplay.onCommand = { error("Unexpected chat") }
        TurnDisplay.onPlayback = { error("Unexpected playback") }
        TurnDisplay.listening(1, compact = true)
        TurnDisplay.notHeard(1)
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
        TurnDisplay.listening(2, compact = true)
        TurnDisplay.discard(2)
        TurnDisplay.finished(2, "Next song")
        assertEquals(TurnDisplay.Phase.IDLE, TurnDisplay.state.phase)
    }

    @Test
    fun `opening the app before the service connects opens chat once without recording`() {
        val display = display()
        var opens = 0
        var recordings = 0
        display.onTalk = { recordings++ }
        display.openChat()
        display.openChat()
        display.onType = { opens++ }
        assertEquals(1, opens)
        assertEquals(0, recordings)
        assertEquals(TurnDisplay.Phase.TYPING, display.state.phase)
    }

    @Test
    fun `a silent manual activation keeps chat open and ignores the previous capture`() {
        val display = display()
        display.listening(1, openChat = true)
        display.listening(2, openChat = true)
        display.notHeard(1)
        assertEquals(TurnDisplay.Phase.LISTENING, display.state.phase)
        display.notHeard(2)
        assertEquals(TurnDisplay.Phase.TYPING, display.state.phase)
        assertEquals(TurnDisplay.Notice.NOT_HEARD, display.state.notice)
    }

    @Test
    fun `a typed reply names the shown task and is not a new command`() {
        val typed = mutableListOf<String>()
        val replies = mutableListOf<Pair<String, String?>>()
        val display = display()
        display.onTyped = { typed += it }
        display.onReply = { text, taskId -> replies += text to taskId }
        display.replyTyped(" Use DiDi instead ", "task-1")
        display.replyTyped("   ", "task-1")
        display.listening(1)
        display.replyTyped("Use Bolt instead", "task-1")
        assertEquals(listOf<Pair<String, String?>>("Use DiDi instead" to "task-1"), replies)
        assertEquals(emptyList(), typed)
        assertEquals(TurnDisplay.Phase.LISTENING, display.state.phase)
    }

    @Test
    fun `a listener added twice is called once and one removal removes it`() {
        var calls = 0
        val listener: (TurnDisplay.State) -> Unit = { calls++ }
        val display = display()
        display.addListener(listener)
        display.addListener(listener)
        display.listening(1)
        assertEquals(1, calls)
        display.removeListener(listener)
        display.transcribing(1)
        assertEquals(1, calls)
    }

    @Test
    fun `the user closing the window during a turn cancels the turn`() {
        val display = display()
        display.listening(1)
        display.hidden(byUser = true)
        assertEquals(1, cancelled)
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
    }

    @Test
    fun `the window closing itself after one turn keeps the turn that began meanwhile`() {
        val display = display()
        display.listening(1)
        display.finished(1, "")
        display.listening(2)
        display.hidden(byUser = false)
        assertEquals(0, cancelled)
        assertEquals(TurnDisplay.State(2, TurnDisplay.Phase.LISTENING, ""), display.state)
    }

    @Test
    fun `the window closing itself after a transcript clears the display`() {
        val display = display()
        display.listening(1)
        display.finished(1, "call Peter")
        display.hidden(byUser = false)
        assertEquals(0, cancelled)
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
    }

    @Test
    fun `each turn step shows its phase and only transcribing keeps the turn open`() {
        val expected = mapOf(
            TurnStep.TRANSCRIBING to TurnDisplay.State(1, TurnDisplay.Phase.TRANSCRIBING, ""),
            TurnStep.FINAL to TurnDisplay.State(1, TurnDisplay.Phase.DONE, "set a timer"),
            TurnStep.FAILED to TurnDisplay.State(1, TurnDisplay.Phase.NOT_HEARD, "", notice = TurnDisplay.Notice.NOT_HEARD),
            TurnStep.NO_SPEECH to TurnDisplay.State(1, TurnDisplay.Phase.NOT_HEARD, "", notice = TurnDisplay.Notice.NOT_HEARD),
        )
        for ((step, state) in expected) {
            val display = display()
            display.listening(1)
            val open = display.step(1, step, if (step == TurnStep.FINAL) "set a timer" else "")
            assertEquals(state, display.state, step.name)
            assertEquals(step == TurnStep.TRANSCRIBING, open, step.name)
        }
    }

    @Test
    fun `stop reaches the owner of the turn only while the display listens to that turn`() {
        var stopped = 0
        val display = display()
        display.onStopped = { stopped++ }
        display.stop(1)
        display.listening(1)
        display.stop(2)
        display.stop(1)
        assertEquals(1, stopped)
        display.transcribing(1)
        display.stop(1)
        assertEquals(1, stopped)
        assertEquals(TurnDisplay.Phase.TRANSCRIBING, display.state.phase)
    }

    @Test
    fun `the user closing the window after nothing was heard clears the display and cancels nothing`() {
        val display = display()
        display.listening(1)
        display.step(1, TurnStep.NO_SPEECH, "")
        display.hidden(byUser = true)
        assertEquals(0, cancelled)
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
    }

    @Test
    fun `clearing the display tells each listener`() {
        val seen = mutableListOf<TurnDisplay.Phase>()
        val display = display()
        display.listening(1)
        display.step(1, TurnStep.NO_SPEECH, "")
        display.addListener { seen += it.phase }
        display.hidden(byUser = false)
        assertEquals(listOf(TurnDisplay.Phase.IDLE), seen)
    }

    @Test
    fun `talk reaches the owner of the turns only when no turn is open`() {
        var asked = 0
        val display = display()
        display.onTalk = { asked++ }
        display.talk()
        display.listening(1)
        display.talk()
        display.transcribing(1)
        display.talk()
        display.step(1, TurnStep.NO_SPEECH, "")
        display.talk()
        assertEquals(2, asked)
    }

    @Test
    fun `a turn that ends with a command gives the command once`() {
        val commands = mutableListOf<String>()
        val display = display()
        display.onCommand = { commands += it }
        display.listening(1)
        display.transcribing(1)
        display.step(1, TurnStep.FINAL, "call Peter")
        display.step(1, TurnStep.FINAL, "call Peter")
        display.finished(1, "call Peter")
        assertEquals(listOf("call Peter"), commands)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.DONE, "call Peter"), display.state)
    }

    @Test
    fun `no command comes from an empty, unheard or failed turn, or from a turn that is not shown`() {
        val commands = mutableListOf<String>()
        val display = display()
        display.onCommand = { commands += it }
        for (step in listOf(TurnStep.NO_SPEECH, TurnStep.FAILED)) {
            display.listening(1)
            display.step(1, step, "")
        }
        display.listening(1)
        display.step(1, TurnStep.FINAL, "")
        display.listening(2)
        display.step(1, TurnStep.FINAL, "call Peter")
        display.hidden(byUser = true)
        display.step(2, TurnStep.FINAL, "call Peter")
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `the keyboard pill opens typing once, and the typed text becomes one request`() {
        var opened = 0
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = { opened++ }
        display.onTyped = { typed += it }
        display.type()
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", keyboard = true), display.state)
        assertEquals(1, opened)
        display.typed(" set a timer ")
        display.typed("call Peter")
        assertEquals(listOf("set a timer"), typed)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "set a timer"), display.state)
    }

    @Test
    fun `blank text sends nothing and the typing stays open`() {
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = {}
        display.onTyped = { typed += it }
        display.type()
        display.typed("   ")
        assertEquals(emptyList(), typed)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", keyboard = true), display.state)
    }

    @Test
    fun `the keyboard pill does nothing during a voice turn`() {
        var opened = 0
        val display = display()
        display.onType = { opened++ }
        display.listening(1)
        display.type()
        display.transcribing(1)
        display.type()
        assertEquals(0, opened)
        assertEquals(TurnDisplay.Phase.TRANSCRIBING, display.state.phase)
    }

    @Test
    fun `closing the window ends the typing, and later text sends nothing`() {
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = {}
        display.onTyped = { typed += it }
        display.type()
        display.hidden(byUser = true)
        display.typed("set a timer")
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
        assertEquals(emptyList(), typed)
        assertEquals(0, cancelled)
    }

    @Test
    fun `tapping the keyboard pill can reopen the app without clearing or resending the request`() {
        var opened = 0
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = { opened++ }
        display.onTyped = { typed += it }
        display.type()
        display.type()
        display.typed("set a timer")
        display.type()
        display.typed("call Peter")
        assertEquals(3, opened)
        assertEquals(listOf("set a timer"), typed)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "set a timer"), display.state)
    }

    @Test
    fun `with no window to open, the keyboard pill starts no typing`() {
        val display = display()
        display.type()
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
    }

    @Test
    fun `pause holds the listening turn it names and resume lets it go on`() {
        val pauses = mutableListOf<Boolean>()
        TurnDisplay.onPaused = { pauses += it }
        val display = display()
        display.listening(1)
        display.pause(1)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.LISTENING, "", paused = true), display.state)
        display.resume(1)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.LISTENING, ""), display.state)
        assertEquals(listOf(true, false), pauses)
    }

    @Test
    fun `a second pause or resume from a late bar changes nothing`() {
        val pauses = mutableListOf<Boolean>()
        TurnDisplay.onPaused = { pauses += it }
        val display = display()
        display.listening(1)
        display.resume(1)
        display.pause(1)
        display.pause(1)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.LISTENING, "", paused = true), display.state)
        display.resume(1)
        display.resume(1)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.LISTENING, ""), display.state)
        assertEquals(listOf(true, false), pauses)
    }

    @Test
    fun `pause of another turn or after the listening does nothing`() {
        val pauses = mutableListOf<Boolean>()
        TurnDisplay.onPaused = { pauses += it }
        val display = display()
        display.listening(1)
        display.pause(2)
        display.transcribing(1)
        display.pause(1)
        display.resume(1)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.TRANSCRIBING, ""), display.state)
        assertEquals(emptyList(), pauses)
    }

    @Test
    fun `a new turn starts unpaused`() {
        val display = display()
        display.listening(1)
        display.pause(1)
        display.finished(1, "")
        display.listening(2)
        assertEquals(TurnDisplay.State(2, TurnDisplay.Phase.LISTENING, ""), display.state)
    }

    @Test
    fun `send stops a paused turn`() {
        var stops = 0
        TurnDisplay.onStopped = { stops++ }
        val display = display()
        display.listening(1)
        display.pause(1)
        display.stop(1)
        assertEquals(1, stops)
    }

    @Test
    fun `discard cancels the listening turn it names and its late result sends nothing`() {
        val commands = mutableListOf<String>()
        TurnDisplay.onCommand = { commands += it }
        val display = display()
        display.listening(1)
        display.pause(1)
        display.discard(1)
        assertEquals(1, cancelled)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.IDLE, ""), display.state)
        display.finished(1, "open notes")
        assertEquals(emptyList(), commands)
    }

    @Test
    fun `discard of another turn or after the listening does nothing`() {
        val display = display()
        display.listening(1)
        display.discard(2)
        display.transcribing(1)
        display.discard(1)
        assertEquals(0, cancelled)
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.TRANSCRIBING, ""), display.state)
    }

    @Test
    fun `a turn that starts in an empty chat goes back to the typing when the user discards it`() {
        val display = display()
        display.onType = {}
        display.type()
        display.listening(1)
        assertEquals(true, display.state.composing)
        display.discard(1)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, ""), display.state)
        assertEquals(1, cancelled)
    }

    @Test
    fun `a turn that starts in an empty chat and hears nothing goes back to the typing with a notice`() {
        val display = display()
        display.onType = {}
        display.type()
        display.listening(1)
        display.step(1, TurnStep.NO_SPEECH, "")
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", notice = TurnDisplay.Notice.NOT_HEARD), display.state)
    }

    @Test
    fun `a turn that starts in an empty chat keeps the chat while it listens, transcribes and ends`() {
        val commands = mutableListOf<String>()
        val display = display()
        display.onType = {}
        display.onCommand = { commands += it }
        display.type()
        display.listening(1)
        display.transcribing(1)
        assertEquals(true, display.state.composing)
        display.finished(1, "set a timer")
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.DONE, "set a timer", composing = true), display.state)
        assertEquals(listOf("set a timer"), commands)
    }

    @Test
    fun `a turn that starts out of the typing does not compose`() {
        val display = display()
        display.listening(1)
        assertEquals(false, display.state.composing)
        display.discard(1)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.IDLE, ""), display.state)
    }

    @Test
    fun `review stops the turn once and its transcript becomes a draft, not a command`() {
        var stopped = 0
        val commands = mutableListOf<String>()
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = {}
        display.onStopped = { stopped++ }
        display.onCommand = { commands += it }
        display.onTyped = { typed += it }
        display.type()
        display.listening(1)
        display.review(2)
        display.review(1)
        display.review(1)
        display.stop(1)
        assertEquals(2, stopped)
        display.transcribing(1)
        display.review(1)
        display.finished(1, "set a timer")
        assertEquals(2, stopped)
        assertEquals(emptyList(), commands)
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", draft = "set a timer"), display.state)
        assertEquals("set a timer", display.takeDraft())
        assertEquals("", display.takeDraft())
        display.typed("set a timer for 5 minutes")
        assertEquals(listOf("set a timer for 5 minutes"), typed)
    }

    @Test
    fun `typed words that the chat refuses go back to an empty chat, and the user can send them again`() {
        val typed = mutableListOf<String>()
        val display = display()
        display.onType = {}
        display.onTyped = { typed += it }
        display.type()
        display.typed("set a timer")
        display.returned("set a timer")
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", draft = "set a timer"), display.state)
        assertEquals("set a timer", display.takeDraft())
        display.typed("set a timer")
        assertEquals(listOf("set a timer", "set a timer"), typed)
    }

    @Test
    fun `spoken words that the chat refuses go back to the typing`() {
        val display = display()
        display.listening(1)
        display.finished(1, "new chat, set a timer")
        display.returned("set a timer")
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.TYPING, "", draft = "set a timer"), display.state)
    }

    @Test
    fun `refused words wait for the chat to open and do not end a recording`() {
        val display = display()
        display.returned("set a timer")
        assertEquals(TurnDisplay.Phase.IDLE, display.state.phase)
        display.compose()
        assertEquals(TurnDisplay.State(0, TurnDisplay.Phase.TYPING, "", draft = "set a timer"), display.state)
        display.listening(2)
        display.returned("call Peter")
        assertEquals(TurnDisplay.State(2, TurnDisplay.Phase.LISTENING, "", composing = true, draft = "call Peter"), display.state)
    }

    @Test
    fun `refused words of the floating input leave its capture as ended`() {
        val request = VoiceTouch(VoiceTouch.Mode.COMMAND)
        val display = display()
        display.onTalk = {}
        display.startFloating(request)
        display.attachFloating(request, 5L)
        display.finished(5L, "open settings")
        display.returned("open settings")
        assertEquals(TurnDisplay.State(5, TurnDisplay.Phase.IDLE, "", draft = "open settings", touch = request), display.state)
    }

    @Test
    fun `a draft over a task leaves the display idle`() {
        val display = display()
        display.listening(1)
        display.review(1)
        display.finished(1, "use Bolt")
        assertEquals(TurnDisplay.State(1, TurnDisplay.Phase.IDLE, "", draft = "use Bolt"), display.state)
    }

    @Test
    fun `talk with no microphone owner gives a notice, and a reply clears it`() {
        val seen = mutableListOf<TurnDisplay.Notice?>()
        val display = display()
        display.onReply = { _, _ -> }
        val listener: (TurnDisplay.State) -> Unit = { seen += it.notice }
        display.addListener(listener)
        display.talk()
        display.replyTyped("use Bolt", "task-1")
        display.removeListener(listener)
        assertEquals(listOf(TurnDisplay.Notice.NO_MICROPHONE, null), seen)
    }

    @Test
    fun `a blocked microphone gives no notice during a turn`() {
        val display = display()
        display.listening(1)
        display.blocked()
        assertEquals(null, display.state.notice)
    }
}
