package app.alamos.agent.domain.snapshot.notification

class NotificationLog(private val capacity: Int = 200) : NotificationHistory {
    private val byKey = HashMap<String, StoredNotification>()
    private var lastId = 0
    private var receiving = false

    @Synchronized
    fun posted(record: NotificationRecord) {
        val id = byKey[record.key]?.id ?: ++lastId
        byKey[record.key] = StoredNotification(id, record, dismissed = false)
        while (byKey.size > capacity) byKey.remove(nextToDrop().record.key)
    }

    @Synchronized
    fun removed(key: String) {
        byKey.computeIfPresent(key) { _, stored -> stored.copy(dismissed = true) }
    }

    @Synchronized
    fun replaceActive(active: List<NotificationRecord>) {
        val activeKeys = active.mapTo(HashSet()) { it.key }
        byKey.keys.filter { it !in activeKeys }.forEach(::removed)
        active.forEach(::posted)
        receiving = true
    }

    @Synchronized
    fun disconnected() {
        receiving = false
    }

    @Synchronized
    override fun read() =
        NotificationView(receiving, byKey.values.sortedByDescending { it.record.postedAtMillis })

    private fun nextToDrop(): StoredNotification =
        byKey.values.minWith(compareBy<StoredNotification> { !it.dismissed }.thenBy { it.record.postedAtMillis })
}
