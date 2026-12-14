package app.alamos.agent.ui.bar

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.bar.link.BarAction

internal class BarActions(private val post: (() -> Unit) -> Unit) {
    fun act(action: Int, turn: Long) {
        post { actOnMain(action, turn) }
    }

    private fun actOnMain(action: Int, turn: Long) {
        when (action) {
            BarAction.TALK -> TurnDisplay.talk()
            BarAction.TYPE -> TurnDisplay.type()
            BarAction.STOP -> TurnDisplay.stop(turn)
            BarAction.DISCARD -> TurnDisplay.discard(turn)
            BarAction.PAUSE -> TurnDisplay.pause(turn)
            BarAction.RESUME -> TurnDisplay.resume(turn)
        }
    }
}
