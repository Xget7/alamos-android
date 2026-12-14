package app.alamos.agent.platform.device.state

import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.SupplicantState
import android.net.wifi.WifiManager
import android.provider.Settings
import android.telephony.TelephonyManager
import app.alamos.agent.domain.snapshot.state.NetworkState
import app.alamos.agent.domain.snapshot.state.WifiState

internal class NetworkStateReader(private val context: Context) {
    fun read() = NetworkState(
        wifi = wifi(),
        cellularData = cellularData(),
        airplaneMode = Settings.Global.getInt(context.contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) != 0,
        bluetooth = context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled == true,
    )

    private fun cellularData(): Boolean =
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_TELEPHONY_DATA) &&
            context.getSystemService(TelephonyManager::class.java)?.isDataEnabled == true

    @Suppress("DEPRECATION")
    private fun wifi(): WifiState {
        val wifi = context.getSystemService(WifiManager::class.java)
        if (!wifi.isWifiEnabled) return WifiState.Off
        val info = wifi.connectionInfo
        if (info == null || info.supplicantState != SupplicantState.COMPLETED) return WifiState.NotConnected
        val ssid = info.ssid?.takeUnless { it == WifiManager.UNKNOWN_SSID }?.removeSurrounding("\"")
        return WifiState.Connected(ssid)
    }
}
