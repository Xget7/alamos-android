package app.alamos.agent.domain.wake

enum class WakePhrase(val id: String, private val heard: Regex) {
    HEY_ALAMOS(
        "hey_alamos",
        Regex("""\b(hey|hi|they|eh)\W{0,3}[hy]?'?[aá]+l+[aeiou]+h?\W{0,2}m[aeiou]+[a-z']*""", RegexOption.IGNORE_CASE),
    );

    fun commandAfter(transcript: String): String? {
        val match = heard.find(transcript) ?: return null
        return transcript.substring(match.range.last + 1).trimStart(' ', ',', '.', '!', '?')
    }
}
