package app.alamos.agent.platform.device.state

import android.app.KeyguardManager
import android.content.Context
import app.alamos.agent.domain.snapshot.state.DeviceState
import app.alamos.agent.domain.snapshot.state.DeviceStateSource

internal class AndroidDeviceStateSource(private val context: Context) : DeviceStateSource {
    private val region = RegionReader(context)
    private val apps = InstalledAppsReader(context)
    private val network = NetworkStateReader(context)
    private val power = PowerStateReader(context)
    private val sound = SoundStateReader(context)

    fun launchableApps() = apps.read(region.read().locale)

    override fun read() = read(includeApps = true)

    fun read(includeApps: Boolean): DeviceState {
        val region = region.read()
        return DeviceState(
            apps = if (includeApps) apps.read(region.locale) else emptyList(),
            region = region,
            network = network.read(),
            power = power.read(),
            sound = sound.read(),
            locked = context.getSystemService(KeyguardManager::class.java).isDeviceLocked,
        )
    }
}
