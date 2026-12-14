package app.alamos.agent.domain.json

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class JsonTextTest {
    @Test
    fun `objects keep the order of their fields`() {
        val text = JsonText.write(linkedMapOf("b" to 1L, "a" to listOf(true, null, "x"), "c" to mapOf<String, Any?>()))

        assertEquals("{\"b\":1,\"a\":[true,null,\"x\"],\"c\":{}}", text)
    }

    @Test
    fun `strings escape quotes, back slashes and control characters`() {
        assertEquals("\"a\\\"b\\\\c\\nd\\u0001\"", JsonText.write("a\"b\\c\nd\u0001"))
    }

    @Test
    fun `a whole number is written without a fraction and a fraction keeps it`() {
        assertEquals("[3,2.5,-7]", JsonText.write(listOf(3, 2.5, -7L)))
    }

    @Test
    fun `a text that was written reads back as the same value`() {
        val value = linkedMapOf<String, Any?>(
            "text" to "line\nnext \"quoted\" \u00e9 \uD83D\uDE00",
            "whole" to 42L,
            "fraction" to 0.25,
            "list" to listOf(false, null, linkedMapOf("k" to "v")),
        )

        assertEquals(value, JsonText.read(JsonText.write(value)))
    }

    @Test
    fun `numbers read as Long when whole and Double otherwise`() {
        assertEquals(listOf(1L, -2L, 1.5, 1.0E3), JsonText.read("[1, -2, 1.5, 1e3]"))
    }

    @Test
    fun `unicode escapes and surrogate pairs read as characters`() {
        assertEquals("\u00e9\uD83D\uDE00/", JsonText.read("\"\\u00e9\\ud83d\\ude00\\/\""))
    }

    @Test
    fun `broken text is refused`() {
        listOf("", "{", "[1,]", "{\"a\" 1}", "\"open", "tru", "{} x", "01", "[1 2]", "\"\\x\"", "{\"a\":1,}").forEach {
            assertFailsWith<JsonError>(it) { JsonText.read(it) }
        }
    }

    @Test
    fun `deep nesting is refused instead of using the whole stack`() {
        assertFailsWith<JsonError> { JsonText.read("[".repeat(100_000)) }
    }

    @Test
    fun `a value with no JSON form is refused`() {
        assertFailsWith<IllegalArgumentException> { JsonText.write(Any()) }
        assertFailsWith<IllegalArgumentException> { JsonText.write(Double.NaN) }
    }

    @Test
    fun `a number that is not finite is refused as broken text`() {
        listOf("1e999999", "-1e999999", "9".repeat(400), "[1, 1e400]", "{\"at\":-1e309}").forEach {
            assertFailsWith<JsonError>(it) { JsonText.read(it) }
        }
    }
}
