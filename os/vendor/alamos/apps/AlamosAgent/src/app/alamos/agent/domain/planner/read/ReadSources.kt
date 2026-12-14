package app.alamos.agent.domain.planner.read

import app.alamos.agent.domain.snapshot.notification.NotificationHistory
import app.alamos.agent.domain.snapshot.state.InstalledApp
import app.alamos.agent.domain.snapshot.state.Region

internal data class DefaultApps(val browser: String?, val messages: String?, val phone: String?, val home: String?)

internal data class Position(val latitude: Double, val longitude: Double, val accuracyMeters: Float, val atMillis: Long)

internal data class Account(val name: String, val type: String)

internal class ReadSources(
    val region: () -> Region,
    val notifications: NotificationHistory,
    val foreground: () -> InstalledApp?,
    val defaults: () -> DefaultApps,
    val location: () -> Position?,
    val savedWifi: () -> List<String>,
    val accounts: () -> List<Account>,
)
