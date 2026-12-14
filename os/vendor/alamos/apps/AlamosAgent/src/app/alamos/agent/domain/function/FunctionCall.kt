package app.alamos.agent.domain.function

import app.alamos.agent.domain.command.StepClass

data class FunctionName(val app: String, val function: String)

data class FunctionCall(val name: FunctionName, val text: Map<String, String>)

sealed interface FunctionOutcome {
    data class Returned(val value: String?) : FunctionOutcome

    data class Failed(val code: Int, val message: String?) : FunctionOutcome

    data object Unavailable : FunctionOutcome
}

fun interface FunctionCaller {
    fun call(call: FunctionCall, done: (FunctionOutcome) -> Unit): AutoCloseable
}

data class FunctionParameter(val name: String, val required: Boolean, val does: String)

internal data class PublishedFunction(
    val name: FunctionName,
    val target: String,
    val label: String,
    val does: String,
    val parameters: List<FunctionParameter>,
    val alamosClass: StepClass?,
    val standard: Long?,
    val shows: Boolean = false,
) {
    val alamos: Boolean get() = standard != null && alamosClass != null
}

internal fun interface FunctionCatalog {
    fun read(done: (List<PublishedFunction>) -> Unit)
}
