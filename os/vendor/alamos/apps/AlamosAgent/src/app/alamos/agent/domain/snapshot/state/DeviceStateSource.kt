package app.alamos.agent.domain.snapshot.state

fun interface DeviceStateSource {
    fun read(): DeviceState
}
