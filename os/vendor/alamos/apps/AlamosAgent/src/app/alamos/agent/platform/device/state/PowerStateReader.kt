package app.alamos.agent.platform.device.state

import android.content.Context
import android.os.BatteryManager
import android.os.PowerManager
import app.alamos.agent.domain.snapshot.state.PowerState

internal class PowerStateReader(private val context: Context) {
    fun read(): PowerState {
        val battery = context.getSystemService(BatteryManager::class.java)
        return PowerState(
            batteryPercent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)
                .takeIf { it in 0..100 },
            charging = battery.isCharging,
            saver = context.getSystemService(PowerManager::class.java).isPowerSaveMode,
        )
    }
}
