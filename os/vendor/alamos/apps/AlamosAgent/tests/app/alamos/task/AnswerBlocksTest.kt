package app.alamos.task

import org.junit.Assert.*
import org.junit.Test

class AnswerBlocksTest {
    private fun table(source: String) = AnswerBlocks.parse(source.trimIndent()).single() as AnswerBlock.Table

    @Test fun headingsAndListsKeepTheirHierarchy() {
        assertEquals(listOf(AnswerBlock.Heading("Plan", 1), AnswerBlock.Heading("Today", 2),
            AnswerBlock.Item("1.", "Read"), AnswerBlock.Item("•", "Write")),
            AnswerBlocks.parse("# Plan\n## Today\n1. Read\n- Write"))
    }

    @Test fun productsKeepPriceAndDetail() {
        val items = table("""
            | Icon | Name | Detail | Price |
            |---|---|---|---|
            | 🎧 | Sora | Wireless | USD 80 |
        """)
        assertTrue(items.visual)
        assertEquals("USD 80", items.rows.single().last())
    }

    @Test fun chartRequiresComparableNumbers() {
        val minutes = table("| Day | Minutes |\n|---|---|\n| Mon | 20 |\n| Tue | 40 |")
        assertEquals(listOf(20.0, 40.0), minutes.quantities())
        assertNull(minutes.copy(rows = listOf(listOf("Tue", "1,200"), listOf("Wed", "2 hours"))).quantities())
    }

    @Test fun codeRetainsLiteralTable() {
        val code = "```md\n| Day | Hours |\n|---|---|\n| Mon | 3 |\n```"
        assertEquals(listOf(AnswerBlock.Code(code.lines().drop(1).dropLast(1).joinToString("\n"))), AnswerBlocks.parse(code))
    }

    @Test fun unfinishedTableWaitsForItsFirstRow() {
        assertEquals("Prices:", AnswerBlocks.steady("Prices:\n| Day | Min"))
        assertEquals("Prices:", AnswerBlocks.steady("Prices:\n| Day | Minutes |\n|---|--"))
        assertEquals("Prices:", AnswerBlocks.steady("Prices:\n| Day | Minutes |\n|---|---|\n| Mon | 2"))
    }

    @Test fun tableGrowsByCompleteRows() {
        val table = "| Day | Minutes |\n|---|---|\n| Mon | 20 |"
        assertEquals(table, AnswerBlocks.steady(table))
        assertEquals(table, AnswerBlocks.steady("$table\n| Tue | 4"))
        assertEquals("$table\n| Tue | 40 |", AnswerBlocks.steady("$table\n| Tue | 40 |"))
    }

    @Test fun unfinishedEmphasisShowsWithoutItsMarker() {
        assertEquals("You have **72 %**", AnswerBlocks.steady("You have **72 %"))
        assertEquals("You have **72 %**", AnswerBlocks.steady("You have **72 %*"))
        assertEquals("You have", AnswerBlocks.steady("You have **"))
        assertEquals("Run `adb`", AnswerBlocks.steady("Run `adb"))
        assertEquals("It is *very*", AnswerBlocks.steady("It is *very"))
        assertEquals("See the page", AnswerBlocks.steady("See [the page](https://exam"))
    }

    @Test fun finishedTextStaysTheSame() {
        for (text in listOf("You have **72 %** now", "5 * 3 = 15", "- one\n- two", "a_b and c_d", "Done.",
            "```\n| a | b\n**x", "See [the page](https://example.com)")) assertEquals(text, AnswerBlocks.steady(text))
    }

    @Test fun threadEndShowsOnlySteadyText() {
        val ask = Message(fromUser = true, text = "How much **")
        assertEquals(listOf(ask), steadyEnd(listOf(ask)))
        assertEquals(listOf(ask), steadyEnd(listOf(ask, Message(fromUser = false, text = "| Day | Min"))))
        assertEquals(listOf(ask, Message(fromUser = false, text = "You have **72 %**")),
            steadyEnd(listOf(ask, Message(fromUser = false, text = "You have **72 %"))))
    }

    @Test fun malformedRowsShowAsPlainRowsInsteadOfFailing() {
        val empty = AnswerBlock.Table(listOf("Icon", "Name", "Detail"), listOf(listOf("🎧", "Sora", "Wireless"), emptyList()))
        val short = AnswerBlock.Table(listOf("Icon", "Name", "Detail"), listOf(listOf("🎧")))
        val counts = AnswerBlock.Table(listOf("Day", "Minutes"), listOf(listOf("Mon", "20"), listOf("Tue")))

        assertFalse(empty.visual)
        assertFalse(short.visual)
        assertNull(counts.quantities())
        assertFalse(AnswerBlock.Table(listOf("Day", "Minutes"), listOf(emptyList(), emptyList())).visual)
        assertNull(AnswerBlock.Table(listOf("Day", "Minutes"), listOf(emptyList(), emptyList())).quantities())
    }
}
