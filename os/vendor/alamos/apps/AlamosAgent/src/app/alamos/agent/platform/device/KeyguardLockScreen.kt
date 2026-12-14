package app.alamos.agent.platform.device

import android.app.KeyguardManager
import android.content.Context
import app.alamos.agent.domain.planner.read.LockScreen

internal class KeyguardLockScreen(context: Context) : LockScreen {
    private val keyguard = context.getSystemService(KeyguardManager::class.java)

    override fun shows(): Boolean = keyguard.isKeyguardLocked
}
