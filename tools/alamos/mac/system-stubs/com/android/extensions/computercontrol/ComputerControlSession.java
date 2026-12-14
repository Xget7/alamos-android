package com.android.extensions.computercontrol;

import android.content.Context;
import android.content.IntentSender;
import android.view.accessibility.AccessibilityWindowInfo;
import java.util.List;

public class ComputerControlSession {
    public static final int ACTION_GO_BACK = 1;
    public static final int BLOCK_REASON_SECURE_CONTENT = 1;
    public static final int BLOCK_REASON_DISALLOWED_ACTIVITY_LAUNCH = 2;
    public static final int ERROR_UNKNOWN = 0;
    public static final int ERROR_SESSION_LIMIT_REACHED = 1;
    public static final int ERROR_DEVICE_LOCKED = 2;
    public static final int ERROR_PERMISSION_DENIED = 3;

    public static class Params {
        public static class Builder {
            public Builder(Context context) {}
            public native Builder setName(String name);
            public native Builder setTargetPackageNames(List<String> packages);
            public native Params build();
        }
    }

    public interface Callback {
        void onSessionPending(IntentSender sender);
        void onSessionCreated(ComputerControlSession session);
        void onSessionCreationFailed(int errorCode);
        void onSessionClosed();
    }

    public interface LifecycleCallback {
        void onActive();
        void onBlocked(int reason, String target);
        void onClosed(int reason);
    }

    public native void setLifecycleCallback(java.util.concurrent.Executor executor, LifecycleCallback callback);
    public native void handOverApplications();

    public interface StabilityListener {
        void onSessionStable();
        default void onSessionUnstable(int reason) {}
    }

    public native void setStabilityListener(long timeoutMillis, java.util.concurrent.Executor executor,
            StabilityListener listener);
    public native void setAccessibilityEventListener(java.util.concurrent.Executor executor, Runnable listener);
    public native void clearAccessibilityEventListener();
    public native void launchApplication(String packageName);
    public native void tap(int x, int y);
    public native void longPress(int x, int y);
    public native void swipe(int startX, int startY, int endX, int endY);
    public native void performAction(int action);
    public native android.media.Image getScreenshot();
    public static class ScreenshotException extends Exception {
        public native int getErrorCode();
    }
    public native void requestScreenshot(java.util.concurrent.Executor executor,
            android.os.OutcomeReceiver<android.media.Image, ScreenshotException> callback,
            android.os.CancellationSignal cancel);
    public native List<AccessibilityWindowInfo> getAccessibilityWindows();
    public native void close();
}
