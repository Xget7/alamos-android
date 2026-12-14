package app.alamos.agent.domain.executor

import app.alamos.agent.domain.command.Element
import app.alamos.agent.domain.command.Flag
import app.alamos.agent.domain.command.Label
import app.alamos.agent.domain.command.LabelCleaner
import app.alamos.agent.domain.command.Limits
import app.alamos.agent.domain.command.Role
import app.alamos.agent.domain.command.Screen
import java.time.LocalDate

internal data class Day(val year: Int?, val month: Int, val day: Int) {
    fun same(other: Day) = month == other.month && day == other.day &&
        (year == null || other.year == null || year == other.year)

    fun sameBy(today: Day, other: Day): Boolean {
        if (!same(other)) return false
        val current = today.year ?: return true
        val latest = if (month < today.month || (month == today.month && day <= today.day)) current else current - 1
        return (year ?: latest) == (other.year ?: latest)
    }

    companion object {
        fun today(): Day = LocalDate.now().let { Day(it.year, it.monthValue, it.dayOfMonth) }
    }
}

internal object ReceiptText {
    private const val AMOUNT_PATTERN = "(?<![\\d.,])(\\d{1,3}(?:,\\d{3})+|\\d+)\\.(\\d{2})(?![\\d])"
    private const val ISO_DAY_PATTERN = "(?<!\\d)(\\d{4})-(\\d{1,2})-(\\d{1,2})(?!\\d)"
    private const val SLASH_DAY_PATTERN = "(?<![\\d/])(\\d{1,2})/(\\d{1,2})(?:/(\\d{4}|\\d{2}))?(?![\\d/])"
    private const val MONTH_NAMES = "jan|feb|mar|apr|may|jun|jul|aug|sep|oct|nov|dec"
    private const val MONTH_FIRST_PATTERN = "(?<![a-z])($MONTH_NAMES)[a-z]*\\.? (\\d{1,2})(?!\\d)(?:,? (\\d{4})(?!\\d))?"
    private const val DAY_FIRST_PATTERN = "(?<!\\d)(\\d{1,2}) ($MONTH_NAMES)[a-z]*\\.?(?: (\\d{4})(?!\\d))?"
    private const val TOTAL_PATTERN = "(?<![a-z])total(?![a-z])"
    private const val THOUSANDS_MARK = ","
    private const val MONTH_NAME_LENGTH = 3
    private const val CENTS = 100L
    private const val CENTURY = 2000
    private const val SHORT_YEAR_LIMIT = 100
    private const val MAX_MONTH = 12
    private const val MAX_DAY = 31

    private val amount = Regex(AMOUNT_PATTERN)
    private val isoDay = Regex(ISO_DAY_PATTERN)
    private val slashDay = Regex(SLASH_DAY_PATTERN)
    private val monthFirst = Regex(MONTH_FIRST_PATTERN)
    private val dayFirst = Regex(DAY_FIRST_PATTERN)
    private val total = Regex(TOTAL_PATTERN)
    private val months = MONTH_NAMES.split('|')

    fun amounts(text: String): Set<Long> = amount.findAll(text).mapNotNull { found ->
        val whole = found.groupValues[1].replace(THOUSANDS_MARK, "").toLongOrNull() ?: return@mapNotNull null
        whole * CENTS + found.groupValues[2].toLong()
    }.toSet()

    fun totalLine(lines: List<String>, cents: Long): String? {
        val named = lines.filter { total.containsMatchIn(it.lowercase()) }
        return named.firstOrNull { cents in amounts(it) } ?: lines.firstOrNull { cents in amounts(it) }
    }

    fun totals(lines: List<String>): Set<Long> {
        val named = lines.filter { total.containsMatchIn(it.lowercase()) }
            .flatMapTo(mutableSetOf(), ::amounts)
        return named.ifEmpty { lines.flatMapTo(mutableSetOf(), ::amounts) }
    }

    fun reliableTotal(lines: List<String>): Long? = lines.indices
        .filter { total.containsMatchIn(lines[it].lowercase()) }
        .flatMapTo(mutableSetOf()) { index -> amounts(lines[index]).ifEmpty { lines.getOrNull(index + 1)?.let(::amounts).orEmpty() } }
        .singleOrNull()

    fun reliableDay(lines: List<String>): Day? {
        val found = lines.flatMapTo(mutableSetOf(), ::days)
        val known = found.filter { it.year != null }
        return when {
            found.isEmpty() || known.size > 1 -> null
            found.any { day -> found.any { !day.same(it) } } -> null
            else -> known.singleOrNull() ?: found.single()
        }
    }

