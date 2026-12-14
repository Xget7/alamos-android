package app.alamos.agent.domain.planner.read

internal enum class ArgumentType(val wording: String) {
    TEXT(ReadToolText.TYPE_TEXT),
    WHOLE_NUMBER(ReadToolText.TYPE_WHOLE_NUMBER),
    TEXT_LIST(ReadToolText.TYPE_TEXT_LIST),
}

internal data class Argument(val name: String, val type: ArgumentType, val description: String)

internal class Arguments(private val values: Map<String, Any>) {
    fun text(name: String): String? = values[name] as String?

    fun number(name: String): Long? = values[name] as Long?

    @Suppress("UNCHECKED_CAST")
    fun texts(name: String): List<String> = values[name] as List<String>? ?: emptyList()
}

internal class ReadTool(
    val name: String,
    val description: String,
    val arguments: List<Argument>,
    val example: String,
    val maxResultCharacters: Int,
    val whenEmpty: String,
    val whenCut: String,
    val validate: (Arguments) -> Unit = {},
    val read: (Arguments) -> Sequence<String>,
)

internal data class ReadCall(val id: String, val tool: String, val arguments: Map<String, Any?>)

internal data class ReadResult(val callId: String, val text: String, val failed: Boolean)
