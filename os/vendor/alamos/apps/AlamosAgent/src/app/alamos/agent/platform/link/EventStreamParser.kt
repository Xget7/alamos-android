package app.alamos.agent.platform.link

import java.io.ByteArrayOutputStream

internal class EventStreamParser(private val limit: Int, private val dispatch: (String) -> Unit) {
    private val line = ByteArrayOutputStream()
    private val data = StringBuilder()
    private var afterCarriageReturn = false
    private var firstLine = true
    private var failed = false

    fun feed(bytes: ByteArray, count: Int): Boolean {
        if (failed) return false
        for (index in 0 until count) {
            val byte = bytes[index]
            if (afterCarriageReturn) {
                afterCarriageReturn = false
                if (byte == LINE_FEED) continue
            }
            when (byte) {
                CARRIAGE_RETURN -> {
                    afterCarriageReturn = true
                    if (!endLine()) return fail()
                }
                LINE_FEED -> if (!endLine()) return fail()
                else -> {
                    if (line.size() >= limit) return fail()
                    line.write(byte.toInt())
                }
            }
        }
        return true
    }

    fun end() {
        line.reset()
        data.setLength(0)
    }

    private fun fail(): Boolean {
        failed = true
        end()
        return false
    }

    private fun endLine(): Boolean {
        var text = line.toString(Charsets.UTF_8.name())
        line.reset()
        if (firstLine) {
            firstLine = false
            text = text.removePrefix(BYTE_ORDER_MARK)
        }
        if (text.isEmpty()) {
            if (data.isNotEmpty()) {
                data.setLength(data.length - 1)
                val event = data.toString()
                data.setLength(0)
                dispatch(event)
            }
            return true
        }
        if (text.startsWith(COMMENT)) return true
        val colon = text.indexOf(COLON)
        val field = if (colon < 0) text else text.substring(0, colon)
        if (field != DATA) return true
        val value = if (colon < 0) "" else text.substring(colon + 1).removePrefix(SPACE)
        data.append(value).append(NEW_LINE)
        return data.length <= limit
    }

    private companion object {
        const val CARRIAGE_RETURN: Byte = 0x0D
        const val LINE_FEED: Byte = 0x0A
        const val BYTE_ORDER_MARK = "\uFEFF"
        const val COMMENT = ":"
        const val COLON = ':'
        const val SPACE = " "
        const val NEW_LINE = '\n'
        const val DATA = "data"
    }
}
