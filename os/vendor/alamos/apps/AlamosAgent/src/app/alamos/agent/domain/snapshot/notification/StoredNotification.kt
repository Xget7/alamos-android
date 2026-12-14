package app.alamos.agent.domain.snapshot.notification

data class StoredNotification(val id: Int, val record: NotificationRecord, val dismissed: Boolean) {
    val indexId: String = ID_PREFIX + id

    private companion object {
        const val ID_PREFIX = "n"
    }
}
