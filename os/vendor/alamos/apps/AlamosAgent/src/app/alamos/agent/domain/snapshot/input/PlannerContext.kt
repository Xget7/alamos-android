package app.alamos.agent.domain.snapshot.input

import app.alamos.agent.domain.snapshot.notification.NotificationHistory
import app.alamos.agent.domain.snapshot.state.DeviceStateSource
import app.alamos.agent.domain.snapshot.text.DeviceStateBlock
import app.alamos.agent.domain.snapshot.text.NotificationsBlock
import app.alamos.agent.domain.snapshot.text.StableBlock
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

class PlannerContext(
    private val device: DeviceStateSource,
    private val notifications: NotificationHistory,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    fun forRequest(text: String): PlannerInput {
        val state = device.read()
        val now = state.region.at(clock())
        return PlannerInput(
            stable = StableBlock.render(state),
            current = DeviceStateBlock.render(state, now) + '\n' + NotificationsBlock.render(notifications, now),
            request = text,
        )
    }

    internal fun snapshot(state: app.alamos.agent.domain.snapshot.state.DeviceState): PlannerSnapshot {
        val now = state.region.at(clock())
        return PlannerSnapshot(
            state.region, DeviceStateBlock.render(state, now), NotificationsBlock.render(notifications, now),
            now.truncatedTo(ChronoUnit.SECONDS).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME),
        )
    }
}
