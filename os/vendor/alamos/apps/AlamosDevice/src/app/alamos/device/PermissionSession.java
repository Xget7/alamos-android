package app.alamos.device;

import android.os.SystemClock;
import java.util.concurrent.TimeUnit;

final class PermissionSession {
    private static volatile long expires;

    static void start() { expires = SystemClock.elapsedRealtime() + TimeUnit.MINUTES.toMillis(10); }
    static boolean active() { return SystemClock.elapsedRealtime() < expires; }
    static void stop() { expires = 0; }
    private PermissionSession() {}
}
