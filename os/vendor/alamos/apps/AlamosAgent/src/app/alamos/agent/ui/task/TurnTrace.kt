package app.alamos.agent.ui.task

import app.alamos.agent.domain.agent.TurnEnd

internal class TurnTrace(private val clock: () -> Long, private val line: (String) -> Unit) {
    private var key: String? = null
    private var sentAt = 0L
    private var firstText: Long? = null
    private var firstActivity: Long? = null
    private val models = mutableListOf<String>()

    fun sent(key: String) {
        this.key = key
        sentAt = clock()
        firstText = null
        firstActivity = null
        models.clear()
    }

    fun firstText(key: String) {
        if (key == this.key && firstText == null) firstText = clock() - sentAt
    }

    fun firstActivity(key: String) {
        if (key == this.key && firstActivity == null) firstActivity = clock() - sentAt
    }

    fun round(key: String, model: String?) {
        if (key == this.key) models += model ?: UNKNOWN_MODEL
    }

    fun ended(key: String, end: TurnEnd) {
        if (key != this.key) return
        this.key = null
        line(
            listOf(
                TURN + key,
                FIRST_TEXT_MS + (firstText?.toString() ?: NONE),
                FIRST_ACTIVITY_MS + (firstActivity?.toString() ?: NONE),
                COMPLETE_MS + (clock() - sentAt),
                ROUNDS + models.size,
                MODELS + models.joinToString(MODEL_SEPARATOR).ifEmpty { NONE },
                END + end::class.simpleName,
            ).joinToString(" "),
        )
    }

    private companion object {
        const val TURN = "turn="
        const val FIRST_TEXT_MS = "first_text_ms="
        const val FIRST_ACTIVITY_MS = "first_activity_ms="
        const val COMPLETE_MS = "complete_ms="
        const val ROUNDS = "rounds="
        const val MODELS = "models="
        const val END = "end="
        const val NONE = "-"
        const val UNKNOWN_MODEL = "?"
        const val MODEL_SEPARATOR = ","
    }
}
