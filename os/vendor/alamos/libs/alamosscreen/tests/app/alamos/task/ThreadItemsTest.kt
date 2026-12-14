package app.alamos.task

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ThreadItemsTest {
    @Test fun noAssistantActivityBeforeTheFirstUserMessage() {
        assertTrue(threadItems(emptyList(), live = "Thinking").isEmpty())
    }

    @Test fun shortFinishedWorkOmitsTheTimer() {
        fun items(ms: Long) = threadItems(listOf(work.copy(work = WorkSpan(0L, ms))))
        assertEquals(emptyList<ThreadItem>(), items(9_999L))
        assertEquals(true, items(10_000L).single() is WorkItem)
    }

    @Test fun runningWorkShowsItsTimerFromTheStart() {
        assertEquals(true, threadItems(listOf(work)).single() is WorkItem)
    }

    @Test
    fun `paragraph keys persist during streaming and code stays together`() {
        fun rows(value: String) = threadItems(listOf(Message(false, value, key = "a")))
        assertEquals(listOf("a", "a:p1"), rows("First\n\nSecond").map { it.key })
        assertEquals(listOf("a", "a:p1"), rows("First\n\nSecond sentence").map { it.key })
        assertEquals(1, rows("```kt\na\n\nb\n```").size)
        assertEquals(1, rows("Table\n\n| A | B |").size)
    }

    private val ask = Message(fromUser = true, text = "Open YouTube in the browser", key = "m1")
    private val work = Message(false, "", key = "w1", work = WorkSpan(1_000L))
    private fun call(id: String, kind: ActivityKind, state: ActivityState = ActivityState.RUNNING) =
        Message(false, "", listOf(ToolActivity(id, id, kind = kind, state = state)), key = "c$id")

    private fun say(key: String, text: String) = Message(false, text, key = key)
    private val shortWork = work.copy(work = WorkSpan(1_000L, 3_000L))
    private val turn = listOf(
        ask, shortWork, say("s1", "Looking."), call("a", ActivityKind.APPS_FIND, ActivityState.DONE),
        say("s2", "Starting."), call("b", ActivityKind.TASK_START, ActivityState.DONE), say("m2", "I opened the display settings."),
    )

    @Test
    fun `the steps and the thinking of a turn compact into one row, and the reply stays`() {
        val items = threadItems(turn)
        assertEquals(listOf("m1", "read:m1", "w1", "m2"), items.map { it.key })
        val row = items[2] as WorkItem
        assertEquals(listOf("a", "b"), row.steps.map { it.id })
        assertFalse(row.opened)
    }

    @Test
    fun `an opened row shows its thinking and its steps in their order`() {
        val items = threadItems(turn, opened = setOf("w1"))
        assertEquals(listOf("m1", "read:m1", "w1", "s1", "t:a", "s2", "t:b", "m2"), items.map { it.key })
        assertTrue((items[2] as WorkItem).opened)
        val texts = items.filterIsInstance<BubbleItem>().filter { !it.fromUser }
        assertEquals(listOf(true, true, false), texts.map { it.inner })
        assertEquals("m2", answerStart(items))
    }

    @Test
    fun `the row of a turn keeps its key from the first step to the end`() {
        val first = threadItems(listOf(ask, work, call("a", ActivityKind.DEFAULT_APPS)))
        val later = threadItems(
            listOf(ask, work, call("a", ActivityKind.DEFAULT_APPS, ActivityState.DONE), call("b", ActivityKind.APPS_FIND), say("m2", "Done")),
        )
        assertEquals(listOf("m1", "read:m1", "w1"), first.map { it.key })
        assertEquals(listOf("m1", "read:m1", "w1", "m2"), later.map { it.key })
        assertEquals(listOf(ActivityState.DONE, ActivityState.RUNNING), (later[2] as WorkItem).steps.map { it.state })
    }

    @Test
    fun `the thinking folds into the row of the turn, and a running step takes its place`() {
        val thinking = threadItems(listOf(ask, work), live = "Thinking")
        assertEquals("Thinking", (thinking.last() as WorkItem).live)
        val running = threadItems(listOf(ask, work, call("a", ActivityKind.DEFAULT_APPS)), live = "Thinking")
        assertNull((running.last() as WorkItem).live)
        val between = threadItems(listOf(ask, work, call("a", ActivityKind.DEFAULT_APPS, ActivityState.DONE)), live = "Thinking")
        assertEquals("Thinking", (between.last() as WorkItem).live)
        for (items in listOf(thinking, running, between)) assertTrue(items.none { it is LiveItem })
    }

    @Test
    fun `the thinking has its own row when the turn has no row or the reply has started`() {
        assertEquals(LiveItem("live", "Thinking"), threadItems(listOf(ask), live = "Thinking").last())
        val replying = threadItems(listOf(ask, work, call("a", ActivityKind.DEFAULT_APPS, ActivityState.DONE), say("m2", "I")), live = "Thinking")
        assertEquals(listOf("w1", "m2", "live"), replying.takeLast(3).map { it.key })
    }

    @Test
    fun `the summary names the first two kinds of step with their latest state and counts the rest`() {
        fun step(id: String, kind: ActivityKind, state: ActivityState = ActivityState.DONE) = ToolActivity(id, id, kind = kind, state = state)
        val page = ToolActivity("p", "page", web = WebActivity(WebKind.PAGE, WebState.DONE))
        val steps = listOf(
            step("a", ActivityKind.APPS_FIND), step("b", ActivityKind.TASK_START), step("c", ActivityKind.APPS_FIND, ActivityState.FAILED),
            page, step("d", ActivityKind.LOCATION),
        )
        assertEquals(StepSummary(listOf(steps[2], steps[1]), 2), summaryOf(steps))
        assertEquals(StepSummary(listOf(steps[0]), 0), summaryOf(steps.take(1)))
    }

    @Test
    fun `a wait for an agent is its own kind and keeps the name of the agent`() {
        val waiting = ToolActivity("d1", "delegate", kind = ActivityKind.WAITING, agent = "Research")
        val items = threadItems(listOf(ask, work, Message(false, "", listOf(waiting), key = "x")), live = "Thinking")
        val item = (items.last() as WorkItem).steps.single()
        assertEquals(ActivityKind.WAITING, item.kind)
        assertEquals("Research", item.agent)
        val ended = threadItems(listOf(ask, work, Message(false, "", listOf(waiting.copy(state = ActivityState.STOPPED)), key = "x")), opened = setOf("w1"))
        assertEquals("t:d1", ended.last().key)
        assertEquals(ActivityState.STOPPED, (ended.last() as ActivityItem).activity.state)
    }

    @Test
    fun `no ordinary tool call is a wait for an agent`() {
        val kinds = listOf(call("a", ActivityKind.DEFAULT_APPS), call("b", ActivityKind.OTHER)).flatMap { it.tools }.map { it.kind }
        assertTrue(ActivityKind.WAITING !in kinds)
        assertEquals(ActivityKind.OTHER, ToolActivity("c", "unknown_tool").kind)
    }

    @Test
    fun `the read receipt follows the message that it names`() {
        val items = threadItems(listOf(ask, work, Message(false, "Hello", key = "m2")), ReadReceipt(0, 5L))
        assertEquals(listOf("m1", "read:m1", "w1", "m2"), items.map { it.key })
    }

    @Test
    fun `the receipt of a new message holds its place from the send until the read time comes`() {
        val thread = listOf(ask, work)
        val sent = threadItems(thread)
        val read = threadItems(thread, ReadReceipt(0, 5L))
        assertEquals(listOf("m1", "read:m1", "w1"), sent.map { it.key })
        assertEquals(sent.map { it.key }, read.map { it.key })
        assertEquals(null, (sent[1] as ReceiptItem).at)
        assertEquals(5L, (read[1] as ReceiptItem).at)
    }

    @Test
    fun `the receipt row stays when the work ends before the read time comes`() {
        val running = threadItems(listOf(ask, work)).map { it.key }
        val ended = threadItems(listOf(ask, work.copy(work = WorkSpan(1_000L, 2_000L)), Message(false, "Done", key = "m2"))).map { it.key }
        assertEquals(listOf("m1", "read:m1", "w1"), running)
        assertEquals(listOf("m1", "read:m1", "m2"), ended)
    }

    @Test
    fun `a message with no work and no read time has no empty receipt row`() {
        val restored = threadItems(listOf(ask, Message(false, "Hello", key = "m2")))
        assertEquals(listOf("m1", "m2"), restored.map { it.key })
    }

    @Test
    fun `only the last message of the user has a receipt, so a receipt never moves to a later message`() {
        val again = Message(fromUser = true, text = "Now open the camera", key = "m3")
        val thread = listOf(ask, work.copy(work = WorkSpan(1_000L, 2_000L)), Message(false, "Hello", key = "m2"), again, work.copy(key = "w3"))
        val sent = threadItems(thread, ReadReceipt(0, 5L)).filterIsInstance<ReceiptItem>()
        val read = threadItems(thread, ReadReceipt(3, 9L)).filterIsInstance<ReceiptItem>()
        assertEquals(listOf(ReceiptItem("read:m3", null)), sent)
        assertEquals(listOf(ReceiptItem("read:m3", 9L)), read)
    }

    @Test
    fun `messages with no key get the key of their position and equal tool ids stay apart`() {
        val thread = listOf(Message(true, "A"), Message(false, "B"), call("a", ActivityKind.OTHER), call("a", ActivityKind.OTHER))
        assertEquals(listOf("#0", "steps:a"), threadItems(thread).map { it.key })
        assertEquals(listOf("#0", "steps:a", "#1", "t:a", "t:a#1"), threadItems(thread, opened = setOf("steps:a")).map { it.key })
    }

    @Test
    fun `the elapsed time is the real time from the start to the end or to now`() {
        assertEquals(Elapsed(0, 2), elapsedOf(WorkSpan(1_000L), now = 3_999L))
        assertEquals(Elapsed(1, 5), elapsedOf(WorkSpan(1_000L, endedAt = 66_000L), now = 900_000L))
        assertEquals(Elapsed(0, 0), elapsedOf(WorkSpan(5_000L), now = 1_000L))
    }

    @Test
    fun `a day is counted in the time zone of the phone`() {
        val day = 86_400_000L
        assertEquals(0, daysBefore(at = 10 * day + 100, now = 10 * day + 5_000) { 0 })
        assertEquals(1, daysBefore(at = 10 * day - 1, now = 10 * day + 1) { 0 })
        assertEquals(0, daysBefore(at = 10 * day - 1, now = 10 * day + 1) { -3_600_000 })
    }

    @Test
    fun `the answer at the end of a thread starts at its first paragraph`() {
        val ask = Message(true, "Weather?", key = "m1")
        val answer = Message(false, "Sunny.\n\nWarm at noon.", key = "m2")
        assertEquals("m2", answerStart(threadItems(listOf(ask, answer))))
        assertEquals(null, answerStart(threadItems(listOf(ask))))
        assertEquals(null, answerStart(threadItems(listOf(ask, answer), live = "Thinking")))
        assertEquals("m4", answerStart(threadItems(listOf(ask, answer, ask.copy(key = "m3"), answer.copy(key = "m4")))))
    }
}
