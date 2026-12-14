package app.alamos.device;

import android.app.UiModeManager;
import android.content.ContentResolver;
import android.content.Context;
import android.provider.Settings;

import app.alamos.functions.Failure;
import app.alamos.functions.Reply;

public final class Display {
    private static final String NO_UI_MODE = "This device has no UI mode service.";
    private static final String BRIGHTNESS_RANGE = "The brightness is not from 0 to 100 percent.";
    private static final String BRIGHTNESS_REFUSED = "The system did not store the brightness.";
    private static final String MODE_REFUSED = "The system did not store the automatic brightness mode.";
    private static final String ROTATION_REFUSED = "The system did not store the rotation value.";
    private static final int MIN_SETTING = 1;
    private static final int MAX_SETTING = 255;
    private static final int ROTATION_ON = 1;
    private static final int ROTATION_OFF = 0;

    private Display() {
    }

    static int brightness(Context context) {
        return percent(setting(context, Settings.System.SCREEN_BRIGHTNESS, MAX_SETTING));
    }

    static boolean autoBrightness(Context context) {
        return setting(context, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
                == Settings.System.SCREEN_BRIGHTNESS_MODE_AUTOMATIC;
    }

    static Reply setBrightness(Context context, int percent) throws Failure {
        if (percent < Names.MIN_PERCENT || percent > Names.MAX_PERCENT) throw Failure.invalid(BRIGHTNESS_RANGE);
        ContentResolver resolver = context.getContentResolver();
        if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)) {
            throw Failure.failed(MODE_REFUSED);
        }
        if (!Settings.System.putInt(resolver, Settings.System.SCREEN_BRIGHTNESS, setting(percent))) {
            throw Failure.failed(BRIGHTNESS_REFUSED);
        }
        return Reply.of()
                .put(Names.BRIGHTNESS, brightness(context))
                .put(Names.AUTO_BRIGHTNESS, autoBrightness(context));
    }

    static boolean darkTheme(Context context) throws Failure {
        return uiMode(context).getNightMode() == UiModeManager.MODE_NIGHT_YES;
    }

    static Reply setDarkThemeOn(Context context, boolean on) throws Failure {
        uiMode(context).setNightMode(on ? UiModeManager.MODE_NIGHT_YES : UiModeManager.MODE_NIGHT_NO);
        return Reply.of().put(Names.DARK_THEME, darkTheme(context));
    }

    static boolean autoRotate(Context context) {
        return setting(context, Settings.System.ACCELEROMETER_ROTATION, ROTATION_OFF) == ROTATION_ON;
    }

    static Reply setAutoRotateOn(Context context, boolean on) throws Failure {
        if (!Settings.System.putInt(context.getContentResolver(), Settings.System.ACCELEROMETER_ROTATION, on ? ROTATION_ON : ROTATION_OFF)) {
            throw Failure.failed(ROTATION_REFUSED);
        }
        return Reply.of().put(Names.AUTO_ROTATE, autoRotate(context));
    }

    private static int setting(Context context, String name, int fallback) {
        return Settings.System.getInt(context.getContentResolver(), name, fallback);
    }

    private static int setting(int percent) {
        return Math.max(MIN_SETTING, Math.round(percent * MAX_SETTING / (float) Names.MAX_PERCENT));
    }

    private static int percent(int value) {
        return Math.round(value * Names.MAX_PERCENT / (float) MAX_SETTING);
    }

    private static UiModeManager uiMode(Context context) throws Failure {
        UiModeManager uiMode = context.getSystemService(UiModeManager.class);
        if (uiMode == null) throw Failure.unavailable(NO_UI_MODE);
        return uiMode;
    }
}
