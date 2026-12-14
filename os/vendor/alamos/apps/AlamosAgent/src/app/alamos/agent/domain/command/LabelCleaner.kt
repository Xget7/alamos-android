package app.alamos.agent.domain.command

import app.alamos.agent.domain.snapshot.text.SnapshotText
import app.alamos.agent.domain.snapshot.text.UntrustedText

internal data class Label(val text: String) {
    private val start: String? = if (text.endsWith(Language.CUT_MARK)) text.dropLast(Language.CUT_MARK.length) else null

    fun matches(name: String?): Boolean = name != null && if (start == null) name == text else name.startsWith(start)
}

internal object LabelCleaner {
    private const val BREAKERS_PATTERN = "[\"<>]"

    private val breakers = Regex(BREAKERS_PATTERN)
    private val spaces = Regex(SnapshotText.SPACES_AND_BREAKS_PATTERN)

    fun clean(raw: String): String = cut(whole(raw))

    fun target(written: String): Label? {
        val marked = written.endsWith(Language.CUT_MARK)
        val body = whole(if (marked) written.dropLast(Language.CUT_MARK.length) else written)
        if (body.isEmpty()) return null
        val cut = cut(body)
        return Label(if (marked && !cut.endsWith(Language.CUT_MARK)) cut + Language.CUT_MARK else cut)
    }

    fun whole(raw: String) = UntrustedText.normalize(raw).replace(breakers, "").replace(spaces, " ").trim()

    fun cut(text: String): String {
        if (text.codePointCount(0, text.length) <= Limits.LABEL_CUT) return text
        return text.substring(0, text.offsetByCodePoints(0, Limits.LABEL_CUT)).trimEnd() + Language.CUT_MARK
    }
}
