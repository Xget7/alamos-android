package app.alamos.agent.platform.device.state

import android.app.NotificationManager
import android.content.Context
import android.media.AudioManager
import app.alamos.agent.domain.snapshot.state.Ringer
import app.alamos.agent.domain.snapshot.state.SoundState

internal class SoundStateReader(private val context: Context) {
    fun read() = SoundState(
        ringer = when (context.getSystemService(AudioManager::class.java).ringerMode) {
            AudioManager.RINGER_MODE_SILENT -> Ringer.SILENT
            AudioManager.RINGER_MODE_VIBRATE -> Ringer.VIBRATE
            else -> Ringer.NORMAL
        },
        doNotDisturb = when (context.getSystemService(NotificationManager::class.java).currentInterruptionFilter) {
            NotificationManager.INTERRUPTION_FILTER_UNKNOWN -> null
            NotificationManager.INTERRUPTION_FILTER_ALL -> false
            else -> true
        },
    )
}
