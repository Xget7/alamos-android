package app.alamos.agent.domain.snapshot.state

data class PowerState(val batteryPercent: Int?, val charging: Boolean, val saver: Boolean)
