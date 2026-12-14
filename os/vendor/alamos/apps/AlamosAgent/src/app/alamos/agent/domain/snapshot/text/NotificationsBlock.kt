package app.alamos.agent.domain.snapshot.text

import app.alamos.agent.domain.snapshot.notification.NotificationHistory
import app.alamos.agent.domain.snapshot.notification.StoredNotification
import java.time.Instant
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object NotificationsBlock {
    private const val MAX_NOTIFICATIONS = 30
    private const val MAX_INDEX_CHARACTERS = 2100
    private const val INDEX_TITLE_LENGTH = 40
    private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern(SnapshotText.TIME_PATTERN)
    private val DATE_TIME: DateTimeFormatter = DateTimeFormatter.ofPattern(SnapshotText.DATE_TIME_PATTERN)

    fun render(history: NotificationHistory, now: ZonedDateTime): String = buildString {
        val view = history.read()
        append(if (view.receiving) SnapshotText.NOTIFICATIONS_OPEN else SnapshotText.NOTIFICATIONS_OPEN_NOT_RECEIVING)
        append('\n')
        val budget = length + MAX_INDEX_CHARACTERS
        for (stored in view.newestFirst.take(MAX_NOTIFICATIONS)) {
            val line = indexLine(stored, now)
            if (length + line.length + 1 > budget) break
            append(line).append('\n')
        }
        append(SnapshotText.NOTIFICATIONS_CLOSE)
    }

    fun indexLine(stored: StoredNotification, now: ZonedDateTime): String = buildString {
        head(stored, now, INDEX_TITLE_LENGTH)
        state(stored)
    }

    fun fullLine(stored: StoredNotification, now: ZonedDateTime): String = buildString {
        head(stored, now, UntrustedText.MAX_LENGTH)
        append(SnapshotText.NOTIFICATION_TEXT).append(UntrustedText.quote(stored.record.text))
        state(stored)
    }

    private fun StringBuilder.head(stored: StoredNotification, now: ZonedDateTime, titleLength: Int) {
        val record = stored.record
        val posted = Instant.ofEpochMilli(record.postedAtMillis).atZone(now.zone)
        val sameDay = posted.toLocalDate().isEqual(now.toLocalDate())
        append(stored.indexId).append(' ').append(posted.format(if (sameDay) TIME else DATE_TIME))
        append(SnapshotText.NOTIFICATION_APP).append(UntrustedText.name(record.app))
        append(SnapshotText.NOTIFICATION_TITLE).append(UntrustedText.quote(record.title, titleLength))
    }

    private fun StringBuilder.state(stored: StoredNotification) {
        append(if (stored.dismissed) SnapshotText.NOTIFICATION_DISMISSED else SnapshotText.NOTIFICATION_SHOWN)
    }
}
