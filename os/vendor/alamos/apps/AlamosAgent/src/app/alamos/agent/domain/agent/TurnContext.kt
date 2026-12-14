package app.alamos.agent.domain.agent

import app.alamos.agent.domain.command.Language
import app.alamos.agent.domain.command.Limits
import app.alamos.agent.domain.orchestrator.InputSource
import app.alamos.agent.domain.orchestrator.ServiceField
import app.alamos.agent.domain.snapshot.input.PlannerSnapshot

internal data class TurnContext(
    val inputSource: InputSource,
    val locale: String,
    val timeZone: String,
    val localTime: String,
    val foregroundApp: String?,
    val deviceState: String,
    val notifications: String,
    val screen: String,
    val allowCloudVision: Boolean = false,
    val allowAll: Boolean = false,
) {
    fun toWire(): Map<String, Any?> = linkedMapOf<String, Any?>(
        ServiceField.INPUT_SOURCE to inputSource.wire,
        ServiceField.LOCALE to locale,
        ServiceField.TIME_ZONE to timeZone,
        AgentField.LOCAL_TIME to localTime,
        ServiceField.FOREGROUND_APP to foregroundApp,
        ServiceField.DEVICE_STATE to deviceState,
        ServiceField.NOTIFICATIONS to notifications,
        ServiceField.SCREEN to screen,
    ).apply {
        if (allowCloudVision) put(ServiceField.ALLOW_CLOUD_VISION, true)
        if (allowAll) put(AgentField.ALLOW_ALL, true)
    }

    companion object {
        private const val MAX_STATE = 16_000
        private const val MAX_SCREEN = 16_000
        private const val NO_SCREEN = ""
        private val packagePattern = Regex(Language.PACKAGE_PATTERN)

        fun from(
            source: InputSource,
            snapshot: PlannerSnapshot,
            foreground: String?,
            screen: String? = null,
            allowCloudVision: Boolean = false,
            allowAll: Boolean = false,
        ) = TurnContext(
            inputSource = source,
            locale = snapshot.region.locale,
            timeZone = snapshot.region.timeZone,
            localTime = snapshot.localTime,
            foregroundApp = foreground?.takeIf { it.length <= Limits.MAX_PACKAGE && packagePattern.matches(it) },
            deviceState = snapshot.deviceState.take(MAX_STATE),
            notifications = snapshot.notifications.take(MAX_STATE),
            screen = screen?.takeIf { it.length <= MAX_SCREEN } ?: NO_SCREEN,
            allowCloudVision = allowCloudVision,
            allowAll = allowAll,
        )
    }
}
