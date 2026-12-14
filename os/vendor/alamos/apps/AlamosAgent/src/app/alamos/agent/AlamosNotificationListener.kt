package app.alamos.agent

import android.os.Build
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import app.alamos.agent.domain.planner.read.ReadCall
import app.alamos.agent.platform.device.notification.NotificationRecords
import java.io.FileDescriptor
import java.io.PrintWriter

class AlamosNotificationListener : NotificationListenerService() {
    private val log get() = PlannerInputs.notifications
    private val records by lazy { NotificationRecords(packageName) }

    override fun onListenerConnected() {
        log.replaceActive(activeNotifications.orEmpty().mapNotNull(records::from))
    }

    override fun onListenerDisconnected() {
        log.disconnected()
    }

    override fun onNotificationPosted(notification: StatusBarNotification) {
        records.from(notification)?.let(log::posted) ?: log.removed(notification.key)
    }

    override fun onNotificationRemoved(notification: StatusBarNotification) {
        log.removed(notification.key)
    }

    override fun dump(fd: FileDescriptor, writer: PrintWriter, args: Array<String>) {
        if (args.isEmpty() || Build.TYPE == "user") return
        if (args[0] == DUMP_READS) {
            val tools = PlannerInputs.readTools(this)
            for (tool in tools.all) writer.println(tools.run(ReadCall(tool.name, tool.name, emptyMap())).text)
            return
        }
        val input = PlannerInputs.context(this).forRequest(args.joinToString(" "))
        writer.println(input.stable)
        writer.println(input.current)
        writer.println("<request>${input.request}</request>")
    }

    private companion object {
        const val DUMP_READS = "--reads"
    }
}
