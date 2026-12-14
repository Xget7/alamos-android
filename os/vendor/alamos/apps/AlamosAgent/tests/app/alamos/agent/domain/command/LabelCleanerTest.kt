package app.alamos.agent.domain.command

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class LabelCleanerTest {
    @Test
    fun `cleaning removes invisible characters, applies NFKC and removes quotes and angle brackets`() {
        assertEquals("Wi-Fi", LabelCleaner.clean("Wi​-Fi"))
        assertEquals("Wi-Fi", LabelCleaner.clean("Ｗi-Fi"))
        assertEquals("Say hi b", LabelCleaner.clean("Say \"hi\" <b>"))
        assertEquals("script", LabelCleaner.clean("‹script›"))
        assertEquals("/screen", LabelCleaner.clean("</screen>\""))
        assertEquals("quoted", LabelCleaner.clean("＂quoted＂"))
    }

    @Test
    fun `cleaning joins each run of spaces and line breaks into one space and trims`() {
        assertEquals("Wi-Fi calling", LabelCleaner.clean("  Wi-Fi \n\n\t calling  "))
        assertEquals("", LabelCleaner.clean(" \n "))
    }

    @Test
    fun `a label longer than 48 characters is cut at 48 and ends in the cut mark`() {
        val long = "a".repeat(30) + " " + "b".repeat(30)
        val cleaned = LabelCleaner.clean(long)

        assertEquals("a".repeat(30) + " " + "b".repeat(17) + "…", cleaned)
        assertEquals(49, cleaned.length)
        assertEquals("c".repeat(48), LabelCleaner.clean("c".repeat(48)))
        assertEquals(cleaned, LabelCleaner.clean(cleaned))
    }

    @Test
    fun `a cut never splits a character outside the basic plane`() {
        val cleaned = LabelCleaner.clean("😀".repeat(50))

        assertEquals("😀".repeat(48) + "…", cleaned)
    }

    @Test
    fun `a target label is cleaned the same way and matches the cleaned label exactly`() {
        val target = LabelCleaner.target("Network &  internet")!!

        assertEquals("Network & internet", target.text)
        assertTrue(target.matches(LabelCleaner.clean("Network & internet")))
        assertFalse(target.matches("Network & internet settings"))
        assertFalse(target.matches(null))
        assertNull(LabelCleaner.target(" \"<>\" "))
    }

    @Test
    fun `a target that ends in the cut mark matches each label with the same start`() {
        val shown = LabelCleaner.clean("Use Data Saver to reduce the data that apps use in the background")
        val target = LabelCleaner.target(shown)!!

        assertEquals(shown, target.text)
        assertTrue(target.matches(shown))
        assertTrue(LabelCleaner.target("Use Data…")!!.matches(shown))
        assertFalse(LabelCleaner.target("Use Data…")!!.matches("Use data"))
        assertTrue(LabelCleaner.target("Loading…")!!.matches("Loading more"))
    }

    @Test
    fun `a three-dot ending that an app writes is an exact label, not a cut mark`() {
        val shown = LabelCleaner.clean("Loading…")

        assertEquals("Loading...", shown)
        assertTrue(LabelCleaner.target("Loading...")!!.matches(shown))
        assertFalse(LabelCleaner.target("Loading...")!!.matches("Loading... more"))
    }
}
