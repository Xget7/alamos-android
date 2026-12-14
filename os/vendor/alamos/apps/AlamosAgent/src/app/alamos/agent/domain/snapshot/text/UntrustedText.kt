package app.alamos.agent.domain.snapshot.text

import java.text.Normalizer

internal object UntrustedText {
    const val MAX_LENGTH = 300
    private val SPACES_AND_BREAKS = Regex(SnapshotText.SPACES_AND_BREAKS_PATTERN)
    private val INVISIBLE = Regex(SnapshotText.INVISIBLE_PATTERN)
    private val LESS_THAN_LOOKALIKES = Regex(SnapshotText.LESS_THAN_LOOKALIKES_PATTERN)
    private val GREATER_THAN_LOOKALIKES = Regex(SnapshotText.GREATER_THAN_LOOKALIKES_PATTERN)
    private val PLAIN = Regex(SnapshotText.PLAIN_NAME_PATTERN)

    fun quote(text: String, limit: Int = MAX_LENGTH): String =
        "\"" + escapeWithin(oneLine(text), limit) + "\""

    fun name(text: String): String = if (PLAIN.matches(text)) text else quote(text)

    private fun oneLine(text: String) = normalize(text).replace(SPACES_AND_BREAKS, " ").trim()

    fun normalize(text: String): String =
        Normalizer.normalize(text.replace(INVISIBLE, ""), Normalizer.Form.NFKC)
            .replace(LESS_THAN_LOOKALIKES, "<")
            .replace(GREATER_THAN_LOOKALIKES, ">")

    private fun escapeWithin(text: String, limit: Int): String {
        val out = StringBuilder(minOf(text.length, limit) + SnapshotText.CUT_MARK.length)
        var index = 0
        while (index < text.length) {
            val codePoint = text.codePointAt(index)
            val entity = entity(codePoint)
            if (out.length + (entity?.length ?: Character.charCount(codePoint)) > limit) {
                return out.append(SnapshotText.CUT_MARK).toString()
            }
            if (entity == null) out.appendCodePoint(codePoint) else out.append(entity)
            index += Character.charCount(codePoint)
        }
        return out.toString()
    }

    private fun entity(codePoint: Int): String? = when (codePoint) {
        '&'.code -> SnapshotText.AMPERSAND_ESCAPED
        '<'.code -> SnapshotText.LESS_THAN_ESCAPED
        '>'.code -> SnapshotText.GREATER_THAN_ESCAPED
        '"'.code -> SnapshotText.QUOTE_ESCAPED
        else -> null
    }
}
