package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.ScreenName

/**
 * Gives each hidden session its own name.
 * The system removes a closed session a moment after the close, and refuses a new session with the same name until then.
 * A task that starts in that moment would fail.
 */
internal class SessionNames {
    private var given = 0

    fun next(screen: ScreenName) = "Alamos ${screen.name} ${++given}"
}
