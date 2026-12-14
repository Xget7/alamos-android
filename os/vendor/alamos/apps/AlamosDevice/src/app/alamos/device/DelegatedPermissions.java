package app.alamos.device;

import android.Manifest;
import android.app.KeyguardManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.Intent;
import android.content.RestrictionsManager;
import android.content.pm.PermissionInfo;
import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Binder;
import android.os.Bundle;
import android.os.Process;
import android.permission.PermissionManager;
import android.provider.Settings;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.UUID;

/** The agent cannot change managed policy. A local session needs device authentication. */
public final class DelegatedPermissions extends ContentProvider {
    private static final String AGENT = "app.alamos.agent";
    private static final String TARGET = "com.whatsapp";
    private static final String MIC = Manifest.permission.RECORD_AUDIO;
    private static final int PROTECTED = PackageManager.FLAG_PERMISSION_USER_SET
            | PackageManager.FLAG_PERMISSION_USER_FIXED | PackageManager.FLAG_PERMISSION_POLICY_FIXED
            | PackageManager.FLAG_PERMISSION_SYSTEM_FIXED | PackageManager.FLAG_PERMISSION_ONE_TIME
            | PackageManager.FLAG_PERMISSION_AUTO_REVOKED | PackageManager.FLAG_PERMISSION_REVOKED_COMPAT;

    @Override public boolean onCreate() {
        IntentFilter filter = new IntentFilter(Intent.ACTION_SCREEN_OFF);
        filter.addAction(Intent.ACTION_USER_BACKGROUND);
        getContext().registerReceiver(new BroadcastReceiver() {
            @Override public void onReceive(Context context, Intent intent) { PermissionSession.stop(); }
        }, filter, Context.RECEIVER_NOT_EXPORTED);
        return true;
    }

    @Override public Bundle call(String method, String arg, Bundle extras) {
        Context context = getContext();
        int caller = Binder.getCallingUid();
        if (!AGENT.equals(getCallingPackage()) || !Process.myUserHandle().equals(Binder.getCallingUserHandle())) {
            throw new SecurityException("Invalid permission caller");
        }
        boolean voice = "whatsappVoice".equals(method) && arg == null && extras == null;
        boolean grant = voice || "grant".equals(method);
        if (!grant && !"revoke".equals(method)) throw new SecurityException("Unknown operation");
        String target = voice ? TARGET : arg;
        String permission = voice ? MIC : extras == null ? null : extras.getString("permission");
        if (target == null || permission == null || !permission.matches("android[.]permission[.][A-Z0-9_]+")) {
            return result("blocked");
        }
        long token = Binder.clearCallingIdentity();
        try {
            return prepare(context, caller, target, permission, grant, voice);
        } catch (PackageManager.NameNotFoundException | RuntimeException unavailable) {
            return result("blocked");
        } finally {
            Binder.restoreCallingIdentity(token);
        }
    }

    private static Bundle result(String status) {
        Bundle answer = new Bundle();
        answer.putString("status", status);
        return answer;
    }

    private static Bundle prepare(Context context, int caller, String pkg, String permission,
            boolean grant, boolean voice) throws PackageManager.NameNotFoundException {
        PackageManager pm = context.getPackageManager();
        ApplicationInfo agent = pm.getApplicationInfo(AGENT, 0);
        if (agent.uid != caller || !agent.isSystemApp() || !agent.isPrivilegedApp()
                || context.getSystemService(KeyguardManager.class).isKeyguardLocked()
                || AGENT.equals(pkg) || context.getPackageName().equals(pkg)) return result("blocked");

        PackageInfo target = pm.getPackageInfo(pkg, PackageManager.GET_PERMISSIONS);
        if (!pkg.equals(target.packageName) || target.sharedUserId != null) return result("blocked");
        if (target.requestedPermissions == null || !Arrays.asList(target.requestedPermissions).contains(permission)) {
            return result("missing");
        }
        PermissionInfo info = pm.getPermissionInfo(permission, 0);
        if (!info.isRuntime() || !"android".equals(info.packageName)) return result("settings");
        if (granted(pm, pkg, permission) == grant) return result("already");

        PermissionManager permissions = context.getSystemService(PermissionManager.class);
        int flags = permissions.getPermissionFlags(pkg, permission, Process.myUserHandle());
        if ((flags & (PackageManager.FLAG_PERMISSION_POLICY_FIXED | PackageManager.FLAG_PERMISSION_SYSTEM_FIXED)) != 0) {
            return result("blocked");
        }
        if ((flags & PROTECTED) != 0 || info.isRestricted() || target.applicationInfo.isSystemApp()
                || !"on".equals(Settings.Global.getString(context.getContentResolver(), "alamos_allow_all"))
                || (!PermissionSession.active() && !delegated(context, pkg, permission, grant))) {
            return voice ? result("blocked") : review(context, pkg, permission);
        }
        if (grant) permissions.grantRuntimePermission(pkg, permission, Process.myUserHandle());
        else permissions.revokeRuntimePermission(pkg, permission, Process.myUserHandle(), "Alamos user request");
        return result(granted(pm, pkg, permission) == grant ? "changed" : "blocked");
    }

    private static boolean granted(PackageManager pm, String pkg, String permission) {
        return pm.checkPermission(permission, pkg) == PackageManager.PERMISSION_GRANTED;
    }

    private static boolean delegated(Context context, String pkg, String permission, boolean grant) {
        Bundle policy = context.getSystemService(RestrictionsManager.class).getApplicationRestrictions();
        if (policy == null) return false;
        String prefix = grant ? "alamos_delegate_" : "alamos_revoke_";
        String digest = policy.getString(prefix + pkg + "_" + permission.substring("android.permission.".length()));
        return digest != null && digest.length() == 64 && context.getPackageManager()
                .hasSigningCertificate(pkg, HexFormat.of().parseHex(digest), PackageManager.CERT_INPUT_SHA256);
    }

    private static Bundle review(Context context, String pkg, String permission) {
        String controller = context.getPackageManager().getPermissionControllerPackageName();
        if (controller == null) return result("settings");
        Intent intent = new Intent(Intent.ACTION_MANAGE_APP_PERMISSION)
                .setPackage(controller).setIdentifier(UUID.randomUUID().toString())
                .putExtra(Intent.EXTRA_PACKAGE_NAME, pkg)
                .putExtra(Intent.EXTRA_PERMISSION_NAME, permission)
                .putExtra(Intent.EXTRA_USER, Process.myUserHandle())
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        Bundle answer = result("review");
        answer.putParcelable("review", PendingIntent.getActivity(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_ONE_SHOT));
        return answer;
    }

    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String sort) { return null; }
    @Override public String getType(Uri uri) { return null; }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException(); }
    @Override public int delete(Uri uri, String s, String[] a) { throw new UnsupportedOperationException(); }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { throw new UnsupportedOperationException(); }
}
