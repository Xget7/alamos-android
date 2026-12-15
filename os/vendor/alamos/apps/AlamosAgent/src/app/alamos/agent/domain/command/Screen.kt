package app.alamos.agent.domain.command

internal data class Range(val now: Float, val min: Float, val max: Float) {
    fun shows(level: Int) = Math.round(now) == level
}

internal data class Element(
    val handle: Int,
    val role: Role,
    val flags: Set<Flag>,
    val text: String? = null,
    val description: String? = null,
    val hint: String? = null,
    val childLabels: List<String> = emptyList(),
    val range: Range? = null,
    val name: String? = null,
    val verticalCenter: Int? = null,
    val height: Int? = null,
    val searchInput: Boolean = false,
) {
    val fullLabel: String? = ownLabel() ?: joinedLabel()

    val label: String? = fullLabel?.let(LabelCleaner::cut)

    val password: Boolean get() = Flag.PASSWORD in flags

    private val acts: Boolean get() = Flag.TAP in flags || Flag.SCROLL in flags || Flag.LONG in flags || range != null || role == Role.EDIT || role == Role.CHK

    val listed: Boolean get() = label != null || acts

    private fun ownLabel(): String? {
        val shown = if (password) listOf(name, hint, description) else listOf(if (role == Role.EDIT) name else null, text, if (role == Role.EDIT) hint else null, description)
        return shown.firstNotNullOfOrNull(::cleaned)
    }

    private fun joinedLabel(): String? =
        if (Flag.TAP in flags) cleaned(childLabels.joinToString(" ")) else null

    private fun cleaned(raw: String?): String? = raw?.let(LabelCleaner::whole)?.takeIf { it.isNotEmpty() }
}

internal data class Screen(val app: PackageName?, val elements: List<Element>) {
    val listed: List<Element> by lazy { elements.filter { it.listed } }

    val empty: Boolean get() = app == null && elements.isEmpty()
}
