package app.alamos.agent.domain.snapshot.notification

class PlannerNotifications(private val history: NotificationHistory) : NotificationHistory {
    override fun read(): NotificationView {
        val view = history.read()
        return view.copy(newestFirst = view.newestFirst.filter { TestSender.matches(it.record) && !TestSender.isCodeMessage(it.record) })
    }
}

internal object TestSender {
    const val APP = "com.android.messaging"
    private const val TITLE = "Peter"
    private const val CODE_PREFIX = "Alamos test code:"
    private val codePattern = Regex("""$CODE_PREFIX ([0-9]{6})""")

    fun matches(record: NotificationRecord) = record.app == APP && record.title == TITLE

    fun isCodeMessage(record: NotificationRecord) = record.text.trimStart().startsWith(CODE_PREFIX, ignoreCase = true)

    private fun code(record: NotificationRecord): String? =
        codePattern.matchEntire(record.text.trim())?.groupValues?.get(1)

    fun codeSince(history: NotificationHistory, since: Long): String? {
        val view = history.read()
        if (!view.receiving) return null
        return view.newestFirst.firstNotNullOfOrNull { stored ->
            stored.record.takeIf { it.postedAtMillis >= since && matches(it) }?.let(::code)
        }
    }
}
