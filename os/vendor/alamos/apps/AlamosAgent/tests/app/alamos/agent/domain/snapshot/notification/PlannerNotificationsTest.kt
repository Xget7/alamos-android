package app.alamos.agent.domain.snapshot.notification

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class PlannerNotificationsTest {
    private val log = NotificationLog()
    private val planner = PlannerNotifications(log)

    private fun note(key: String, app: String, title: String) =
        NotificationRecord(key, app, postedAtMillis = key.length.toLong(), title = title, text = "text")

    @Test
    fun `notifications from all senders and apps reach the planner`() {
        log.posted(note("sms-peter", "com.android.messaging", "Peter"))
        log.posted(note("sms-anna", "com.android.messaging", "Anna"))
        log.posted(note("chat-peter", "org.telegram.messenger", "Peter"))
        log.posted(note("sms-peter-like", "com.android.messaging", "Peter Pan"))

        assertEquals(listOf("sms-peter-like", "chat-peter", "sms-peter", "sms-anna"), planner.read().newestFirst.map { it.record.key })
    }

    @Test
    fun `only fresh exact codes from the approved test sender are available locally`() {
        val old = note("old", TestSender.APP, "Peter").copy(text = "Alamos test code: 111111", postedAtMillis = 1)
        val fresh = note("fresh", TestSender.APP, "Peter").copy(text = "Alamos test code: 222222", postedAtMillis = 2)
        val malformed = note("malformed", TestSender.APP, "Peter").copy(text = "Alamos test code: 333333 and text", postedAtMillis = 3)
        val other = note("different-sender", TestSender.APP, "Anna").copy(text = "Alamos test code: 444444", postedAtMillis = 4)
        val app = note("different-app", "org.example", "Peter").copy(text = "Alamos test code: 555555", postedAtMillis = 5)
        log.replaceActive(listOf(old, fresh, malformed, other, app))

        assertEquals("222222", TestSender.codeSince(log, 2))
        assertNull(TestSender.codeSince(log, 3))
        assertEquals(emptyList(), planner.read().newestFirst)

        log.disconnected()
        assertNull(TestSender.codeSince(log, 0))
    }
}
