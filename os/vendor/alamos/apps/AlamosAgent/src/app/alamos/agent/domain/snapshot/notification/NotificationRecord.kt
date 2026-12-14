package app.alamos.agent.domain.snapshot.notification

data class NotificationRecord(
    val key: String,
    val app: String,
    val postedAtMillis: Long,
    val title: String,
    val text: String,
)
