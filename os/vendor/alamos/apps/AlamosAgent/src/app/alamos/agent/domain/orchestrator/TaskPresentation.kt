package app.alamos.agent.domain.orchestrator

internal data class TaskPresentation(val title: String, val description: String) {
    fun toWire() = mapOf(ServiceField.TITLE to title, ServiceField.DESCRIPTION to description)

    companion object {
        const val TITLE_LIMIT = 80
        const val DESCRIPTION_LIMIT = 300

        fun read(raw: Any?): TaskPresentation? {
            val fields = raw as? Map<*, *> ?: return null
            val title = line(fields[ServiceField.TITLE], TITLE_LIMIT) ?: return null
            val description = line(fields[ServiceField.DESCRIPTION], DESCRIPTION_LIMIT) ?: return null
            return TaskPresentation(title, description)
        }

        private fun line(raw: Any?, limit: Int): String? = (raw as? String)
            ?.takeIf { it.isNotBlank() && it.length <= limit && '\r' !in it && '\n' !in it }
            ?.trim()
    }
}
