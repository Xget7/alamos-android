package app.alamos.agent

import android.content.Context
import app.alamos.agent.domain.planner.read.DeviceReadTools
import app.alamos.agent.domain.planner.read.ReadSources
import app.alamos.agent.domain.planner.read.ReadTools
import app.alamos.agent.domain.snapshot.input.PlannerContext
import app.alamos.agent.domain.snapshot.notification.NotificationLog
import app.alamos.agent.domain.snapshot.notification.PlannerNotifications
import app.alamos.agent.platform.device.read.AndroidReadSources
import app.alamos.agent.platform.device.state.AndroidDeviceStateSource

internal object PlannerInputs {
    val notifications = NotificationLog()
    private val plannerNotifications = PlannerNotifications(notifications)

    @Volatile
    private var deviceSource: AndroidDeviceStateSource? = null

    fun device(caller: Context): AndroidDeviceStateSource =
        deviceSource ?: synchronized(this) {
            deviceSource ?: AndroidDeviceStateSource(caller.applicationContext).also { deviceSource = it }
        }

    @Volatile
    private var context: PlannerContext? = null

    fun context(caller: Context): PlannerContext =
        context ?: synchronized(this) {
            context ?: PlannerContext(device(caller), plannerNotifications)
                .also { context = it }
        }

    @Volatile
    private var sources: ReadSources? = null

    fun sources(caller: Context): ReadSources =
        sources ?: synchronized(this) {
            sources ?: AndroidReadSources(caller.applicationContext).sources(plannerNotifications).also { sources = it }
        }

    @Volatile
    private var readTools: ReadTools? = null

    fun readTools(caller: Context): ReadTools =
        readTools ?: synchronized(this) {
            readTools ?: DeviceReadTools.all(sources(caller)).also { readTools = it }
        }
}
