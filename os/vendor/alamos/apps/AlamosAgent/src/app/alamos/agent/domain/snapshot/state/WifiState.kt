package app.alamos.agent.domain.snapshot.state

sealed interface WifiState {
    data object Off : WifiState
    data object NotConnected : WifiState
    data class Connected(val ssid: String?) : WifiState
}
