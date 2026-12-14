package app.alamos.agent.domain.snapshot.state

data class NetworkState(
    val wifi: WifiState,
    val cellularData: Boolean,
    val airplaneMode: Boolean,
    val bluetooth: Boolean,
)
