package app.alamos.agent.domain.snapshot.notification

class NotificationFilter(private val ownPackage: String) {
    fun stores(record: NotificationRecord, ongoing: Boolean, groupSummary: Boolean): Boolean =
        record.app != ownPackage && !ongoing && !groupSummary &&
            (record.title.isNotBlank() || record.text.isNotBlank())
}
