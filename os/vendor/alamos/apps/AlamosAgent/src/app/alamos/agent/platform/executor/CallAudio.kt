package app.alamos.agent.platform.executor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import app.alamos.agent.AllowAllSetting
import app.alamos.agent.platform.device.KeyguardLockScreen

internal object CallAudio {
    private const val APP = "com.whatsapp"
    private const val PERMISSION = Manifest.permission.RECORD_AUDIO

    fun prepare(context: Context): Boolean {
        fun granted() = context.packageManager.checkPermission(PERMISSION, APP) == PackageManager.PERMISSION_GRANTED
        if (KeyguardLockScreen(context).shows()) return false
        if (granted()) return true
        if (!AllowAllSetting(context).on()) return false
        return try {
            val uri = Uri.parse("content://app.alamos.device.permissions")
            val status = context.contentResolver.call(uri, "whatsappVoice", null, null)?.getString("status")
            (status == "changed" || status == "already") && granted()
        } catch (_: RuntimeException) {
            false
        }
    }
}
