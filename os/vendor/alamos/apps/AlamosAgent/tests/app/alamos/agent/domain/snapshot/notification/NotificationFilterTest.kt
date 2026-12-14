package app.alamos.agent.domain.snapshot.notification

import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationFilterTest {
    private val filter = NotificationFilter(ownPackage = "app.alamos.agent")

    private fun note(app: String = "org.example", title: String = "Peter", text: String = "hello") =
        NotificationRecord("key", app, postedAtMillis = 1, title = title, text = text)

    @Test
    fun `a message of another app is stored`() {
        assertEquals(true, filter.stores(note(), ongoing = false, groupSummary = false))
    }

    @Test
    fun `a notification with only a title or only a text is stored`() {
        assertEquals(true, filter.stores(note(title = ""), ongoing = false, groupSummary = false))
        assertEquals(true, filter.stores(note(text = " "), ongoing = false, groupSummary = false))
    }

    @Test
    fun `our own, ongoing, group summary and empty notifications are not stored`() {
        assertEquals(false, filter.stores(note(app = "app.alamos.agent"), ongoing = false, groupSummary = false))
        assertEquals(false, filter.stores(note(), ongoing = true, groupSummary = false))
        assertEquals(false, filter.stores(note(), ongoing = false, groupSummary = true))
        assertEquals(false, filter.stores(note(title = " ", text = ""), ongoing = false, groupSummary = false))
    }
}
