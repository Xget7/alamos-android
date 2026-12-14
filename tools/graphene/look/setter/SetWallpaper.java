package app.alamos.look;

import android.app.Activity;
import android.app.Instrumentation;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.os.Bundle;
import java.io.InputStream;

/**
 * Sets the bundled wallpaper on the home and lock screens through the public WallpaperManager
 * API, so the system stores it, extracts its colours and rethemes from them as it would for a
 * wallpaper chosen in the picker.
 *
 * adb shell am instrument -w app.alamos.look/.SetWallpaper
 * adb shell am instrument -w -e query true app.alamos.look/.SetWallpaper  (report only)
 */
public final class SetWallpaper extends Instrumentation {
    private boolean queryOnly;

    @Override
    public void onCreate(Bundle arguments) {
        super.onCreate(arguments);
        queryOnly = arguments != null && "true".equals(arguments.getString("query"));
        start();
    }

    @Override
    public void onStart() {
        Bundle result = new Bundle();
        WallpaperManager wallpapers = WallpaperManager.getInstance(getContext());
        try {
            int id = wallpapers.getWallpaperId(WallpaperManager.FLAG_SYSTEM);
            if (!queryOnly) {
                try (InputStream image = getContext().getAssets().open("wallpaper.png")) {
                    id = wallpapers.setStream(image, null, true,
                            WallpaperManager.FLAG_SYSTEM | WallpaperManager.FLAG_LOCK);
                }
            }
            result.putInt("wallpaper_id", id);
            // Colours arrive asynchronously after a set; a query a moment later reports them.
            WallpaperColors colors = wallpapers.getWallpaperColors(WallpaperManager.FLAG_SYSTEM);
            if (colors != null) {
                result.putString("primary_color",
                        String.format("#%06X", colors.getPrimaryColor().toArgb() & 0xFFFFFF));
                result.putInt("color_hints", colors.getColorHints());
            }
            finish(id > 0 ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
        } catch (Exception error) {
            result.putString("error", error.toString());
            finish(Activity.RESULT_CANCELED, result);
        }
    }
}