    fun merchant(text: String): String {
        val lower = text.lowercase()
        val first = listOf(amount, isoDay, slashDay, monthFirst, dayFirst).mapNotNull { it.find(lower)?.range?.first }.minOrNull()
        return text.substring(0, first ?: 0).trim().trimEnd { !it.isLetterOrDigit() }
    }

    fun days(text: String): Set<Day> {
        val lower = text.lowercase()
        val found = mutableSetOf<Day>()
        isoDay.findAll(lower).forEach { add(found, it.groupValues[1], it.groupValues[2], it.groupValues[3]) }
        slashDay.findAll(lower).forEach { add(found, it.groupValues[3], it.groupValues[1], it.groupValues[2]) }
        monthFirst.findAll(lower).forEach { add(found, it.groupValues[3], month(it.groupValues[1]), it.groupValues[2]) }
        dayFirst.findAll(lower).forEach { add(found, it.groupValues[3], month(it.groupValues[2]), it.groupValues[1]) }
        return found
    }

    private fun month(name: String) = (months.indexOf(name.take(MONTH_NAME_LENGTH)) + 1).toString()

    private fun add(found: MutableSet<Day>, year: String, month: String, day: String) {
        val monthNumber = month.toIntOrNull()?.takeIf { it in 1..MAX_MONTH } ?: return
        val dayNumber = day.toIntOrNull()?.takeIf { it in 1..MAX_DAY } ?: return
        val yearNumber = year.toIntOrNull()?.let { if (it < SHORT_YEAR_LIMIT) it + CENTURY else it }
        found += Day(yearNumber, monthNumber, dayNumber)
    }
}

internal data class ListedRecord(val label: Label, val amounts: Set<Long>, val days: Set<Day>)

internal data class MatchedPair(val row: ListedRecord, val image: ListedRecord)

internal object ReceiptMatch {
    fun rows(screen: Screen): List<ListedRecord> = unique(
        screen.listed.filter { Flag.TAP in it.flags }.mapNotNull { element ->
            val text = element.fullLabel ?: return@mapNotNull null
            val amounts = ReceiptText.amounts(text)
            val days = ReceiptText.days(text)
            if (amounts.size != 1 || days.size != 1) null else record(element, amounts, days)
        },
    )

    fun images(screen: Screen): List<Element> {
        val labelled = screen.listed.filter { it.role == Role.IMG && it.label != null }
        return labelled.filter { image -> labelled.count { it.label == image.label } == 1 }
    }

    fun image(element: Element, lines: List<String>): ListedRecord? =
        record(element, ReceiptText.totals(lines), lines.flatMapTo(mutableSetOf(), ReceiptText::days))

    fun reliable(element: Element, lines: List<String>): ListedRecord? =
        record(element, setOfNotNull(ReceiptText.reliableTotal(lines)), setOfNotNull(ReceiptText.reliableDay(lines)))

    fun pairs(rows: List<ListedRecord>, images: List<ListedRecord>, today: Day? = null): List<MatchedPair> =
        rows.mapNotNull { row ->
            val image = images.singleOrNull { fits(row, it, today) } ?: return@mapNotNull null
            if (rows.count { fits(it, image, today) } == 1) MatchedPair(row, image) else null
        }

    fun evidenceLine(pair: MatchedPair, lines: List<String>): String? =
        pair.row.amounts.singleOrNull()?.let { evidenceLine(it, lines) }

    fun evidenceLine(cents: Long, lines: List<String>): String? {
        val line = ReceiptText.totalLine(lines, cents)?.let(LabelCleaner::whole) ?: return null
        return line.takeIf { it.length in Limits.MIN_LABEL..Limits.MAX_LABEL }
    }

    private fun fits(row: ListedRecord, image: ListedRecord, today: Day?) = row.amounts.any { it in image.amounts } &&
        row.days.any { day -> image.days.any { if (today == null) day.same(it) else day.sameBy(today, it) } }

    private fun record(element: Element, amounts: Set<Long>, days: Set<Day>): ListedRecord? {
        val label = element.label?.let(LabelCleaner::target) ?: return null
        return ListedRecord(label, amounts, days)
    }

    private fun unique(records: List<ListedRecord>) =
        records.filter { record -> records.count { it.label == record.label } == 1 }
}
