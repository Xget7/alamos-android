package app.alamos.agent.domain.turn

import app.alamos.agent.domain.wake.VoiceTouch

internal object TurnDisplay {
    enum class Phase {
        IDLE,

        LISTENING,

        TRANSCRIBING,

        DONE,

        NOT_HEARD,

        TYPING,
    }

    enum class Notice { NOT_HEARD, NO_MICROPHONE }

    data class State(
        val turnId: Long,
        val phase: Phase,
        val transcript: String,
        val paused: Boolean = false,
        val composing: Boolean = false,
        val drafts: Boolean = false,
        val draft: String = "",
        val notice: Notice? = null,
        val keyboard: Boolean = false,
        val compact: Boolean = false,
        val touch: VoiceTouch? = null,
    )

    var state = State(0, Phase.IDLE, "")
        private set

    private val listeners = LinkedHashSet<(State) -> Unit>()

    var onDismissed: (() -> Unit)? = null

    var onStopped: (() -> Unit)? = null

    var onPaused: ((Boolean) -> Unit)? = null

    var onTalk: ((VoiceTouch) -> Unit)? = null

    var onCommand: ((String) -> Unit)? = null
    var onPlayback: ((PlaybackCommand) -> Unit)? = null

    private var pendingChat = false
    var onType: (() -> Unit)? = null
        set(value) {
            field = value
            if (value != null && pendingChat) openChat()
        }

    var onTyped: ((String) -> Unit)? = null

    /** A reply to the task that the session shows. The task ID is the target of the reply. */
    var onReply: ((String, String?) -> Unit)? = null

    private val inTurn: Boolean get() = state.phase == Phase.LISTENING || state.phase == Phase.TRANSCRIBING

    fun addListener(listener: (State) -> Unit) {
        listeners += listener
    }

    fun removeListener(listener: (State) -> Unit) {
        listeners -= listener
    }

    fun listening(turnId: Long, openChat: Boolean = false, compact: Boolean = false) {
        val compose = !compact && (openChat || (state.phase == Phase.TYPING && state.transcript.isEmpty()))
        show(State(turnId, Phase.LISTENING, "", composing = compose, compact = compact))
    }

    fun startFloating(request: VoiceTouch): Boolean {
        val start = onTalk ?: return false
        if (inTurn || request.mode == VoiceTouch.Mode.CHAT) return false
        show(State(0, Phase.LISTENING, "", touch = request, drafts = request.mode == VoiceTouch.Mode.DICTATE))
        start(request)
        return true
    }

    fun attachFloating(request: VoiceTouch, turnId: Long): Boolean {
        if (state.touch !== request || !listensTo(0)) return false
        show(state.copy(turnId = turnId))
        return true
    }

    fun cancelFloating(request: VoiceTouch) {
        if (state.touch !== request || !inTurn) return
        val started = state.turnId != 0L
        show(State(0, Phase.IDLE, ""))
        if (started) onDismissed?.invoke()
    }

    fun transcribing(turnId: Long) {
        if (listensTo(turnId)) update(turnId, Phase.TRANSCRIBING)
    }

    fun finished(turnId: Long, text: String) {
        if (!inTurn || turnId != state.turnId) return
        val drafts = state.drafts
        if ((state.compact || state.touch?.mode == VoiceTouch.Mode.COMMAND) && !drafts) {
            val playback = PlaybackCommand.from(text)
            if (playback != null) {
                rest(turnId)
                onPlayback?.invoke(playback)
                return
            }
        }
        when {
            text.isEmpty() -> rest(turnId)
            drafts -> rest(turnId, draft = text)
            else -> update(turnId, Phase.DONE, text)
        }
        if (!drafts && text.isNotEmpty()) onCommand?.invoke(text)
    }

    fun notHeard(turnId: Long) {
        if (!inTurn || turnId != state.turnId) return
        if (state.compact || state.touch != null) return rest(turnId)
        if (state.composing) return rest(turnId, notice = Notice.NOT_HEARD)
        show(State(turnId, Phase.NOT_HEARD, "", notice = Notice.NOT_HEARD))
    }

