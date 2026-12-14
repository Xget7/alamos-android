package app.alamos.agent.domain.turn

internal fun opensChat(touched: Boolean, compactWake: Boolean, locked: Boolean): Boolean =
    (touched || !compactWake) && !locked

private val newChatPrefix = Regex("""^in a new chat[,:]?\s+""", RegexOption.IGNORE_CASE)

internal fun newChatRequest(text: String): String? {
    val prefix = newChatPrefix.find(text) ?: return null
    return text.substring(prefix.range.last + 1).takeIf { request -> request.any(Char::isLetterOrDigit) }
}
