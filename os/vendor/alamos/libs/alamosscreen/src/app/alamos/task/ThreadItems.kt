package app.alamos.task

sealed interface ThreadItem {
    val key: String
}

data class BubbleItem(override val key: String, val fromUser: Boolean, val text: String, val inner: Boolean = false) : ThreadItem

data class WorkItem(
    override val key: String,
    val span: WorkSpan?,
    val steps: List<ToolActivity> = emptyList(),
    val live: String? = null,
    val opened: Boolean = false,
) : ThreadItem

data class ActivityItem(override val key: String, val activity: ToolActivity) : ThreadItem

data class ReceiptItem(override val key: String, val at: Long?) : ThreadItem

data class LiveItem(override val key: String, val label: String) : ThreadItem

object ThreadKeys {
    const val INDEX = "#"
    const val TOOL = "t:"
    const val STEPS = "steps:"
    const val RECEIPT = "read:"
    const val LIVE = "live"
}

fun threadItems(
    thread: List<Message>,
    read: ReadReceipt? = null,
    live: String? = null,
    opened: Set<String> = emptySet(),
): List<ThreadItem> {
    val items = mutableListOf<ThreadItem>()
    val used = HashSet<String>()
    fun unique(key: String): String {
        var next = key
        var copy = 1
        while (!used.add(next)) next = key + ThreadKeys.INDEX + copy++
        return next
    }
    fun keyOf(index: Int) = thread[index].key.ifEmpty { ThreadKeys.INDEX + index }
    fun bubbles(index: Int, inner: Boolean = false) {
        val message = thread[index]
        val key = keyOf(index)
        val text = message.text
        val plain = !message.fromUser && !text.contains("```") && !text.contains("~~~") &&
            !text.contains('|') && !text.contains("    ")
        val parts = if (plain && text.contains("\n\n")) text.trimEnd().split(PARAGRAPH) else listOf(text)
        parts.forEachIndexed { part, body ->
            items += BubbleItem(unique(if (part == 0) key else "$key:p$part"), message.fromUser, body, inner)
        }
    }

    val asked = thread.indexOfLast { it.fromUser }
    val readAt = read?.takeIf { it.message == asked }?.at
    val answered = asked >= 0 && thread.subList(asked + 1, thread.size).any { it.work != null }
    var folded = false
    var busy = false
    var start = 0
    while (start < thread.size) {
        if (thread[start].fromUser) {
            bubbles(start)
            if (start == asked && (readAt != null || answered)) items += ReceiptItem(unique(ThreadKeys.RECEIPT + keyOf(start)), readAt)
            start++
            continue
        }
        var end = start
        while (end < thread.size && !thread[end].fromUser) end++
        val turn = start until end
        val stepped = turn.lastOrNull { thread[it].tools.isNotEmpty() }
        val worked = turn.firstOrNull { thread[it].work != null }
        val span = worked?.let { thread[it].work }
        val steps = turn.flatMap { thread[it].tools }
        val row = stepped != null || span != null && (span.endedAt == null || span.endedAt - span.startedAt >= WORK_TIME_THRESHOLD_MS)
        val anchor = if (stepped != null) start else worked
        val last = end == thread.size
        busy = last && stepped == end - 1 && steps.last().running
        val replying = turn.any { it > (stepped ?: worked ?: -1) && thread[it].work == null && thread[it].tools.isEmpty() }
        var rowKey = ""
        for (index in turn) {
            if (row && index == anchor) {
                rowKey = unique(worked?.let(::keyOf) ?: (ThreadKeys.STEPS + steps.first().id))
                val takes = last && live != null && !busy && !replying
                folded = folded || takes
                items += WorkItem(rowKey, span, steps, live.takeIf { takes }, rowKey in opened)
            }
            val message = thread[index]
            val inner = stepped != null && index <= stepped
            when {
                message.work != null || inner && rowKey !in opened -> Unit
                message.tools.isNotEmpty() -> message.tools.forEach { items += ActivityItem(unique(ThreadKeys.TOOL + it.id), it) }
                else -> bubbles(index, inner)
            }
        }
        start = end
    }
    if (asked >= 0 && live != null && !busy && !folded) items += LiveItem(unique(ThreadKeys.LIVE), live)
    return items
}

private val ToolActivity.running: Boolean
    get() = web?.state == WebState.RUNNING || (web == null && state == ActivityState.RUNNING)

data class StepSummary(val named: List<ToolActivity>, val more: Int)

fun summaryOf(steps: List<ToolActivity>): StepSummary {
    val groups = LinkedHashMap<Any, MutableList<ToolActivity>>()
    for (step in steps) groups.getOrPut(step.web?.kind ?: step.kind) { mutableListOf() } += step
    val named = groups.values.take(NAMED_KINDS)
    return StepSummary(named.map { it.last() }, steps.size - named.sumOf { it.size })
}

fun answerStart(items: List<ThreadItem>): String? =
    items.takeLastWhile { it is BubbleItem && !it.fromUser && !it.inner }.firstOrNull()?.key

internal fun steadyEnd(thread: List<Message>): List<Message> {
    val last = thread.lastOrNull()?.takeIf { !it.fromUser && it.work == null && it.tools.isEmpty() } ?: return thread
    val text = AnswerBlocks.steady(last.text)
    return when {
        text == last.text -> thread
        text.isBlank() -> thread.dropLast(1)
        else -> thread.dropLast(1) + last.copy(text = text)
    }
}

data class Elapsed(val minutes: Int, val seconds: Int)

fun elapsedOf(span: WorkSpan, now: Long): Elapsed {
    val total = (((span.endedAt ?: now) - span.startedAt).coerceAtLeast(0L) / MS_PER_SECOND).toInt()
    return Elapsed(total / SECONDS_PER_MINUTE, total % SECONDS_PER_MINUTE)
}

enum class AlamosTab { ASSISTANT, HISTORY, TASKS }

data class ChatEntry(val id: String, val title: String, val at: Long, val current: Boolean = false)

data class TaskEntry(val id: String, val chat: String, val title: String, val status: TaskStatus, val at: Long, val detail: String = "")

fun daysBefore(at: Long, now: Long, zoneOffsetMs: (Long) -> Int): Int {
    fun day(time: Long) = Math.floorDiv(time + zoneOffsetMs(time), MS_PER_DAY)
    return (day(now) - day(at)).toInt()
}

internal const val WORK_TIME_THRESHOLD_MS = 10_000L
private const val NAMED_KINDS = 2
internal const val MS_PER_SECOND = 1000L
private const val SECONDS_PER_MINUTE = 60
private const val MS_PER_DAY = 86_400_000L

private val PARAGRAPH = Regex("\\n[ \\t]*\\n+")
