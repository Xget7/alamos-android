package app.alamos.agent.domain.link

internal data class LinkFault(val path: String, val kind: Kind, val status: Int? = null, val detail: String? = null) {
    enum class Kind {
        REQUEST_NOT_WRITTEN,
        TIMEOUT,
        UNREACHABLE,
        ANSWER_WITHOUT_BODY,
        ANSWER_NOT_JSON,
        ANSWER_NOT_EVENT_STREAM,
        STREAM_REFUSED,
        SERVICE_ERROR,
    }

    fun line() = listOfNotNull(path, kind.name, status?.let { STATUS + it }, detail).joinToString(" ")

    companion object {
        private const val STATUS = "status="
        private const val BYTES = "bytes="
        private const val CODE = "code="

        fun bytes(count: Int) = BYTES + count

        fun code(code: String?) = CODE + code
    }
}
