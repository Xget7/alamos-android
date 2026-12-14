package app.alamos.agent.ui.session

import app.alamos.agent.domain.turn.TurnDisplay

internal data class TurnScene(val words: String, val closesOnTouch: Boolean, val takesFocus: Boolean)

internal fun sceneOf(state: TurnDisplay.State): TurnScene? = when (state.phase) {
    TurnDisplay.Phase.IDLE, TurnDisplay.Phase.TYPING -> null
    TurnDisplay.Phase.LISTENING, TurnDisplay.Phase.TRANSCRIBING -> TurnScene("", closesOnTouch = false, takesFocus = true)
    TurnDisplay.Phase.DONE -> TurnScene(state.transcript, closesOnTouch = true, takesFocus = false)
    TurnDisplay.Phase.NOT_HEARD -> TurnScene("", closesOnTouch = true, takesFocus = false)
}
