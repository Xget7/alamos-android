package app.alamos.agent

import android.content.Context
import android.provider.Settings
import app.alamos.agent.ui.session.AccessSwitch

internal class AllowAllSetting(context: Context) : AccessSwitch {
    private val resolver = context.applicationContext.contentResolver

    override fun on(): Boolean = Settings.Global.getString(resolver, NAME) == ON

    override fun set(on: Boolean): Boolean = try {
        Settings.Global.putString(resolver, NAME, if (on) ON else OFF)
    } catch (_: SecurityException) {
        false
    }

    private companion object {
        const val NAME = "alamos_allow_all"
        const val ON = "on"
        const val OFF = "off"
    }
}
