package app.alamos.agent

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import app.alamos.agent.domain.agent.PermissionRequest
import app.alamos.agent.domain.snapshot.state.InstalledApp

internal object AppPermissions {
    fun review(context: Context, request: PermissionRequest, apps: List<InstalledApp>): String {
        if (request == PermissionRequest.clarify) return "Name one app and the permission it needs."
        if (request == PermissionRequest.settings) {
            return try {
                context.startActivity(Intent().setClassName("app.alamos.device", "app.alamos.device.PermissionSessionActivity")
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Review automatic permission changes on your phone. They also require Allow All."
            } catch (_: RuntimeException) {
                "This system image cannot open permission management."
            }
        }
        val pkg = request.resolve(apps) ?: return "I need one exact app name or package name."
        val permission = request.permission
        val action = if (request.grant) "grant" else "revoke"
        val result = try {
            context.contentResolver.call(Uri.parse("content://app.alamos.device.permissions"), action, pkg,
                Bundle().apply { putString("permission", permission) })
        } catch (_: RuntimeException) {
            null
        }
        val name = permission.removePrefix("android.permission.")
        return when (result?.getString("status")) {
            "already" -> if (request.grant) "$pkg already has $name." else "$pkg does not have $name."
            "changed" -> if (request.grant) "Granted $name to $pkg." else "Revoked $name from $pkg."
            "missing" -> "$pkg does not request $name."
            "blocked" -> "Android does not allow this permission change."
            else -> try {
                val intent = result?.getParcelable("review", PendingIntent::class.java)
                if (intent != null) intent.send()
                else context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", pkg, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                "Review $name for $pkg in Android Settings. I have not changed the permission."
            } catch (_: Exception) {
                "I could not open Android Settings for $pkg."
            }
        }
    }
}
