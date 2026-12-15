package app.alamos.agent.platform.device.notification

import android.app.Notification
import android.service.notification.StatusBarNotification
import app.alamos.agent.domain.snapshot.notification.NotificationFilter
import app.alamos.agent.domain.snapshot.notification.NotificationRecord

internal class NotificationRecords(ownPackage: String) {
    private val filter = NotificationFilter(ownPackage)

    fun from(notification: StatusBarNotification): NotificationRecord? {
        val content = notification.notification
        val extras = content.extras
        val latest = extras.getParcelableArray(Notification.EXTRA_MESSAGES, android.os.Bundle::class.java)
            ?.lastOrNull()?.getCharSequence("text")?.takeIf { it.isNotBlank() }
        val record = NotificationRecord(
            key = notification.key,
            app = notification.packageName,
            postedAtMillis = notification.postTime,
            title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty(),
            text = (latest ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.takeIf { it.isNotBlank() }
                ?: extras.getCharSequence(Notification.EXTRA_TEXT))
                ?.toString().orEmpty(),
        )
        val groupSummary = content.flags and Notification.FLAG_GROUP_SUMMARY != 0
        return record.takeIf { filter.stores(it, notification.isOngoing, groupSummary) }
    }
}
