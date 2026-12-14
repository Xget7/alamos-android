package app.alamos.agent.domain.function

import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.Limits
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

internal object FunctionLimits {
    const val ID_PATTERN = "[a-z][a-zA-Z0-9]{2,63}"
    const val PARAMETER_PATTERN = "[a-z][a-zA-Z0-9_]{0,63}"
    const val SPACES_PATTERN = "\\s+"
    const val MAX_LABEL = 100
    const val MAX_DOES = 200
    const val MAX_PARAMETER_DOES = 1_500
    const val MAX_PARAMETERS = 16
    const val MAX_PER_APP = 50
    const val MAX_FUNCTIONS = 200
    const val SPACE = " "
}

internal class FunctionList(private val catalog: FunctionCatalog) {
    private class Read(val ticket: Long, val functions: List<PublishedFunction>)

    private val tickets = AtomicLong()
    private val latest = AtomicReference(Read(0, emptyList()))

    fun refresh() {
        val ticket = tickets.incrementAndGet()
        catalog.read { found -> latest.updateAndGet { if (ticket > it.ticket) Read(ticket, found) else it } }
    }

    fun offered(): List<PublishedFunction> = offered(latest.get().functions)

    companion object {
        private val ORDER = compareBy<PublishedFunction>({ it.target }, { it.name.function }, { it.name.app })
        private val ID = Regex(FunctionLimits.ID_PATTERN)
        private val PARAMETER = Regex(FunctionLimits.PARAMETER_PATTERN)
        private val PACKAGE = Regex(Language.PACKAGE_PATTERN)
        private val SPACES = Regex(FunctionLimits.SPACES_PATTERN)

        fun offered(functions: List<PublishedFunction>): List<PublishedFunction> = functions
            .filter { it.alamos && fits(it) }
            .distinctBy { it.name }
            .sortedWith(ORDER)
            .groupBy { it.name.app }
            .values
            .flatMap { it.take(FunctionLimits.MAX_PER_APP) }
            .sortedWith(ORDER)
            .take(FunctionLimits.MAX_FUNCTIONS)
            .map { it.copy(label = label(it)) }

        private fun fits(function: PublishedFunction): Boolean =
            isPackage(function.name.app) &&
                isPackage(function.target) &&
                ID.matches(function.name.function) &&
                isLine(function.does, FunctionLimits.MAX_DOES) &&
                function.parameters.size <= FunctionLimits.MAX_PARAMETERS &&
                function.parameters.distinctBy { it.name }.size == function.parameters.size &&
                function.parameters.all { PARAMETER.matches(it.name) && isLine(it.does, FunctionLimits.MAX_PARAMETER_DOES) }

        private fun isPackage(name: String): Boolean = name.length <= Limits.MAX_PACKAGE && PACKAGE.matches(name)

        private fun isLine(text: String, max: Int): Boolean = text.isNotBlank() && text.length <= max && text.lines().size == 1

        private fun label(function: PublishedFunction): String =
            function.label.replace(SPACES, FunctionLimits.SPACE).trim().take(FunctionLimits.MAX_LABEL).trim().ifEmpty { function.target }
    }
}
