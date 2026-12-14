package app.alamos.agent.domain.json

internal class JsonError(message: String) : Exception(message)

internal object JsonText {
    private const val MAX_DEPTH = 64
    private const val HEX_DIGITS = "0123456789abcdef"
    private const val TRUE = "true"
    private const val FALSE = "false"
    private const val NULL = "null"
    private const val NOT_JSON = "Not JSON at "
    private const val TOO_DEEP = "JSON nested deeper than $MAX_DEPTH at "
    private const val NO_JSON_FORM = "No JSON form for "
    private const val NOT_FINITE = "No JSON form for a number that is not finite"
    private const val NOT_FINITE_AT = "JSON number is not finite at "

    fun write(value: Any?): String = StringBuilder().also { append(it, value) }.toString()

    fun read(text: String): Any? {
        val reader = Reader(text)
        val value = reader.value(0)
        reader.end()
        return value
    }

    private fun append(out: StringBuilder, value: Any?) {
        when (value) {
            null -> out.append(NULL)
            is String -> string(out, value)
            is Boolean -> out.append(if (value) TRUE else FALSE)
            is Int, is Long -> out.append(value.toString())
            is Double -> {
                require(value.isFinite()) { NOT_FINITE }
                if (value == Math.rint(value) && Math.abs(value) < 1e15) out.append(value.toLong()) else out.append(value)
            }
            is Map<*, *> -> {
                out.append('{')
                var first = true
                for ((key, item) in value) {
                    if (!first) out.append(',')
                    first = false
                    string(out, key as String)
                    out.append(':')
                    append(out, item)
                }
                out.append('}')
            }
            is List<*> -> {
                out.append('[')
                value.forEachIndexed { index, item ->
                    if (index > 0) out.append(',')
                    append(out, item)
                }
                out.append(']')
            }
            else -> throw IllegalArgumentException(NO_JSON_FORM + value.javaClass.name)
        }
    }

    private fun string(out: StringBuilder, text: String) {
        out.append('"')
        for (char in text) {
            when (char) {
                '"' -> out.append("\\\"")
                '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n")
                '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (char < ' ') {
                    out.append("\\u00").append(HEX_DIGITS[char.code shr 4]).append(HEX_DIGITS[char.code and 0xF])
                } else {
                    out.append(char)
                }
            }
        }
        out.append('"')
    }

    private class Reader(private val text: String) {
        private var at = 0

        fun end() {
            space()
            if (at != text.length) fail()
        }

        fun value(depth: Int): Any? {
            if (depth > MAX_DEPTH) throw JsonError(TOO_DEEP + at)
            space()
            if (at >= text.length) fail()
            return when (val char = text[at]) {
                '{' -> objectValue(depth)
                '[' -> listValue(depth)
                '"' -> stringValue()
                't' -> word(TRUE, true)
                'f' -> word(FALSE, false)
                'n' -> word(NULL, null)
                else -> if (char == '-' || char in '0'..'9') number() else fail()
            }
        }

        private fun objectValue(depth: Int): Map<String, Any?> {
            at++
            val result = LinkedHashMap<String, Any?>()
            space()
            if (peek() == '}') {
                at++
                return result
            }
            while (true) {
                space()
                if (peek() != '"') fail()
                val key = stringValue()
                space()
                expect(':')
                result[key] = value(depth + 1)
                space()
                when (peek()) {
                    ',' -> at++
                    '}' -> {
                        at++
                        return result
                    }
                    else -> fail()
                }
            }
        }

        private fun listValue(depth: Int): List<Any?> {
            at++
            val result = ArrayList<Any?>()
            space()
            if (peek() == ']') {
                at++
                return result
            }
            while (true) {
                result += value(depth + 1)
                space()
                when (peek()) {
                    ',' -> at++
                    ']' -> {
                        at++
                        return result
                    }
                    else -> fail()
                }
            }
        }

        private fun stringValue(): String {
            at++
            val out = StringBuilder()
            while (true) {
                if (at >= text.length) fail()
                val char = text[at++]
                when {
                    char == '"' -> return out.toString()
                    char == '\\' -> escape(out)
                    char < ' ' -> fail()
                    else -> out.append(char)
                }
            }
        }

        private fun escape(out: StringBuilder) {
            if (at >= text.length) fail()
            when (text[at++]) {
                '"' -> out.append('"')
                '\\' -> out.append('\\')
                '/' -> out.append('/')
                'b' -> out.append('\b')
                'f' -> out.append('\u000C')
                'n' -> out.append('\n')
                'r' -> out.append('\r')
                't' -> out.append('\t')
                'u' -> {
                    if (at + 4 > text.length) fail()
                    var code = 0
                    repeat(4) {
                        val digit = Character.digit(text[at++], 16)
                        if (digit < 0) fail()
                        code = code * 16 + digit
                    }
                    out.append(code.toChar())
                }
                else -> fail()
            }
        }

        private fun number(): Any {
            val start = at
            if (peek() == '-') at++
            if (peek() == '0') {
                at++
            } else {
                if (peek() !in '1'..'9') fail()
                digits()
            }
            var whole = true
            if (peek() == '.') {
                whole = false
                at++
                if (peek() !in '0'..'9') fail()
                digits()
            }
            if (peek() == 'e' || peek() == 'E') {
                whole = false
                at++
                if (peek() == '+' || peek() == '-') at++
                if (peek() !in '0'..'9') fail()
                digits()
            }
            val literal = text.substring(start, at)
            if (whole) literal.toLongOrNull()?.let { return it }
            return literal.toDouble().takeIf(Double::isFinite) ?: throw JsonError(NOT_FINITE_AT + start)
        }

        private fun digits() {
            while (peek() in '0'..'9') at++
        }

        private fun word(word: String, value: Any?): Any? {
            if (!text.startsWith(word, at)) fail()
            at += word.length
            return value
        }

        private fun expect(char: Char) {
            if (peek() != char) fail()
            at++
        }

        private fun peek(): Char = if (at < text.length) text[at] else '\u0000'

        private fun space() {
            while (at < text.length && text[at] in " \t\n\r") at++
        }

        private fun fail(): Nothing = throw JsonError(NOT_JSON + at)
    }
}
