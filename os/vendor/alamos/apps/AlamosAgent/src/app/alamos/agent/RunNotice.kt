package app.alamos.agent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import app.alamos.agent.ui.task.NoticeChange
import app.alamos.agent.ui.task.NoticeHeader
import app.alamos.agent.ui.task.RunFeed
import app.alamos.agent.ui.task.TaskNotice
import app.alamos.agent.ui.task.TaskStateListener
import app.alamos.agent.ui.task.noticeChange
import app.alamos.agent.ui.task.noticeOf
import app.alamos.task.TaskState
import app.alamos.task.TaskStatus
import app.alamos.task.label
import app.alamos.ui.tokens.Role

internal class RunNotice(private val context: Context) : TaskStateListener {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val open = pending(RunNoticeReceiver.OPEN)
    private val clear = pending(RunNoticeReceiver.CLEAR)
    private var last: TaskNotice? = null

    init {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.notice_channel), NotificationManager.IMPORTANCE_LOW),
        )
        cancelTaskNotices(manager)
    }

    fun follow(feed: RunFeed): AutoCloseable {
        val link = feed.observe(this)
        return AutoCloseable {
            link.close()
            last?.let { manager.cancel(it.status.name, ID) }
        }
    }

    override fun onState(state: TaskState?) {
        val next = noticeOf(state)
        when (val change = noticeChange(last, next)) {
            NoticeChange.None -> Unit
            NoticeChange.Remove -> last?.let { manager.cancel(it.status.name, ID) }
            is NoticeChange.Post -> {
                change.replaces?.let { manager.cancel(it.name, ID) }
                manager.notify(change.notice.status.name, ID, build(change.notice))
            }
        }
        last = next
    }

    private fun build(notice: TaskNotice): Notification {
        val builder = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.alamos_mark)
            .setColor(Role.TINT)
            .setContentTitle(notice.title)
            .setContentText(notice.text.ifEmpty { null })
            .setSubText(header(notice.header))
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(notice.ongoing)
            .setContentIntent(open)
            .setDeleteIntent(if (notice.ongoing) null else clear)
            .setCategory(if (notice.progress != null) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
        notice.progress?.let { builder.setProgress(it.total, it.done, it.indeterminate) }
        return builder.build()
    }

    private fun header(header: NoticeHeader): String = when (header) {
        is NoticeHeader.Count -> context.getString(app.alamos.task.R.string.task_count, header.count.number, header.count.total)
        is NoticeHeader.Status -> context.getString(header.status.label)
        NoticeHeader.Planning -> context.getString(R.string.notice_planning)
        NoticeHeader.Checking -> context.getString(R.string.notice_checking)
    }

    private fun pending(action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        0,
        Intent(action).setClass(context, RunNoticeReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE,
    )

    companion object {
        private const val CHANNEL = "tasks"
        private const val ID = 1

        fun cancelTaskNotices(manager: NotificationManager) {
            TaskStatus.entries.forEach { manager.cancel(it.name, ID) }
        }
    }
}
