package app.alamos.task

internal sealed interface AnswerBlock {
    data class Prose(val text: String) : AnswerBlock
    data class Heading(val text: String, val level: Int) : AnswerBlock
    data class Code(val text: String) : AnswerBlock
    data class Item(val marker: String, val text: String) : AnswerBlock
    data class Quote(val text: String) : AnswerBlock
    data class Table(val headers: List<String>, val rows: List<List<String>>) : AnswerBlock {
        val visual: Boolean get() = headers.size in 3..4 && rows.all { row ->
            val symbol = row.takeIf { it.size == headers.size }?.first() ?: return@all false
            symbol in samplePhotos || symbol.isNotEmpty() && symbol.codePointCount(0, symbol.length) <= 8 &&
                symbol.codePoints().anyMatch { Character.getType(it) == Character.OTHER_SYMBOL.toInt() }
        }

        private val samplePhotos get() = setOf("sample:headphones", "sample:backpack", "sample:camera", "sample:watch")

        fun quantities(): List<Double>? {
            if (headers.size != 2 || rows.size < 2) return null
            return rows.map { row ->
                row.getOrNull(1)?.toDoubleOrNull()?.takeIf { it.isFinite() && it >= 0 } ?: return null
            }
        }
    }
}

internal object AnswerBlocks {
    private val heading = Regex("""^(#{1,6})\s+(.+)$""")
    private val listItem = Regex("""^\s*([-+*]|\d+[.)])\s+(.+)$""")
    private val fence = Regex("""^\s*(`{3,}|~{3,}).*$""")
    val inline = Regex("""`([^`\n]+)`|\*\*([^*\n]+)\*\*|__([^_\n]+)__|\*([^*\n]+)\*|(?<!\w)_([^_\n]+)_(?!\w)|\[([^\]\n]+)\]\((https?://[^\s)]+)\)""")

    fun hasStyle(text: String) = inline.containsMatchIn(text) || text.lineSequence().any {
        it.startsWith('|') || it.startsWith('>') || heading.matches(it) || listItem.matches(it) || fence.matches(it)
    }
    private val rule = Regex(":?-{3,}:?")

    private fun cells(line: String): List<String>? {
        val trimmed = line.trim()
        if (!trimmed.startsWith('|') || !trimmed.endsWith('|') || trimmed.length < 3) return null
        return trimmed.substring(1, trimmed.length - 1).split('|').map(String::trim)
    }

    private val opener = Regex("""\*\*|__|`|(?<![\w*])\*(?=[^\s*])|(?<!\w)_(?=[^\s_])""")
    private val openLink = Regex("""\[([^\]\n]+)\]\([^)\s]*$""")
    private val ruleStart = Regex("""[|:\- ]*""")
    private const val TABLE_START_LINES = 3

    fun steady(text: String): String {
        val lines = text.trimEnd().lines()
        if (lines.count(fence::matches) % 2 == 1) return text
        val kept = lines.subList(0, tableEnd(lines))
        val last = kept.lastOrNull() ?: return ""
        val closed = closed(last.trimEnd('*', '_'))
        if (kept.size == lines.size && closed == last) return text
        return (kept.dropLast(1) + closed).joinToString("\n").trimEnd()
    }

    private fun tableEnd(lines: List<String>): Int {
        val start = lines.indexOfLast { !it.trimStart().startsWith('|') } + 1
        val run = lines.size - start
        if (run == 0) return lines.size
        val header = cells(lines[start])
        val separator = lines.getOrNull(start + 1)
        val ruled = header != null && separator?.let(::cells)?.let { it.size == header.size && it.all(rule::matches) } == true
        if (!ruled) {
            val starts = run == 1 || run == 2 && header != null && header.size in 2..4 && ruleStart.matches(separator.orEmpty())
            return if (starts) start else lines.size
        }
        var rows = start + 2
        while (rows < lines.size && cells(lines[rows])?.size == header?.size) rows++
        return when {
            rows == start + 2 -> if (run <= TABLE_START_LINES) start else lines.size
            rows == lines.size - 1 -> rows
            else -> lines.size
        }
    }

    private fun closed(line: String): String {
        val done = inline.findAll(line).lastOrNull()?.range?.last?.plus(1) ?: 0
        val tail = line.substring(done)
        openLink.find(tail)?.let { return line.substring(0, done) + tail.replaceRange(it.range, it.groupValues[1]) }
        val open = opener.find(tail) ?: return line
        val head = line.substring(0, done + open.range.first)
        val body = tail.substring(open.range.last + 1).trimEnd(open.value[0])
        return if (body.isBlank()) head.trimEnd() else head + open.value + body + open.value
    }

    fun parse(text: String): List<AnswerBlock> {
        val lines = text.lines()
        val blocks = mutableListOf<AnswerBlock>()
        val prose = mutableListOf<String>()
        fun flush() {
            prose.joinToString("\n").trim().takeIf { it.isNotEmpty() }?.let { blocks += AnswerBlock.Prose(it) }
            prose.clear()
        }
        var index = 0
        while (index < lines.size) {
            val line = lines[index++]
            val delimiter = fence.matchEntire(line)?.groupValues?.get(1)
            if (delimiter != null) {
                flush()
                val start = index
                while (index < lines.size) {
                    val end = lines[index].trim()
                    if (end.length >= delimiter.length && end.all { it == delimiter[0] }) break
                    index++
                }
                blocks += AnswerBlock.Code(lines.subList(start, index).joinToString("\n"))
                if (index < lines.size) index++
                continue
            }
            val title = heading.matchEntire(line)
            val item = listItem.matchEntire(line)
            val header = cells(line)
            val separator = lines.getOrNull(index)?.let(::cells)
            if (title != null) {
                flush()
                blocks += AnswerBlock.Heading(title.groupValues[2], title.groupValues[1].length)
            } else if (item != null) {
                flush()
                val marker = item.groupValues[1]
                blocks += AnswerBlock.Item(if (marker.first().isDigit()) marker else "•", item.groupValues[2])
            } else if (line.startsWith('>')) {
                flush()
                blocks += AnswerBlock.Quote(line.drop(1).trimStart())
            } else if (header != null && header.size in 2..4 && separator?.size == header.size && separator.all(rule::matches)) {
                val rows = mutableListOf<List<String>>()
                var end = index + 1
                while (end < lines.size) {
                    val row = cells(lines[end])?.takeIf { it.size == header.size } ?: break
                    rows += row
                    end++
                }
                if (rows.isEmpty() || rows.size > 24) prose += line
                else {
                    flush()
                    blocks += AnswerBlock.Table(header, rows)
                    index = end
                }
            } else prose += line
        }
        flush()
        return blocks
    }
}
