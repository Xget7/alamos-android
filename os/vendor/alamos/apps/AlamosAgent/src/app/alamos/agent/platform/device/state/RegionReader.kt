package app.alamos.agent.platform.device.state

import android.content.Context
import app.alamos.agent.domain.snapshot.state.Region
import java.util.TimeZone

internal class RegionReader(private val context: Context) {
    fun read() = Region(context.resources.configuration.locales[0].toLanguageTag(), TimeZone.getDefault().id)
}
