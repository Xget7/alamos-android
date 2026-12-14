package com.android.extensions.computercontrol;

import android.content.Context;
import java.util.concurrent.Executor;

public class ComputerControlExtensions {
    public static native ComputerControlExtensions getInstance(Context context);
    public native void requestSession(ComputerControlSession.Params params, Executor executor,
            ComputerControlSession.Callback callback);
}
