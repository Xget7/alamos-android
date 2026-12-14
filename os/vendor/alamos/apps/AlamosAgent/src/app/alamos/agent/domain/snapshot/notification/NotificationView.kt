package app.alamos.agent.domain.snapshot.notification

data class NotificationView(val receiving: Boolean, val newestFirst: List<StoredNotification>)
