package app.alamos.device;

import android.content.Context;
import android.os.BatteryManager;

import app.alamos.functions.Failure;
import app.alamos.functions.Reply;

final class DeviceState {
    private static final String NO_BATTERY = "This device has no battery service.";
    private static final String NO_CAPACITY = "The battery did not report its charge.";

    private DeviceState() {
    }

    static Reply read(Context context) throws Failure {
        BatteryManager battery = battery(context);
        return Reply.of()
                .put(Names.WIFI, Radios.wifiOn(context))
                .put(Names.BLUETOOTH, Radios.bluetoothOn(context))
                .put(Names.BRIGHTNESS, Display.brightness(context))
                .put(Names.AUTO_BRIGHTNESS, Display.autoBrightness(context))
                .put(Names.DO_NOT_DISTURB, Sound.doNotDisturb(context))
                .put(Names.RINGER, Sound.ringer(context))
                .put(Names.MEDIA_VOLUME, Sound.mediaVolume(context))
                .put(Names.RING_VOLUME, Sound.ringVolume(context))
                .put(Names.ALARM_VOLUME, Sound.alarmVolume(context))
                .put(Names.DARK_THEME, Display.darkTheme(context))
                .put(Names.AUTO_ROTATE, Display.autoRotate(context))
                .put(Names.BATTERY, capacity(battery))
                .put(Names.CHARGING, battery.isCharging());
    }

    private static BatteryManager battery(Context context) throws Failure {
        BatteryManager battery = context.getSystemService(BatteryManager.class);
        if (battery == null) throw Failure.unavailable(NO_BATTERY);
        return battery;
    }

    private static int capacity(BatteryManager battery) throws Failure {
        int percent = battery.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY);
        if (percent < Names.MIN_PERCENT || percent > Names.MAX_PERCENT) throw Failure.unavailable(NO_CAPACITY);
        return percent;
    }
}
