package app.alamos.device;

import app.alamos.functions.service.AlamosFunctionService;
import app.alamos.functions.service.Registry;

public final class DeviceFunctions extends AlamosFunctionService {
    @Override
    protected void register(Registry registry) {
        registry.add(Names.GET_DEVICE_STATE, args -> DeviceState.read(this));
        registry.add(Names.SET_WIFI_ON, args -> Radios.setWifiOn(this, args.flag(Names.ON, false)));
        registry.add(Names.SET_BLUETOOTH_ON, args -> Radios.setBluetoothOn(this, args.flag(Names.ON, false)));
        registry.add(Names.SET_FLASHLIGHT_ON, args -> Torch.setFlashlightOn(this, args.flag(Names.ON, false)));
        registry.add(Names.SET_BRIGHTNESS, args -> Display.setBrightness(this, args.whole(Names.PERCENT, Names.MIN_PERCENT)));
        registry.add(Names.SET_DO_NOT_DISTURB_ON, args -> Sound.setDoNotDisturb(this, args.flag(Names.ON, false)));
        registry.add(Names.SET_VOLUME, args -> Sound.setVolume(this, args.text(Names.STREAM), args.whole(Names.PERCENT, Names.MIN_PERCENT)));
        registry.add(Names.SET_RINGER_MODE, args -> Sound.setRingerMode(this, args.text(Names.MODE)));
        registry.add(Names.SET_DARK_THEME_ON, args -> Display.setDarkThemeOn(this, args.flag(Names.ON, false)));
        registry.add(Names.SET_AUTO_ROTATE_ON, args -> Display.setAutoRotateOn(this, args.flag(Names.ON, false)));
    }
}
