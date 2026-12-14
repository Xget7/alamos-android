package app.alamos.agent.platform.link

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class EventStreamParserTest {
    private val events = mutableListOf<String>()

    private fun parser(limit: Int = 1024) = EventStreamParser(limit) { events += it }

    private fun parse(text: String, limit: Int = 1024): List<String> {
        events.clear()
        val parser = parser(limit)
        val bytes = text.toByteArray(Charsets.UTF_8)
        assertTrue(parser.feed(bytes, bytes.size))
        parser.end()
        return events.toList()
    }

    private val stream = "data: {\"content\":\"Let me \"}\n\n" +
        "data: {\"content\":\"check: ñandú 日本 😀\"}\n\n" +
        "data: [DONE]\n\n"
    private val expected = listOf("{\"content\":\"Let me \"}", "{\"content\":\"check: ñandú 日本 😀\"}", "[DONE]")

    @Test
    fun `each event is the data of its lines and ends at a blank line`() {
        assertEquals(expected, parse(stream))
    }

    @Test
    fun `a split at every byte boundary gives the same events in the same order`() {
        val bytes = stream.toByteArray(Charsets.UTF_8)
        for (cut in 0..bytes.size) {
            events.clear()
            val parser = parser()
            assertTrue(parser.feed(bytes.copyOfRange(0, cut), cut))
            assertTrue(parser.feed(bytes.copyOfRange(cut, bytes.size), bytes.size - cut))
            parser.end()
            assertEquals(expected, events, "cut at $cut")
        }
    }

    @Test
    fun `one byte at a time gives the same events`() {
        val bytes = stream.toByteArray(Charsets.UTF_8)
        val parser = parser()
        for (byte in bytes) assertTrue(parser.feed(byteArrayOf(byte), 1))
        parser.end()
        assertEquals(expected, events)
    }

    @Test
    fun `CRLF, CR and LF each end a line, also when CR and LF arrive in two reads`() {
        assertEquals(listOf("a", "b", "c"), parse("data: a\r\n\r\ndata: b\r\rdata: c\n\n"))
        val bytes = "data: a\r\n\r\ndata: b\r\n\r\n".toByteArray(Charsets.UTF_8)
        for (cut in 0..bytes.size) {
            events.clear()
            val parser = parser()
            parser.feed(bytes.copyOfRange(0, cut), cut)
            parser.feed(bytes.copyOfRange(cut, bytes.size), bytes.size - cut)
            parser.end()
            assertEquals(listOf("a", "b"), events, "cut at $cut")
        }
    }

    @Test
    fun `several data lines join with a line feed`() {
        assertEquals(listOf("first\nsecond\n"), parse("data: first\ndata:second\ndata\n\n"))
    }

    @Test
    fun `only one space after the colon is removed`() {
        assertEquals(listOf(" two spaces", "none"), parse("data:  two spaces\n\ndata:none\n\n"))
    }

    @Test
    fun `comments, unknown fields, event names, ids and retry lines are ignored`() {
        assertEquals(
            listOf("x"),
            parse(": keep alive\n\nevent: message\nid: 7\nretry: 100\nfoo: bar\ndata: x\n\n: end\n\n"),
        )
    }

    @Test
    fun `a blank line with no data dispatches nothing, and an empty data line dispatches an empty event`() {
        assertEquals(listOf(""), parse("\n\n\ndata:\n\n"))
    }

    @Test
    fun `an event with no closing blank line at the end of the stream is dropped`() {
        assertEquals(listOf("a"), parse("data: a\n\ndata: b"))
        assertEquals(listOf("a"), parse("data: a\n\ndata: b\n"))
    }

    @Test
    fun `a byte order mark at the start of the stream is removed`() {
        assertEquals(listOf("a"), parse("\uFEFFdata: a\n\n"))
    }

    @Test
    fun `an error event is delivered as data like any other event`() {
        assertEquals(
            listOf("{\"error\":{\"code\":\"timeout\",\"message\":\"m\"}}", "[DONE]"),
            parse("data: {\"error\":{\"code\":\"timeout\",\"message\":\"m\"}}\n\ndata: [DONE]\n\n"),
        )
    }

    @Test
    fun `a line or an event above the limit stops the parser and dispatches nothing more`() {
        val parser = parser(limit = 8)
        val line = "data: 123456789\n\n".toByteArray()
        assertFalse(parser.feed(line, line.size))
        val joined = EventStreamParser(11) { events += it }
        val lines = "data: 12345\ndata: 67890\n\n".toByteArray()
        assertFalse(joined.feed(lines, lines.size))
        assertEquals(emptyList(), events)
    }

    @Test
    fun `feed reads only the given count of bytes`() {
        val bytes = "data: a\n\ndata: b\n\n".toByteArray()
        val parser = parser()
        parser.feed(bytes, 9)
        assertEquals(listOf("a"), events)
    }
}
