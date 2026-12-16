package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen

internal class AppSearch(val query: String) {
    var opened = false
    var typed = false
    var submitted = false

    fun field(screen: Screen) = screen.listed.singleOrNull {
        it.role == Role.EDIT && !it.password && Flag.FOCUSED in it.flags && Flag.DISABLED !in it.flags &&
            (it.searchInput || searchHint(it.hint))
    }

    fun opener(screen: Screen) = screen.listed.singleOrNull {
        it.role != Role.EDIT && Flag.TAP in it.flags && Flag.DISABLED !in it.flags &&
            (it.searchInput || searchHint(it.fullLabel))
    }

    fun results(screen: Screen): Boolean {
        if (screen.elements.any { it.password || it.role == Role.EDIT && Flag.FOCUSED in it.flags }) return false
        val labels = screen.listed
        return labels.any { it.fullLabel.equals(query, true) || it.childLabels.any { label -> label.equals(query, true) } } &&
            labels.any { Flag.SCROLL in it.flags } &&
            labels.any { Flag.TAP in it.flags && it.fullLabel?.let(resultControl::matches) == true }
    }

    companion object {
        /** An app can count its active filters in the label, such as "Filtros (2)". */
        private val resultControl = Regex("^(filters?|sort( by)?|filtros|filtrar|ordenar( por)?)( \\(\\d+\\))?$", RegexOption.IGNORE_CASE)
        private val hint = Regex("^(search|buscar|buscá)( (in|en) .+)?$", RegexOption.IGNORE_CASE)
        fun searchHint(text: String?) = text != null && hint.matches(text)
    }
}
