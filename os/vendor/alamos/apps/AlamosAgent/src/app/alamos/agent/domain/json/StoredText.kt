package app.alamos.agent.domain.json

internal object StoredText {
    const val CUT_MARK = "…"

    fun cut(text: String, limit: Int): String {
        if (text.length <= limit) return text
        return text.take((limit - CUT_MARK.length).coerceAtLeast(0)).dropLastWhile(Char::isHighSurrogate) + CUT_MARK
    }
}
