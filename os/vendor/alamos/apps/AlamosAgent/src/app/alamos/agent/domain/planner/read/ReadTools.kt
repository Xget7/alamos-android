package app.alamos.agent.domain.planner.read

import app.alamos.agent.domain.snapshot.text.UntrustedText

internal class ReadTools(val all: List<ReadTool>) {
    private class Entry(val tool: ReadTool) {
        val arguments = tool.arguments.associateBy { it.name }
        val resultOpen = ReadToolText.RESULT_OPEN + tool.name + ReadToolText.RESULT_OPEN_END
        val errorOpen = ReadToolText.ERROR_OPEN + tool.name + ReadToolText.ERROR_OPEN_END
        val accepted = if (tool.arguments.isEmpty()) {
            ReadToolText.NO_ARGUMENTS + ReadToolText.EXAMPLE + tool.example
        } else {
            ReadToolText.ARGUMENTS_OF + tool.name + ": " +
                tool.arguments.joinToString(", ") {
                    it.name + " (" + it.type.wording + ')'
                } + '.' + ReadToolText.EXAMPLE + tool.example
        }
    }

    private val entries = all.associate { it.name to Entry(it) }
    private val unknownToolList =
        ReadToolText.UNKNOWN_TOOL_LIST + all.joinToString(", ") { it.name } + '.'

    init {
        require(entries.size == all.size)
        require(all.all { NAME.matches(it.name) })
    }

    fun withTool(tool: ReadTool): ReadTools = ReadTools(all + tool)

    fun run(call: ReadCall): ReadResult = wrapped(call, answer(call))

    fun plain(call: ReadCall): ReadResult = answer(call).let { ReadResult(call.id, it.text, it.failed) }

    fun refuse(call: ReadCall, reason: String): ReadResult {
        val entry = entries[call.tool] ?: return wrapped(call, unknown(call))
        return wrapped(call, Answer(entry, reason, failed = true))
    }

    private class Answer(val entry: Entry?, val text: String, val failed: Boolean)

    private fun answer(call: ReadCall): Answer {
        val entry = entries[call.tool] ?: return unknown(call)
        val arguments = try {
            checked(entry, call.arguments)
        } catch (refused: IllegalArgumentException) {
            return Answer(entry, refused.message + entry.accepted, failed = true)
        }
        return try {
            Answer(entry, render(entry, entry.tool.read(arguments)), failed = false)
        } catch (cause: Exception) {
            Answer(entry, ReadToolText.READ_FAILED, failed = true)
        }
    }

    private fun unknown(call: ReadCall) =
        Answer(null, ReadToolText.UNKNOWN_TOOL + UntrustedText.quote(call.tool) + unknownToolList, failed = true)

    private fun wrapped(call: ReadCall, answer: Answer): ReadResult {
        val entry = answer.entry
        val text = when {
            entry == null -> ReadToolText.ERROR_PLAIN_OPEN + answer.text + ReadToolText.ERROR_CLOSE
            answer.failed -> entry.errorOpen + answer.text + ReadToolText.ERROR_CLOSE
            else -> entry.resultOpen + '\n' + answer.text + '\n' + ReadToolText.RESULT_CLOSE
        }
        return ReadResult(call.id, text, answer.failed)
    }

    private fun checked(entry: Entry, sent: Map<String, Any?>): Arguments {
        for (name in sent.keys) {
            require(name in entry.arguments) {
                ReadToolText.UNKNOWN_ARGUMENT + UntrustedText.quote(name) + '.'
            }
        }
        val values = HashMap<String, Any>()
        for (argument in entry.tool.arguments) {
            val value = sent[argument.name] ?: continue
            values[argument.name] = requireNotNull(typed(argument.type, value)) {
                ReadToolText.ARGUMENT + argument.name + ReadToolText.MUST_BE + argument.type.wording + '.'
            }
        }
        return Arguments(values).also(entry.tool.validate)
    }

    private fun typed(type: ArgumentType, value: Any): Any? = when (type) {
        ArgumentType.TEXT -> (value as? String)?.takeIf { it.length <= ReadToolLimits.ARGUMENT_TEXT_CHARACTERS }
        ArgumentType.WHOLE_NUMBER -> when (value) {
            is Int -> value.toLong()
            is Long -> value
            is Double -> value.toLong().takeIf { it.toDouble() == value }
            else -> null
        }?.takeIf { it >= 0 }
        ArgumentType.TEXT_LIST -> (value as? List<*>)?.takeIf { list ->
            list.size <= ReadToolLimits.ARGUMENT_LIST_ITEMS && list.all { it is String && it.length <= ReadToolLimits.ARGUMENT_TEXT_CHARACTERS }
        }
    }

    private fun render(entry: Entry, lines: Sequence<String>): String {
        val kept = ArrayList<String>()
        var used = 0
        var cut = false
        for (line in lines) {
            check(line.none { it in ReadToolText.STRUCTURE_CHARACTERS })
            if (used + 1 + line.length > entry.tool.maxResultCharacters) {
                cut = true
                break
            }
            used += 1 + line.length
            kept += line
        }
        val note = when {
            cut -> ReadToolText.CUT + entry.tool.whenCut
            kept.isEmpty() -> entry.tool.whenEmpty
            else -> null
        }
        if (note != null) kept += note
        return kept.joinToString("\n")
    }

    private companion object {
        val NAME = Regex(ReadToolText.TOOL_NAME_PATTERN)
    }
}
