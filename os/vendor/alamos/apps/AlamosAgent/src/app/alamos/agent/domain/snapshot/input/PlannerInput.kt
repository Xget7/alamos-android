package app.alamos.agent.domain.snapshot.input

import app.alamos.agent.domain.snapshot.state.Region

class PlannerInput internal constructor(val stable: String, val current: String, val request: String)

internal class PlannerSnapshot(
    val region: Region,
    val deviceState: String,
    val notifications: String,
    val localTime: String,
)
