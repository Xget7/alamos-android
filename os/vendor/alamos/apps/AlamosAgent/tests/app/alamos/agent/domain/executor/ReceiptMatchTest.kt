package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.PackageName
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ReceiptMatchTest {
    private val bank = PackageName("app.bank")

    private fun row(handle: Int, text: String) = Element(handle, Role.ITEM, setOf(Flag.TAP), childLabels = text.split("|"))

    private fun image(handle: Int, name: String?) = Element(handle, Role.IMG, setOf(Flag.TAP), description = name)

    private fun rows(vararg texts: String) =
        ReceiptMatch.rows(Screen(bank, texts.mapIndexed { index, text -> row(index + 1, text) }))

    private fun read(name: String, vararg lines: String) = requireNotNull(ReceiptMatch.image(image(1, name), lines.toList()))

    @Test
    fun `the merchant is the text before the first day or amount of a row`() {
        assertEquals("Coffee", ReceiptText.merchant("Coffee Nov 24 \$6.75"))
        assertEquals("Coffee", ReceiptText.merchant("Coffee Nov 24 \$6.75 receipt"))
        assertEquals("Blue Bottle Coffee", ReceiptText.merchant("Blue Bottle Coffee  Nov 24  \$6.75  receipt  expensed"))
        assertEquals("Shell", ReceiptText.merchant("Shell - 11/27/2026 - 48.20"))
        assertEquals("", ReceiptText.merchant("Nov 24 Coffee \$6.75"))
        assertEquals("", ReceiptText.merchant("Coffee"))
    }

    @Test
    fun `amounts need two decimals and keep thousands`() {
        assertEquals(setOf(675L, 123456L, 1800L), ReceiptText.amounts("Total \$6.75, was 1,234.56 or USD 18.00"))
        assertEquals(emptySet(), ReceiptText.amounts("Table 12, 3 items, 4.5 stars, 11/24/2026, 1.234"))
    }

    @Test
    fun `days read the common written forms`() {
        assertEquals(setOf(Day(2026, 11, 24)), ReceiptText.days("Date: 2026-11-24 10:02"))
        assertEquals(setOf(Day(2026, 11, 24)), ReceiptText.days("11/24/26"))
        assertEquals(setOf(Day(null, 11, 24)), ReceiptText.days("Nov 24"))
        assertEquals(setOf(Day(2026, 11, 24)), ReceiptText.days("November 24, 2026"))
        assertEquals(setOf(Day(2026, 11, 24)), ReceiptText.days("24 Nov 2026"))
        assertEquals(emptySet(), ReceiptText.days("Order 13/45, May I help"))
    }

    @Test
    fun `a day with no year is the same day in each year, and two years differ`() {
        assertEquals(true, Day(null, 11, 24).same(Day(2026, 11, 24)))
        assertEquals(false, Day(2025, 11, 24).same(Day(2026, 11, 24)))
        assertEquals(false, Day(null, 11, 25).same(Day(2026, 11, 24)))
    }

    @Test
    fun `a row needs one amount, one day and a label that no other row has`() {
        val found = rows(
            "Blue Bottle Coffee|Nov 24|\$6.75|Pending",
            "Balance|\$1,204.10",
            "Transfer|Nov 23|\$10.00|fee \$1.00",
            "Lyft|Nov 25|\$18.40",
            "Lyft|Nov 25|\$18.40",
        )

        assertEquals(listOf("Blue Bottle Coffee Nov 24 \$6.75 Pending"), found.map { it.label.text })
        assertEquals(setOf(675L), found.single().amounts)
    }

    @Test
    fun `the total line gives the amount of a picture when the picture has one`() {
        val record = read("IMG_1.jpg", "Blue Bottle", "Latte 5.75", "Tax 1.00", "TOTAL \$6.75", "11/24/2026")

        assertEquals(setOf(675L), record.amounts)
        assertEquals(setOf(Day(2026, 11, 24)), record.days)
        assertEquals(setOf(575L, 100L), read("IMG_2.jpg", "Latte 5.75", "Tax 1.00").amounts)
    }

    private fun sure(vararg lines: String) = requireNotNull(ReceiptMatch.reliable(image(1, "IMG_1.jpg"), lines.toList()))

    @Test
    fun `a sure total is the one amount of the total lines, and the line after a total word counts`() {
        assertEquals(675L, ReceiptText.reliableTotal(listOf("Latte 5.75", "Tax 1.00", "TOTAL \$6.75")))
        assertEquals(675L, ReceiptText.reliableTotal(listOf("Latte", "5.75", "TOTAL", "\$6.75")))
        assertEquals(675L, ReceiptText.reliableTotal(listOf("Subtotal 5.75", "Total 6.75", "Total paid 6.75")))
        assertNull(ReceiptText.reliableTotal(listOf("Latte 5.75", "Tax 1.00", "6.75")))
        assertNull(ReceiptText.reliableTotal(listOf("Total 54.20 Cash 60.00")))
        assertNull(ReceiptText.reliableTotal(listOf("Total 6.75", "Total due 7.00")))
    }

    @Test
    fun `a sure day is the one day of the picture, and two days give none`() {
        assertEquals(Day(2026, 11, 26), ReceiptText.reliableDay(listOf("Nov 26, 2026", "11/26")))
        assertEquals(Day(null, 11, 26), ReceiptText.reliableDay(listOf("Nov 26")))
        assertNull(ReceiptText.reliableDay(listOf("Nov 26, 2026", "Return by Nov 30")))
        assertNull(ReceiptText.reliableDay(listOf("Nov 26, 2026", "Nov 26, 2025")))
        assertNull(ReceiptText.reliableDay(listOf("Sunset")))
    }

    @Test
    fun `a row with no year is the latest such day, and a picture of another year gives no pair`() {
        val today = Day(2026, 11, 29)
        assertEquals(true, Day(null, 11, 23).sameBy(today, Day(2026, 11, 23)))
        assertEquals(false, Day(null, 11, 23).sameBy(today, Day(2025, 11, 23)))
        assertEquals(true, Day(null, 12, 30).sameBy(today, Day(2025, 12, 30)))
        assertEquals(false, Day(null, 12, 30).sameBy(today, Day(2026, 12, 30)))
        assertEquals(true, Day(null, 11, 23).sameBy(today, Day(null, 11, 23)))

        val lyft = rows("Lyft|Nov 23|\$18.40")
        assertEquals(emptyList(), ReceiptMatch.pairs(lyft, listOf(sure("LYFT", "Nov 23, 2025", "TOTAL \$18.40")), today))
        assertEquals(1, ReceiptMatch.pairs(lyft, listOf(sure("LYFT", "Nov 23, 2026", "TOTAL \$18.40")), today).size)
    }

    @Test
    fun `a picture with no sure total or no sure day gives no pair`() {
        val today = Day(2026, 11, 29)
        val coffee = sure("BLUE BOTTLE", "Nov 24, 2026", "Latte 5.75", "Tax 1.00", "6.75")
        val shoes = sure("SHOE STORE", "Nov 26, 2026", "Return by Nov 30", "TOTAL \$54.20")

        assertEquals(emptySet(), coffee.amounts)
        assertEquals(emptySet(), shoes.days)
        assertEquals(emptyList(), ReceiptMatch.pairs(rows("Coffee|Nov 24|\$5.75", "Shoes|Nov 30|\$54.20"), listOf(coffee, shoes), today))
    }

    @Test
    fun `a picture with no label or with a label of another picture is not listed`() {
        val screen = Screen(bank, listOf(image(1, "IMG_1.jpg"), image(2, null), image(3, "IMG_3.jpg"), image(4, "IMG_3.jpg")))

        assertEquals(listOf(1), ReceiptMatch.images(screen).map { it.handle })
    }

    @Test
    fun `a pair needs the same amount and the same day`() {
        val found = rows("Coffee|Nov 24|\$6.75", "Coffee|Nov 26|\$6.75", "Hotel|Nov 25|\$212.00")
        val pictures = listOf(
            read("IMG_1.jpg", "TOTAL 6.75", "2026-11-24"),
            read("IMG_2.jpg", "TOTAL 212.00", "2026-11-20"),
            read("IMG_3.jpg", "Sunset"),
        )

        val pairs = ReceiptMatch.pairs(found, pictures)

        assertEquals(listOf("Coffee Nov 24 \$6.75" to "IMG_1.jpg"), pairs.map { it.row.label.text to it.image.label.text })
    }

    @Test
    fun `two pictures for one row or one picture for two rows give no pair`() {
        val twoPictures = listOf(read("IMG_1.jpg", "TOTAL 6.75", "Nov 24"), read("IMG_2.jpg", "TOTAL 6.75", "Nov 24"))
        assertEquals(emptyList(), ReceiptMatch.pairs(rows("Coffee|Nov 24|\$6.75"), twoPictures))

        val twoRows = rows("Coffee|Nov 24|\$6.75", "Tea|Nov 24|\$6.75")
        assertEquals(emptyList(), ReceiptMatch.pairs(twoRows, listOf(read("IMG_1.jpg", "TOTAL 6.75", "Nov 24"))))
    }

    @Test
    fun `the evidence line is the clean total line, and a long line gives none`() {
        val lines = listOf("Latte 6.75", "  TOTAL   \$6.75 ", "Nov 24")
        val pair = ReceiptMatch.pairs(rows("Coffee|Nov 24|\$6.75"), listOf(read("IMG_1.jpg", *lines.toTypedArray()))).single()

        assertEquals("TOTAL \$6.75", ReceiptMatch.evidenceLine(pair, lines))
        assertNull(ReceiptMatch.evidenceLine(pair, listOf("TOTAL " + "x".repeat(50) + " 6.75")))
    }

    @Test
    fun `a picture that keeps the word total and its amount on two lines still gives the amount`() {
        val split = listOf("BLUE BOTTLE COFFEE", "Nov 24, 2026", "Latte", "5.75", "Tax", "1.00", "TOTAL", "\$6.75")

        assertEquals(setOf(575L, 100L, 675L), ReceiptText.totals(split))
        assertEquals("\$6.75", ReceiptText.totalLine(split, 675L))
        val pair = ReceiptMatch.pairs(rows("Coffee|Nov 24|\$6.75"), listOf(read("IMG_1.jpg", *split.toTypedArray()))).single()
        assertEquals("\$6.75", ReceiptMatch.evidenceLine(pair, split))
    }
}