    fun step(turnId: Long, step: TurnStep, text: String): Boolean {
        when (step) {
            TurnStep.TRANSCRIBING -> transcribing(turnId)
            TurnStep.FINAL -> finished(turnId, text)
            TurnStep.FAILED, TurnStep.NO_SPEECH -> notHeard(turnId)
        }
        return step == TurnStep.TRANSCRIBING
    }

    fun talk() {
        if (inTurn) return
        val start = onTalk ?: return blocked()
        start(VoiceTouch(VoiceTouch.Mode.CHAT))
    }

    fun blocked() {
        if (state.touch != null && listensTo(0)) return rest(0, notice = Notice.NO_MICROPHONE)
        if (!inTurn) show(state.copy(notice = Notice.NO_MICROPHONE))
    }

    fun openChat() {
        val open = onType
        pendingChat = open == null
        if (open == null) return
        if (!inTurn && state.phase != Phase.TYPING) compose()
        open()
    }

    fun type() {
        val open = onType ?: return
        if (inTurn) return
        if (state.phase != Phase.TYPING) show(State(0, Phase.TYPING, "", keyboard = true))
        open()
    }

    fun compose() {
        if (!inTurn) show(State(0, Phase.TYPING, "", draft = state.draft))
    }

    fun typed(text: String) {
        val request = text.trim()
        if (state.phase != Phase.TYPING || state.transcript.isNotEmpty() || request.isEmpty()) return
        show(State(0, Phase.TYPING, request))
        onTyped?.invoke(request)
    }

    fun replyTyped(text: String, taskId: String?) {
        val reply = text.trim()
        if (inTurn || reply.isEmpty()) return
        if (state.notice != null) show(state.copy(notice = null))
        onReply?.invoke(reply, taskId)
    }

    /** The chat did not take these words, so they go back to the text field. */
    fun returned(text: String) {
        val next = when {
            state.phase != Phase.TYPING && state.phase != Phase.DONE -> state
            state.touch != null -> state.copy(phase = Phase.IDLE, transcript = "")
            else -> state.copy(phase = Phase.TYPING, transcript = "")
        }
        show(next.copy(draft = text))
    }

    fun stop(turnId: Long) {
        if (listensTo(turnId)) onStopped?.invoke()
    }

    fun review(turnId: Long) {
        if (!listensTo(turnId) || state.drafts) return
        show(state.copy(drafts = true))
        onStopped?.invoke()
    }

    fun takeDraft(): String {
        val draft = state.draft
        if (draft.isNotEmpty()) state = state.copy(draft = "")
        return draft
    }

    fun pause(turnId: Long) = hold(turnId, true)

    fun resume(turnId: Long) = hold(turnId, false)

    private fun hold(turnId: Long, paused: Boolean) {
        if (!listensTo(turnId) || state.paused == paused) return
        onPaused?.invoke(paused)
        show(state.copy(paused = paused))
    }

    fun discard(turnId: Long) {
        if (!listensTo(turnId)) return
        rest(0)
        onDismissed?.invoke()
    }

    fun hidden(byUser: Boolean) {
        val cancels = inTurn
        if (cancels && !byUser) return
        if (state.phase != Phase.IDLE || state.compact) show(State(0, Phase.IDLE, ""))
        if (cancels) onDismissed?.invoke()
    }

    private fun listensTo(turnId: Long) = state.phase == Phase.LISTENING && turnId == state.turnId

    private fun rest(turnId: Long, draft: String = "", notice: Notice? = null) {
        if (state.touch != null) {
            show(State(turnId, Phase.IDLE, "", draft = draft, notice = notice, touch = state.touch))
            return
        }
        val next = if (state.composing) State(0, Phase.TYPING, "") else State(turnId, Phase.IDLE, "", compact = state.compact)
        show(next.copy(draft = draft, notice = notice))
    }

    private fun update(turnId: Long, phase: Phase, text: String = "") {
        if (turnId == state.turnId) show(State(turnId, phase, text, composing = state.composing, drafts = state.drafts, touch = state.touch,
            compact = state.compact && phase == Phase.TRANSCRIBING))
    }

    private fun show(next: State) {
        state = next
        for (listener in listeners.toList()) listener(next)
    }
}
