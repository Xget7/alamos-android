package app.alamos.agent.ui.bar

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.bar.BarMode

internal fun barModeOf(phase: TurnDisplay.Phase): BarMode = when (phase) {
    TurnDisplay.Phase.IDLE, TurnDisplay.Phase.DONE, TurnDisplay.Phase.TYPING -> BarMode.IDLE
    TurnDisplay.Phase.LISTENING -> BarMode.CAPTURE
    TurnDisplay.Phase.TRANSCRIBING -> BarMode.PROCESSING
    TurnDisplay.Phase.NOT_HEARD -> BarMode.NOTHING_HEARD
}
