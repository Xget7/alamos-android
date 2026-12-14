package app.alamos.agent.domain.snapshot.notification

import kotlin.test.Test
import kotlin.test.assertEquals

class NotificationLogTest {
    private fun note(key: String, postedAt: Long, text: String = "text") =
        NotificationRecord(key, app = "org.example", postedAtMillis = postedAt, title = "title", text = text)

    @Test
    fun `lists notifications newest first`() {
        val log = NotificationLog()
        log.posted(note("a", postedAt = 1))
        log.posted(note("b", postedAt = 2))

        assertEquals(listOf("b", "a"), log.read().newestFirst.map { it.record.key })
    }

    @Test
    fun `an update replaces the notification with the same key`() {
        val log = NotificationLog()
        log.posted(note("a", postedAt = 1, text = "one message"))
        log.posted(note("a", postedAt = 5, text = "two messages"))

        assertEquals(listOf("two messages"), log.read().newestFirst.map { it.record.text })
    }

    @Test
    fun `a removed notification stays in the log as dismissed`() {
        val log = NotificationLog()
        log.posted(note("a", postedAt = 1))
        log.removed("a")

        assertEquals(listOf(true), log.read().newestFirst.map { it.dismissed })
    }

    @Test
    fun `a notification posted again is active again`() {
        val log = NotificationLog()
        log.posted(note("a", postedAt = 1))
        log.removed("a")
        log.posted(note("a", postedAt = 2))

        assertEquals(listOf(false), log.read().newestFirst.map { it.dismissed })
    }

    @Test
    fun `drops the oldest notification above the capacity`() {
        val log = NotificationLog(capacity = 2)
        log.posted(note("a", postedAt = 1))
        log.posted(note("b", postedAt = 2))
        log.posted(note("c", postedAt = 3))

        assertEquals(listOf("c", "b"), log.read().newestFirst.map { it.record.key })
    }

    @Test
    fun `a reconnect adds the active notifications and dismisses the ones that are gone`() {
        val log = NotificationLog()
        log.posted(note("gone", postedAt = 1))
        log.posted(note("kept", postedAt = 2))

        log.replaceActive(listOf(note("kept", postedAt = 2), note("new", postedAt = 3)))

        assertEquals(
            listOf("new" to false, "kept" to false, "gone" to true),
            log.read().newestFirst.map { it.record.key to it.dismissed },
        )
    }

    @Test
    fun `above the capacity a dismissed notification goes before an older active one`() {
        val log = NotificationLog(capacity = 2)
        log.posted(note("old reminder", postedAt = 1))
        log.posted(note("read message", postedAt = 2))
        log.removed("read message")
        log.posted(note("new", postedAt = 3))

        assertEquals(listOf("new", "old reminder"), log.read().newestFirst.map { it.record.key })
    }

    @Test
    fun `the log does not receive after the listener disconnects`() {
        val log = NotificationLog()
        assertEquals(false, log.read().receiving)

        log.replaceActive(emptyList())
        assertEquals(true, log.read().receiving)

        log.disconnected()
        assertEquals(false, log.read().receiving)
    }
}
