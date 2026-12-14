package app.alamos.agent.domain.command

internal class Words(words: String) {
    private val word = Regex(WORD_OPEN + words + WORD_CLOSE)

    fun named(identity: String): Boolean = word.containsMatchIn(identity.lowercase().replace(notAWord, " "))

    fun namedInIdentifier(identifier: String): Boolean = named(identifier.replace(wordStart, " "))

    private companion object {
        const val WORD_START_PATTERN = "(?<=[\\p{Ll}\\p{N}])(?=\\p{Lu})"
        const val NOT_A_WORD_PATTERN = "[^\\p{L}\\p{N}]+"
        const val WORD_OPEN = "(^| )("
        const val WORD_CLOSE = ")( |$)"

        val notAWord = Regex(NOT_A_WORD_PATTERN)
        val wordStart = Regex(WORD_START_PATTERN)
    }
}

internal val OrderOrPay = Words(
    "request|order|pay|buy|purchase|checkout|subscribe|book|reserve|confirm|choose|" +
        "pedir|pagar|solicitar|comprar|abonar|reservar|confirmar|elegir|elige",
)

internal val CannotUndo = Words(
    "send|delete|remove|erase|reset|uninstall|post|publish|submit|forward|reply|empty|discard|call|videocall|" +
        "enviar|borrar|eliminar|publicar|responder|reenviar|desinstalar|vaciar|descartar|llamar|llamada|videollamada",
)
