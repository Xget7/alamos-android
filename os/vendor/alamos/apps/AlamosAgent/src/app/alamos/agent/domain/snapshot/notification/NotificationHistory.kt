package app.alamos.agent.domain.snapshot.notification

fun interface NotificationHistory {
    fun read(): NotificationView
}
