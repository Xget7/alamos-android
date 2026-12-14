package app.alamos.device;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.KeyguardManager;
import android.hardware.biometrics.BiometricManager;
import android.hardware.biometrics.BiometricPrompt;
import android.os.Bundle;
import android.os.CancellationSignal;
import android.view.Display;
import android.view.WindowManager;
import android.widget.Toast;

/** The user's credential enables a temporary session. No intent extra can enable it. */
public final class PermissionSessionActivity extends Activity {
    private final CancellationSignal cancellation = new CancellationSignal();

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        if (getDisplayId() != Display.DEFAULT_DISPLAY || getSystemService(KeyguardManager.class).isKeyguardLocked()) {
            finish();
            return;
        }
        boolean active = PermissionSession.active();
        AlertDialog dialog = new AlertDialog.Builder(this)
                .setTitle(R.string.permission_title)
                .setMessage(active ? R.string.permission_active : R.string.permission_scope)
                .setNegativeButton(android.R.string.cancel, (d, which) -> finish())
                .setPositiveButton(active ? R.string.permission_stop : R.string.permission_start, (d, which) -> {
                    if (active) {
                        PermissionSession.stop();
                        finish();
                    } else authenticate();
                })
                .setOnCancelListener(d -> finish()).create();
        dialog.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setFilterTouchesWhenObscured(true);
    }

    private void authenticate() {
        new BiometricPrompt.Builder(this)
                .setTitle(getString(R.string.permission_title))
                .setAllowedAuthenticators(BiometricManager.Authenticators.DEVICE_CREDENTIAL)
                .build().authenticate(cancellation, getMainExecutor(), new BiometricPrompt.AuthenticationCallback() {
                    @Override public void onAuthenticationSucceeded(BiometricPrompt.AuthenticationResult result) {
                        if (isFinishing() || isDestroyed() || cancellation.isCanceled()
                                || getDisplayId() != Display.DEFAULT_DISPLAY
                                || getSystemService(KeyguardManager.class).isKeyguardLocked()) {
                            finish();
                            return;
                        }
                        PermissionSession.start();
                        Toast.makeText(PermissionSessionActivity.this, R.string.permission_active, Toast.LENGTH_LONG).show();
                        finish();
                    }

                    @Override public void onAuthenticationError(int error, CharSequence message) {
                        if (!isFinishing()) Toast.makeText(PermissionSessionActivity.this, message, Toast.LENGTH_SHORT).show();
                        finish();
                    }
                });
    }

    @Override protected void onDestroy() {
        cancellation.cancel();
        super.onDestroy();
    }
}
