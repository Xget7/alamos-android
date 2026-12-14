package app.alamos.agent.domain.snapshot.text

import app.alamos.agent.domain.snapshot.state.DeviceState
import app.alamos.agent.domain.snapshot.state.NetworkState
import app.alamos.agent.domain.snapshot.state.PowerState
import app.alamos.agent.domain.snapshot.state.Ringer
import app.alamos.agent.domain.snapshot.state.SoundState
import app.alamos.agent.domain.snapshot.state.WifiState
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

internal object DeviceStateBlock {
    private val AS_OF: DateTimeFormatter = DateTimeFormatter.ofPattern(SnapshotText.AS_OF_PATTERN)
    private val RINGER = Ringer.entries.associateWith { it.name.lowercase() }

    fun render(state: DeviceState, now: ZonedDateTime): String = buildString {
        append(SnapshotText.DEVICE_STATE_AS_OF).append(now.format(AS_OF)).append(SnapshotText.DEVICE_STATE_OPEN_END)
        append('\n')
        net(state.network)
        power(state.power)
        sound(state.sound)
        append(SnapshotText.LOCK_LOCKED).append(yesNo(state.locked)).append('\n')
        append(SnapshotText.DEVICE_STATE_CLOSE)
    }

    private fun StringBuilder.net(network: NetworkState) {
        append(SnapshotText.NET)
        when (val wifi = network.wifi) {
            WifiState.Off -> append(SnapshotText.WIFI_OFF)
            WifiState.NotConnected -> append(SnapshotText.WIFI_NOT_CONNECTED)
            is WifiState.Connected ->
                append(SnapshotText.WIFI_SSID).append(wifi.ssid?.let(UntrustedText::quote) ?: SnapshotText.UNKNOWN)
        }
        append(SnapshotText.CELL).append(onOff(network.cellularData))
        append(SnapshotText.AIRPLANE).append(onOff(network.airplaneMode))
        append(SnapshotText.BLUETOOTH).append(onOff(network.bluetooth)).append('\n')
    }

    private fun StringBuilder.power(power: PowerState) {
        append(SnapshotText.POWER_BATTERY).append(power.batteryPercent ?: SnapshotText.UNKNOWN)
        append(SnapshotText.CHARGING).append(yesNo(power.charging))
        append(SnapshotText.SAVER).append(onOff(power.saver)).append('\n')
    }

    private fun StringBuilder.sound(sound: SoundState) {
        append(SnapshotText.SOUND_RINGER).append(RINGER.getValue(sound.ringer))
        append(SnapshotText.DO_NOT_DISTURB).append(sound.doNotDisturb?.let(::onOff) ?: SnapshotText.UNKNOWN)
        append('\n')
    }

    private fun onOff(value: Boolean) = if (value) SnapshotText.ON else SnapshotText.OFF

    private fun yesNo(value: Boolean) = if (value) SnapshotText.YES else SnapshotText.NO
}
