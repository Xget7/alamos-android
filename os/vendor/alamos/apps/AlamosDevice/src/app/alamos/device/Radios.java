package app.alamos.device;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.net.wifi.WifiManager;

import app.alamos.functions.Failure;
import app.alamos.functions.Reply;

public final class Radios {
    private static final String NO_WIFI = "This device has no Wi-Fi service.";
    private static final String NO_BLUETOOTH = "This device has no Bluetooth service.";
    private static final String WIFI_REFUSED = "Wi-Fi did not accept the change.";
    private static final String BLUETOOTH_REFUSED = "Bluetooth did not accept the change.";

    private Radios() {
    }

    static boolean wifiOn(Context context) throws Failure {
        return wifi(context).isWifiEnabled();
    }

    static Reply setWifiOn(Context context, boolean on) throws Failure {
        if (!wifi(context).setWifiEnabled(on)) throw Failure.failed(WIFI_REFUSED);
        return Reply.of().put(Names.WIFI, on);
    }

    static boolean bluetoothOn(Context context) throws Failure {
        return adapter(context).isEnabled();
    }

    static Reply setBluetoothOn(Context context, boolean on) throws Failure {
        BluetoothAdapter adapter = adapter(context);
        if (!(on ? adapter.enable() : adapter.disable())) throw Failure.failed(BLUETOOTH_REFUSED);
        return Reply.of().put(Names.BLUETOOTH, on);
    }

    private static WifiManager wifi(Context context) throws Failure {
        WifiManager wifi = context.getSystemService(WifiManager.class);
        if (wifi == null) throw Failure.unavailable(NO_WIFI);
        return wifi;
    }

    private static BluetoothAdapter adapter(Context context) throws Failure {
        BluetoothManager manager = context.getSystemService(BluetoothManager.class);
        BluetoothAdapter adapter = manager == null ? null : manager.getAdapter();
        if (adapter == null) throw Failure.unavailable(NO_BLUETOOTH);
        return adapter;
    }
}
