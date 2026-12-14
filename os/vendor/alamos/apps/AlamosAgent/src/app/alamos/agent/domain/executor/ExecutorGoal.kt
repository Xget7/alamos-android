package app.alamos.agent.domain.executor

internal object ExecutorGoal {
    const val MAX_TURN_CHARS = 8_000
    private const val SEPARATOR = "\n"
    const val MAX_CHARS = 2 * MAX_TURN_CHARS + SEPARATOR.length

    fun of(original: String?, latest: String): String =
        if (original == null || original == latest) latest else original + SEPARATOR + latest
}
