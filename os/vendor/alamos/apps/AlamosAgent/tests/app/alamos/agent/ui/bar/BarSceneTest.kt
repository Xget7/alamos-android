package app.alamos.agent.ui.bar

import app.alamos.agent.domain.turn.TurnDisplay
import app.alamos.bar.BarMode
import kotlin.test.Test
import kotlin.test.assertEquals

class BarSceneTest {
    @Test
    fun `the system bar shows the group of each phase of a turn`() {
        val expected = mapOf(
            TurnDisplay.Phase.IDLE to BarMode.IDLE,
            TurnDisplay.Phase.LISTENING to BarMode.CAPTURE,
            TurnDisplay.Phase.TRANSCRIBING to BarMode.PROCESSING,
            TurnDisplay.Phase.DONE to BarMode.IDLE,
            TurnDisplay.Phase.NOT_HEARD to BarMode.NOTHING_HEARD,
            TurnDisplay.Phase.TYPING to BarMode.IDLE,
        )
        assertEquals(expected, TurnDisplay.Phase.entries.associateWith(::barModeOf))
    }
}
