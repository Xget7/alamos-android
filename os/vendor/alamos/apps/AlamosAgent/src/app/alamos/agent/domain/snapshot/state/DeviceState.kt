package app.alamos.agent.domain.snapshot.state

data class DeviceState(
    val apps: List<InstalledApp>,
    val region: Region,
    val network: NetworkState,
    val power: PowerState,
    val sound: SoundState,
    val locked: Boolean,
)
